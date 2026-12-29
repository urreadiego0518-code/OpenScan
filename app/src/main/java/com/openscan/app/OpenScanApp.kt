package com.openscan.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class OpenScanApp : Application() {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Limpia únicamente archivos huérfanos en workDir y recupera cuarentenas .deleting de forma conservadora.
        appScope.launch {
            container.storage.clearInactiveTemp()
            container.repository.recoverQuarantinedFiles()
        }
    }
}
