package com.openscan.app.core

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

object FileShare {

    fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    /** Abre el PDF con el visor instalado. Devuelve false si no hay visor o el archivo no existe. */
    fun openPdf(context: Context, file: File): Boolean {
        if (!file.exists()) return false
        return try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uriFor(context, file), "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            launch(context, intent)
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    fun sharePdf(context: Context, file: File, subject: String): Boolean {
        if (!file.exists()) return false
        return try {
            val uri = uriFor(context, file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, subject)
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            launch(context, Intent.createChooser(send, null))
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    /** Copia el PDF a un destino elegido por el usuario (Storage Access Framework). */
    suspend fun saveCopy(context: Context, source: File, destination: Uri): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val output = context.contentResolver.openOutputStream(destination) ?: return@withContext false
                output.use { out -> source.inputStream().use { it.copyTo(out) } }
                true
            } catch (e: IOException) {
                false
            } catch (e: SecurityException) {
                false
            }
        }

    private fun launch(context: Context, intent: Intent): Boolean {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }
}
