package com.openscan.app.ui.components

import java.text.DateFormat
import java.util.Date

fun pagesLabel(count: Int): String = if (count == 1) "1 página" else "$count páginas"

fun formatDateTime(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))
