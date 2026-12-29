package com.openscan.app.core

import android.graphics.Bitmap
import android.util.LruCache
import com.openscan.app.domain.ScanPage

/**
 * Caché LRU en memoria para vistas previas y miniaturas renderizadas de páginas.
 * Acotada a ~1/8 del heap disponible con un tope máximo de 24 MB.
 */
object BitmapCache {
    private val maxMemoryKb: Int = run {
        val eighthHeapKb = (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt()
        eighthHeapKb.coerceIn(4 * 1024, 24 * 1024)
    }

    private val cache = object : LruCache<String, Bitmap>(maxMemoryKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun keyFor(page: ScanPage, maxSide: Int): String =
        "${page.id}|${page.sourcePath}|${page.quad}|${page.filter}|${page.rotation}|$maxSide"

    fun get(key: String): Bitmap? =
        cache.get(key)?.takeIf { !it.isRecycled }

    fun put(key: String, bitmap: Bitmap) {
        if (!bitmap.isRecycled) {
            cache.put(key, bitmap)
        }
    }

    fun evictForPage(pageId: String) {
        val prefix = "$pageId|"
        val snapshot = cache.snapshot()
        for (k in snapshot.keys) {
            if (k.startsWith(prefix)) cache.remove(k)
        }
    }

    fun clear() {
        cache.evictAll()
    }
}
