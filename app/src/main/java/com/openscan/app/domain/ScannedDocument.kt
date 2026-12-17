package com.openscan.app.domain

data class ScannedDocument(
    val id: Long,
    val name: String,
    val fileName: String,
    val pageCount: Int,
    val sizeBytes: Long,
    val createdAt: Long
)
