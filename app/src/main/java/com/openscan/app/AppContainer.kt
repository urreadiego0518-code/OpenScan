package com.openscan.app

import android.content.Context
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
        pdfGenerator = PdfGenerator()
    )
}

val android.content.Context.container: AppContainer
    get() = (applicationContext as OpenScanApp).container
