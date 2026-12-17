package com.openscan.app.data

import com.openscan.app.core.PdfGenerator
import com.openscan.app.core.defaultDocumentName
import com.openscan.app.core.sanitizeDocumentName
import com.openscan.app.domain.ScanPage
import com.openscan.app.domain.ScannedDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class DocumentRepository(
    private val dao: DocumentDao,
    private val storage: FileStorage,
    private val pdfGenerator: PdfGenerator
) {
    fun observeDocuments(): Flow<List<ScannedDocument>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    /** Genera el PDF a partir de las páginas editadas y registra sus metadatos. */
    suspend fun createDocument(
        pages: List<ScanPage>,
        name: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<ScannedDocument> = withContext(Dispatchers.IO) {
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
            .onFailure { target.delete() }
    }

    /** Renombra el documento y el archivo físico (para que al compartir lleve el nombre nuevo). */
    suspend fun rename(document: ScannedDocument, newName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val clean = sanitizeDocumentName(newName)
                require(clean.isNotEmpty()) { "El nombre no puede estar vacío." }
                val newFileName = storage.uniqueFileName(clean, excluding = document.fileName)
                if (newFileName != document.fileName) {
                    val oldFile = storage.pdfFile(document.fileName)
                    if (oldFile.exists() && !oldFile.renameTo(storage.pdfFile(newFileName))) {
                        throw IOException("No se pudo renombrar el archivo.")
                    }
                }
                dao.rename(document.id, newFileName.removeSuffix(".pdf"), newFileName)
            }
        }

    suspend fun delete(document: ScannedDocument): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = storage.pdfFile(document.fileName)
                if (file.exists() && !file.delete()) throw IOException("No se pudo borrar el archivo.")
                dao.delete(document.id)
            }
        }

    fun fileFor(document: ScannedDocument): File? =
        storage.pdfFile(document.fileName).takeIf { it.exists() }
}
