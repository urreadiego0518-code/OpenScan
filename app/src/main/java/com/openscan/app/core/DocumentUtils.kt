package com.openscan.app.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val INVALID_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
private val SPACES = Regex("\\s+")
private val PDF_SUFFIX = Regex("(?i)\\.pdf$")

/** Limpia un nombre para usarlo como nombre de archivo. Devuelve "" si queda vacío. */
fun sanitizeDocumentName(raw: String): String =
    raw.replace(INVALID_CHARS, " ")
        .replace(SPACES, " ")
        .trim()
        .replace(Regex("(?i)\\.pdf"), "")
        .trim()
        .trimStart('.')
        .trimEnd('.')
        .take(80)
        .trim()

fun defaultDocumentName(): String =
    "Escaneo " + SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.getDefault()).format(Date())

fun formatFileSize(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(Locale.getDefault(), "%.0f KB", bytes / 1024.0)
    else -> String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
}
