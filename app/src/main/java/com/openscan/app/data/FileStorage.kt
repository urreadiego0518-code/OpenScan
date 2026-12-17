package com.openscan.app.data

import android.content.Context
import android.net.Uri
import com.openscan.app.core.ImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.UUID

/**
 * Almacenamiento interno privado (sin permisos):
 *  - filesDir/pdfs   → PDFs finales
 *  - cacheDir/work   → imágenes de trabajo de la sesión de edición
 *  - cacheDir/shared → temporales para compartir
 */
class FileStorage(context: Context) {

    private val appContext = context.applicationContext
    private val pdfDir = File(appContext.filesDir, "pdfs")
    private val workDir = File(appContext.cacheDir, "work")
    private val shareDir = File(appContext.cacheDir, "shared")

    fun pdfFile(fileName: String): File {
        pdfDir.mkdirs()
        return File(pdfDir, fileName)
    }

    /** "Nombre.pdf", o "Nombre (2).pdf" si ya existe. [excluding] conserva el nombre actual al renombrar. */
    fun uniqueFileName(baseName: String, excluding: String? = null): String {
        pdfDir.mkdirs()
        var candidate = "$baseName.pdf"
        var n = 2
        while (candidate != excluding && File(pdfDir, candidate).exists()) {
            candidate = "$baseName ($n).pdf"
            n++
        }
        return candidate
    }

    /** Archivo nuevo en caché (la cámara escribe aquí directamente). */
    fun newWorkFile(prefix: String = "page"): File {
        workDir.mkdirs()
        return File(workDir, "${prefix}_${UUID.randomUUID()}.jpg")
    }

    /** Importa una imagen de la galería: la reduce, aplica EXIF y la guarda en caché. */
    suspend fun importFromUri(uri: Uri): File? = withContext(Dispatchers.IO) {
        val resolver = appContext.contentResolver
        normalize { resolver.openInputStream(uri) }
    }

    /** Normaliza una captura de CameraX y elimina el archivo original. */
    suspend fun importCapture(raw: File): File? = withContext(Dispatchers.IO) {
        val result = normalize { FileInputStream(raw) }
        raw.delete()
        result
    }

    private fun normalize(open: () -> InputStream?): File? {
        return try {
            val orientation = ImageProcessor.readOrientation(open)
            val decoded = ImageProcessor.decodeSampled(ImageProcessor.MAX_STORED_SIDE, open) ?: return null
            val upright = ImageProcessor.rotateUpright(decoded, orientation)
            val file = newWorkFile()
            val saved = ImageProcessor.saveJpeg(upright, file, 92)
            upright.recycle()
            if (saved) file else { file.delete(); null }
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    fun deleteWorkFile(path: String) {
        val file = File(path)
        if (file.parentFile == workDir) file.delete()
    }

    fun clearWork() {
        workDir.listFiles()?.forEach { it.delete() }
    }

    fun clearTemp() {
        clearWork()
        shareDir.listFiles()?.forEach { it.delete() }
    }
}
