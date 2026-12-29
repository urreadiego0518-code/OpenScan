package com.openscan.app.data

import com.openscan.app.core.PdfGenerator
import com.openscan.app.core.defaultDocumentName
import com.openscan.app.core.sanitizeDocumentName
import com.openscan.app.domain.ScanPage
import com.openscan.app.domain.ScannedDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Resumen verificable de la recuperación conservadora de archivos .deleting. */
data class RecoveryReport(
    val restored: List<String> = emptyList(),
    val preservedAmbiguous: List<String> = emptyList(),
    val preservedOrphaned: List<String> = emptyList(),
    val errors: List<String> = emptyList()
)

class DocumentRepository(
    private val dao: DocumentDao,
    private val storage: FileStorage,
    private val pdfGenerator: PdfGenerator,
    private val onDiagnostic: (String) -> Unit = {}
) {
    /** Serializa todas las operaciones sobre pdfDir y su sincronización con Room. */
    private val pdfMutex = Mutex()

    fun observeDocuments(): Flow<List<ScannedDocument>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    /** Genera el PDF a partir de las páginas editadas y registra sus metadatos. */
    suspend fun createDocument(
        pages: List<ScanPage>,
        name: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<ScannedDocument> = withContext(Dispatchers.IO) {
        pdfMutex.withLock {
            val baseName = sanitizeDocumentName(name).ifEmpty { defaultDocumentName() }
            val fileName = storage.uniqueFileName(baseName)
            val displayName = fileName.removeSuffix(".pdf")
            val target = storage.pdfFile(fileName)

            pdfGenerator.generate(pages, target, displayName, onProgress)
                .mapCatching { size ->
                    val entity = DocumentEntity(
                        name = displayName,
                        fileName = fileName,
                        pageCount = pages.size,
                        sizeBytes = size,
                        createdAt = System.currentTimeMillis()
                    )
                    entity.copy(id = dao.insert(entity)).toDomain()
                }
                .onFailure {
                    if (target.exists() && !target.delete()) {
                        onDiagnostic("No se pudo eliminar PDF parcial tras fallo de registro: ${target.name}")
                    }
                }
        }
    }

    /**
     * Renombra el documento y el archivo físico manteniendo sincronizados disco y Room.
     * Si la actualización en base de datos falla, revierte el renombre del archivo físico.
     */
    suspend fun rename(document: ScannedDocument, newName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            pdfMutex.withLock {
                runCatching {
                    val clean = sanitizeDocumentName(newName)
                    require(clean.isNotEmpty()) { "El nombre no puede estar vacío." }
                    val newFileName = storage.uniqueFileName(clean, excluding = document.fileName)
                    var renamedOnDisk = false
                    if (newFileName != document.fileName) {
                        val oldFile = storage.pdfFile(document.fileName)
                        if (!oldFile.exists()) {
                            throw IOException("El archivo original ya no existe en el dispositivo.")
                        }
                        if (!storage.renamePdf(document.fileName, newFileName)) {
                            throw IOException("No se pudo renombrar el archivo.")
                        }
                        renamedOnDisk = true
                    }
                    try {
                        dao.rename(document.id, newFileName.removeSuffix(".pdf"), newFileName)
                    } catch (e: Exception) {
                        if (renamedOnDisk && !storage.renamePdf(newFileName, document.fileName)) {
                            val msg = "CRÍTICO: falló Room al renombrar y falló rollback físico de $newFileName a ${document.fileName}"
                            onDiagnostic(msg)
                            throw IOException(msg, e)
                        }
                        throw e
                    }
                }
            }
        }

    /**
     * Borra un documento usando cuarentena temporal (.deleting) para permitir rollback
     * si falla la eliminación en Room. Nunca oculta fallos de restauración ni de limpieza.
     */
    suspend fun delete(document: ScannedDocument): Result<Unit> =
        withContext(Dispatchers.IO) {
            pdfMutex.withLock {
                runCatching {
                    val currentEntity = dao.findById(document.id)
                    val activeFileName = currentEntity?.fileName ?: document.fileName
                    val file = storage.pdfFile(activeFileName)
                    val quarantine = if (file.exists()) {
                        storage.quarantinePdf(activeFileName)
                            ?: throw IOException("No se pudo preparar la eliminación del archivo.")
                    } else {
                        null
                    }
                    try {
                        dao.delete(document.id)
                    } catch (e: Exception) {
                        if (quarantine != null) {
                            val restored = storage.restoreQuarantinedPdf(quarantine, activeFileName)
                            if (!restored) {
                                val msg = "CRÍTICO: falló Room al borrar y no se pudo restaurar ${quarantine.name}; se conserva en cuarentena."
                                onDiagnostic(msg)
                                throw IOException(msg, e)
                            }
                        }
                        throw e
                    }
                    if (quarantine != null && !storage.deleteQuarantinedPdf(quarantine)) {
                        onDiagnostic("ADVERTENCIA: documento borrado de Room pero permanece cuarentena huérfana: ${quarantine.name}")
                    }
                }
            }
        }

    /**
     * Recuperación conservadora de archivos .deleting encontrados al iniciar.
     * - Si Room aún referencia el archivo y el original NO existe: lo restaura.
     * - Si Room aún lo referencia y el original YA existe: preserva .deleting (ambiguo) y registra aviso.
     * - Si Room no lo referencia: preserva .deleting (huérfano) sin borrarlo automáticamente y registra aviso.
     */
    suspend fun recoverQuarantinedFiles(): RecoveryReport = withContext(Dispatchers.IO) {
        pdfMutex.withLock {
            val restored = mutableListOf<String>()
            val ambiguous = mutableListOf<String>()
            val orphaned = mutableListOf<String>()
            val errors = mutableListOf<String>()

            for (quarantine in storage.listQuarantinedPdfs()) {
                val originalName = quarantine.name.removeSuffix(".deleting")
                val row = try {
                    dao.findByFileName(originalName)
                } catch (e: Exception) {
                    val msg = "Error consultando Room durante recuperación de ${quarantine.name}: ${e.message}"
                    onDiagnostic(msg)
                    errors.add(quarantine.name)
                    continue
                }

                when {
                    row == null -> {
                        preservedLog("Huérfano .deleting sin fila en Room (preservado): ${quarantine.name}")
                        orphaned.add(quarantine.name)
                    }
                    storage.pdfFile(originalName).exists() -> {
                        preservedLog("Estado ambiguo (existen original y cuarentena, preservado): ${quarantine.name}")
                        ambiguous.add(quarantine.name)
                    }
                    storage.restoreQuarantinedPdf(quarantine, originalName) -> {
                        onDiagnostic("Recuperado desde cuarentena: ${quarantine.name} -> $originalName")
                        restored.add(originalName)
                    }
                    else -> {
                        onDiagnostic("No se pudo restaurar cuarentena: ${quarantine.name}")
                        errors.add(quarantine.name)
                    }
                }
            }

            RecoveryReport(
                restored = restored,
                preservedAmbiguous = ambiguous,
                preservedOrphaned = orphaned,
                errors = errors
            )
        }
    }

    private fun preservedLog(message: String) {
        onDiagnostic(message)
    }

    fun fileFor(document: ScannedDocument): File? =
        storage.pdfFile(document.fileName).takeIf { it.exists() }
}
