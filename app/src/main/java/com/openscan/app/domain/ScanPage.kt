package com.openscan.app.domain

import java.util.UUID

/** Página en edición. [sourcePath] es una imagen ya enderezada (EXIF aplicado) en caché. */
data class ScanPage(
    val id: String = UUID.randomUUID().toString(),
    val sourcePath: String,
    val quad: Quad = Quad.initial(),
    val filter: ScanFilter = ScanFilter.DOCUMENT,
    val rotation: Int = 0
) {
    fun rotatedRight(): ScanPage = copy(rotation = (rotation + 90) % 360)
}
