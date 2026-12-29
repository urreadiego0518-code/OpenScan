package com.openscan.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE fileName = :fileName LIMIT 1")
    suspend fun findByFileName(fileName: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): DocumentEntity?

    @Insert
    suspend fun insert(entity: DocumentEntity): Long

    @Query("UPDATE documents SET name = :name, fileName = :fileName WHERE id = :id")
    suspend fun rename(id: Long, name: String, fileName: String)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun delete(id: Long)
}
