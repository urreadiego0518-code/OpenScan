package com.openscan.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.openscan.app.domain.ScannedDocument

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val fileName: String,
    val pageCount: Int,
    val sizeBytes: Long,
    val createdAt: Long
)

fun DocumentEntity.toDomain() = ScannedDocument(
    id = id,
    name = name,
    fileName = fileName,
    pageCount = pageCount,
    sizeBytes = sizeBytes,
    createdAt = createdAt
)
