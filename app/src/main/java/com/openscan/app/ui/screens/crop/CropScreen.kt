package com.openscan.app.ui.screens.crop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openscan.app.core.ImageProcessor
import com.openscan.app.domain.Quad
import com.openscan.app.domain.ScanPage
import com.openscan.app.ui.components.CornerCropView
import com.openscan.app.ui.screens.editor.SessionViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun CropScreen(pageId: String, vm: SessionViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val page = state.pages.firstOrNull { it.id == pageId }
    if (page == null) {
        LaunchedEffect(Unit) { onBack() }
    } else {
        CropContent(
            page = page,
            onConfirm = { quad ->
                vm.updateQuad(page.id, quad)
                onBack()
            },
            onBack = onBack
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CropContent(page: ScanPage, onConfirm: (Quad) -> Unit, onBack: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var quad by remember(page.id) { mutableStateOf(page.quad) }
    var image by remember(page.id, page.sourcePath) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(page.sourcePath) {
        image = withContext(Dispatchers.Default) {
            try {
                ImageProcessor.loadPreview(page.sourcePath)?.asImageBitmap()
            } catch (e: OutOfMemoryError) {
                null
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ajustar esquinas") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Text(
                "Arrastra cada punto hasta una esquina del documento.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            Box(
                Modifier.weight(1f).fillMaxWidth().background(Color(0xFF12161C)),
                contentAlignment = Alignment.Center
            ) {
                val bitmap = image
                if (bitmap == null) {
                    CircularProgressIndicator(color = Color.White)
                } else {
                    CornerCropView(
                        image = bitmap,
                        quad = quad,
                        onQuadChange = { quad = it },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = { quad = Quad.initial() }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                    Text(" Restablecer", maxLines = 1)
                }
                OutlinedButton(onClick = { quad = Quad.full() }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.CropFree, null, Modifier.size(18.dp))
                    Text(" Completa", maxLines = 1)
                }
                Button(
                    onClick = { onConfirm(quad) },
                    modifier = Modifier.weight(1f),
                    enabled = image != null,
                    colors = ButtonDefaults.buttonColors(containerColor = scheme.tertiary, contentColor = scheme.onTertiary)
                ) {
                    Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
                    Text(" Aplicar", maxLines = 1)
                }
            }
        }
    }
}
