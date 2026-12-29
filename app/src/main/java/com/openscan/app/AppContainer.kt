package com.openscan.app

import android.content.Context
import android.util.Log
import com.openscan.app.core.PdfGenerator
import com.openscan.app.data.AppDatabase
import com.openscan.app.data.DocumentRepository
import com.openscan.app.data.FileStorage

/** Inyección manual de dependencias (suficiente para un MVP sin Hilt). */
class AppContainer(context: Context) {
    val storage = FileStorage(context)
    val repository = DocumentRepository(
        dao = AppDatabase.build(context).documentDao(),
        storage = storage,
        pdfGenerator = PdfGenerator(),
        onDiagnostic = { message ->
            when {
                message.startsWith("CRÍTICO") -> Log.e(TAG, message)
                message.startsWith("ADVERTENCIA") -> Log.w(TAG, message)
                else -> Log.i(TAG, message)
            }
        }
    )

    private companion object {
        const val TAG = "DoclumaStorage"
    }
}

val android.content.Context.container: AppContainer
    get() = (applicationContext as OpenScanApp).container
