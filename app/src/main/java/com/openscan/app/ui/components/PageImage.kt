package com.openscan.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.openscan.app.core.ImageProcessor
import com.openscan.app.domain.ScanPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Muestra la página ya procesada (recorte + filtro + rotación).
 * Mantiene la imagen anterior mientras se calcula la nueva para evitar parpadeos.
 */
@Composable
fun PageImage(
    page: ScanPage,
    maxSide: Int,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit
) {
    val image by produceState<ImageBitmap?>(null, page, maxSide) {
        value = withContext(Dispatchers.Default) {
            try {
                ImageProcessor.renderPage(page, maxSide)?.asImageBitmap()
            } catch (e: OutOfMemoryError) {
                null
            }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val current = image
        if (current != null) {
            Image(
                bitmap = current,
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
    }
}
