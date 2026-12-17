package com.openscan.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openscan.app.navigation.OpenScanNavHost
import com.openscan.app.ui.screens.editor.SessionViewModel
import com.openscan.app.ui.screens.history.HistoryViewModel
import com.openscan.app.ui.theme.OpenScanTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OpenScanTheme {
                // ViewModels ligados a la Activity: cámara, recorte y editor comparten la misma sesión.
                val session: SessionViewModel = viewModel(factory = SessionViewModel.Factory)
                val history: HistoryViewModel = viewModel(factory = HistoryViewModel.Factory)
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    OpenScanNavHost(session = session, history = history)
                }
            }
        }
    }
}
