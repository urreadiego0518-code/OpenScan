package com.openscan.app.data

import android.content.Context
import android.net.Uri
import com.openscan.app.core.ImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID

/**
 * Almacenamiento interno privado (sin permisos):
 *  - filesDir/pdfs → PDFs finales
 *  - cacheDir/work → imágenes de trabajo y PDF temporal de vista previa
 *
 * Todas las rutas internas se normalizan con [canonicalFile] / [canonicalPath]
 * para evitar discrepancias por symlinks y bloquear path traversal.
 */
open class FileStorage(
    private val pdfDir: File,
    private val workDir: File,
    private val openUriStream: (Uri) -> InputStream? = { null }
) {
    private val workMutex = Mutex()
    private val activeWorkPaths = mutableSetOf<String>()

    constructor(context: Context) : this(
        pdfDir = File(context.applicationContext.filesDir, "pdfs"),
        workDir = File(context.applicationContext.cacheDir, "work"),
        openUriStream = { uri -> context.applicationContext.contentResolver.openInputStream(uri) }
    )

    private fun canonicalDir(dir: File): File {
        dir.mkdirs()
        return dir.canonicalFile
    }

    private fun ensureInside(dir: File, file: File): File {
        val cDir = canonicalDir(dir)
        val cFile = file.canonicalFile
        if (cFile.parentFile != cDir) {
            throw SecurityException("Ruta de archivo fuera del directorio permitido.")
        }
        return cFile
    }

    open fun pdfFile(fileName: String): File =
        ensureInside(pdfDir, File(canonicalDir(pdfDir), fileName))

    /** "Nombre.pdf", o "Nombre (2).pdf" si ya existe. [excluding] conserva el nombre actual al renombrar. */
    open fun uniqueFileName(baseName: String, excluding: String? = null): String {
        val cPdfDir = canonicalDir(pdfDir)
        var candidate = "$baseName.pdf"
        var n = 2
        while (candidate != excluding && File(cPdfDir, candidate).exists()) {
            candidate = "$baseName ($n).pdf"
            n++
        }
        return candidate
    }

    /** Copia de forma segura un archivo origen hacia [target] validando que el destino esté dentro de pdfDir. */
    open fun copyFileTo(source: File, target: File): Boolean = try {
        val safeTarget = ensureInside(pdfDir, target)
        FileInputStream(source).use { input ->
            FileOutputStream(safeTarget).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        true
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /** Renombra un PDF dentro de pdfDir de forma segura. */
    open fun renamePdf(oldFileName: String, newFileName: String): Boolean {
        val oldFile = pdfFile(oldFileName)
        val newFile = pdfFile(newFileName)
        if (!oldFile.exists()) return false
        return oldFile.renameTo(newFile)
    }

    /** Mueve un PDF a cuarentena temporal (.deleting) para permitir rollback si falla Room. */
    open fun quarantinePdf(fileName: String): File? {
        val source = pdfFile(fileName)
        if (!source.exists()) return null
        val quarantine = ensureInside(pdfDir, File(canonicalDir(pdfDir), "$fileName.deleting"))
        if (quarantine.exists()) quarantine.delete()
        return if (source.renameTo(quarantine)) quarantine else null
    }

    /** Restaura un PDF previamente movido a cuarentena. */
    open fun restoreQuarantinedPdf(quarantine: File, originalFileName: String): Boolean {
        val cQuarantine = try {
            ensureInside(pdfDir, quarantine)
        } catch (_: SecurityException) {
            return false
        }
        if (!cQuarantine.exists()) return false
        val target = pdfFile(originalFileName)
        if (target.exists()) return false
        return cQuarantine.renameTo(target)
    }

    /** Elimina definitivamente un archivo de cuarentena. */
    open fun deleteQuarantinedPdf(quarantine: File): Boolean {
        val cQuarantine = try {
            ensureInside(pdfDir, quarantine)
        } catch (_: SecurityException) {
            return false
        }
        if (!cQuarantine.exists()) return true
        return cQuarantine.delete()
    }

    /** Lista archivos de cuarentena (.deleting) presentes en pdfDir. */
    open fun listQuarantinedPdfs(): List<File> {
        val cPdfDir = canonicalDir(pdfDir)
        return cPdfDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".deleting") }
            ?.map { it.canonicalFile }
            .orEmpty()
    }

    /** Archivo nuevo en caché registrado por canonicalPath para evitar que clearInactiveTemp() lo borre. */
    fun newWorkFile(prefix: String = "page"): File {
        val cWorkDir = canonicalDir(workDir)
        val file = ensureInside(cWorkDir, File(cWorkDir, "${prefix}_${UUID.randomUUID()}.jpg"))
        synchronized(activeWorkPaths) {
            activeWorkPaths.add(file.canonicalPath)
        }
        return file
    }

    /** Archivo temporal único para vista previa de PDF, protegido contra clearInactiveTemp(). */
    fun newPreviewPdfFile(): File {
        val cWorkDir = canonicalDir(workDir)
        val file = ensureInside(cWorkDir, File(cWorkDir, "preview_${UUID.randomUUID()}.pdf"))
        synchronized(activeWorkPaths) {
            activeWorkPaths.add(file.canonicalPath)
        }
        return file
    }

    /** Devuelve la cantidad de rutas activas registradas (útil para diagnóstico y pruebas). */
    fun activeWorkCount(): Int = synchronized(activeWorkPaths) { activeWorkPaths.size }

    /** Importa una imagen de la galería: la reduce, aplica EXIF y la guarda en caché. */
    suspend fun importFromUri(uri: Uri): File? = withContext(Dispatchers.IO) {
        normalize { openUriStream(uri) }
    }

    /** Normaliza una captura de CameraX y libera siempre el archivo temporal original. */
    suspend fun importCapture(raw: File): File? = withContext(Dispatchers.IO) {
        try {
            normalize { FileInputStream(raw) }
        } finally {
            releaseAndDelete(raw.canonicalPath)
        }
    }

    open fun normalize(open: () -> InputStream?): File? {
        var outputFile: File? = null
        return try {
            val orientation = ImageProcessor.readOrientation(open)
            val decoded = ImageProcessor.decodeSampled(ImageProcessor.MAX_STORED_SIDE, open) ?: return null
            val upright = ImageProcessor.rotateUpright(decoded, orientation)
            val file = newWorkFile()
            outputFile = file
            val saved = ImageProcessor.saveJpeg(upright, file, 92)
            upright.recycle()
            if (saved) {
                file
            } else {
                releaseAndDelete(file.canonicalPath)
                null
            }
        } catch (_: IOException) {
            outputFile?.let { releaseAndDelete(it.canonicalPath) }
            null
        } catch (_: SecurityException) {
            outputFile?.let { releaseAndDelete(it.canonicalPath) }
            null
        } catch (_: Exception) {
            outputFile?.let { releaseAndDelete(it.canonicalPath) }
            null
        } catch (_: OutOfMemoryError) {
            outputFile?.let { releaseAndDelete(it.canonicalPath) }
            null
        }
    }

    /** Libera la ruta del conjunto activo y borra el archivo si pertenece a workDir. */
    fun releaseAndDelete(path: String) {
        val cWorkDir = canonicalDir(workDir)
        val cFile = try {
            File(path).canonicalFile
        } catch (_: IOException) {
            synchronized(activeWorkPaths) { activeWorkPaths.remove(path) }
            return
        }
        synchronized(activeWorkPaths) {
            activeWorkPaths.remove(cFile.canonicalPath)
            activeWorkPaths.remove(path)
        }
        if (cFile.parentFile == cWorkDir) {
            cFile.delete()
        }
    }

    fun deleteWorkFile(path: String) {
        releaseAndDelete(path)
    }

    /**
     * Limpia únicamente archivos huérfanos en workDir que no estén marcados como activos.
     * Serializado con [workMutex] entre limpiezas; la comprobación de pertenencia a
     * [activeWorkPaths] y el borrado se ejecutan atómicamente bajo el mismo monitor
     * para evitar carreras TOCTOU con [newWorkFile] y [releaseAndDelete].
     */
    suspend fun clearInactiveTemp() = clearInactiveTempInternal()

    /** Hook interno limitado a pruebas deterministas de concurrencia (no API pública). */
    internal suspend fun clearInactiveTempForTest(
        onBeforeList: () -> Unit = {},
        onAfterList: () -> Unit = {}
    ) = clearInactiveTempInternal(onBeforeList, onAfterList)

    private suspend fun clearInactiveTempInternal(
        onBeforeList: () -> Unit = {},
        onAfterList: () -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        workMutex.withLock {
            val cWorkDir = canonicalDir(workDir)
            onBeforeList()
            val files = cWorkDir.listFiles().orEmpty()
            onAfterList()
            for (file in files) {
                if (!file.isFile) continue
                val cPath = try {
                    file.canonicalPath
                } catch (_: IOException) {
                    continue
                }
                synchronized(activeWorkPaths) {
                    if (cPath !in activeWorkPaths) {
                        file.delete()
                    }
                }
            }
        }
    }
}
