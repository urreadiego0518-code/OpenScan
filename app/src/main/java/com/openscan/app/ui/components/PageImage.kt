package com.openscan.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.openscan.app.core.BitmapCache
import com.openscan.app.core.ImageProcessor
import com.openscan.app.domain.ScanPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Muestra la página ya procesada (recorte + filtro + rotación) usando [BitmapCache].
 * - Mantiene visible la imagen anterior durante el recálculo (sin parpadeos).
 * - Coopera con cancelación: nunca inserta en caché ni actualiza la UI con un resultado obsoleto.
 * - No llama a recycle() sobre bitmaps que puedan seguir siendo dibujados por Compose.
 */
@Composable
fun PageImage(
    page: ScanPage,
    maxSide: Int,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit
) {
    val cacheKey = remember(page.id, page.sourcePath, page.quad, page.filter, page.rotation, maxSide) {
        BitmapCache.keyFor(page, maxSide)
    }
    var image by remember(page.id) {
        mutableStateOf(BitmapCache.get(cacheKey)?.asImageBitmap())
    }
    var renderedKey by remember(page.id) {
        mutableStateOf(if (image != null) cacheKey else null)
    }

    LaunchedEffect(cacheKey) {
        val cached = BitmapCache.get(cacheKey)
        if (cached != null) {
            if (isActive && renderedKey != cacheKey) {
                image = cached.asImageBitmap()
                renderedKey = cacheKey
            }
            return@LaunchedEffect
        }
        val rendered = try {
            withContext(Dispatchers.Default) {
                val bmp = ImageProcessor.renderPage(
                    page = page,
                    maxOutputSide = maxSide,
                    checkCancelled = { ensureActive() }
                )
                ensureActive()
                if (bmp != null) {
                    BitmapCache.put(cacheKey, bmp)
                }
                bmp
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: OutOfMemoryError) {
            null
        }
        if (rendered != null && isActive) {
            image = rendered.asImageBitmap()
            renderedKey = cacheKey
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
