package com.openscan.app.data

import com.openscan.app.core.EncodedPage
import com.openscan.app.core.PdfGenerator
import com.openscan.app.domain.ScanPage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

private class FakeDocumentDao : DocumentDao {
    private val rows = mutableListOf<DocumentEntity>()
    private val flow = MutableStateFlow<List<DocumentEntity>>(emptyList())
    private var nextId = 1L

    var failInsert: Throwable? = null
    var failRename: Throwable? = null
    var failDelete: Throwable? = null

    override fun observeAll(): Flow<List<DocumentEntity>> = flow

    override suspend fun findByFileName(fileName: String): DocumentEntity? =
        synchronized(rows) { rows.firstOrNull { it.fileName == fileName } }

    override suspend fun findById(id: Long): DocumentEntity? =
        synchronized(rows) { rows.firstOrNull { it.id == id } }

    override suspend fun insert(entity: DocumentEntity): Long {
        failInsert?.let { throw it }
        synchronized(rows) {
            val saved = entity.copy(id = nextId++)
            rows.add(saved)
            flow.value = rows.toList()
            return saved.id
        }
    }

    override suspend fun rename(id: Long, name: String, fileName: String) {
        failRename?.let { throw it }
        synchronized(rows) {
            val i = rows.indexOfFirst { it.id == id }
            if (i >= 0) {
                rows[i] = rows[i].copy(name = name, fileName = fileName)
                flow.value = rows.toList()
            }
        }
    }

    override suspend fun delete(id: Long) {
        failDelete?.let { throw it }
        synchronized(rows) {
            rows.removeAll { it.id == id }
            flow.value = rows.toList()
        }
    }
}

private class ControllableFileStorage(pdfDir: File, workDir: File) : FileStorage(pdfDir, workDir) {
    var failRestore = false
    var failDeleteQuarantine = false

    override fun restoreQuarantinedPdf(quarantine: File, originalFileName: String): Boolean {
        if (failRestore) return false
        return super.restoreQuarantinedPdf(quarantine, originalFileName)
    }

    override fun deleteQuarantinedPdf(quarantine: File): Boolean {
        if (failDeleteQuarantine) return false
        return super.deleteQuarantinedPdf(quarantine)
    }
}

class DocumentRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var dao: FakeDocumentDao
    private lateinit var pdfDir: File
    private lateinit var storage: ControllableFileStorage
    private lateinit var diagnostics: MutableList<String>
    private lateinit var repository: DocumentRepository

    @Before
    fun setup() {
        dao = FakeDocumentDao()
        pdfDir = tempFolder.newFolder("pdfs")
        val workDir = tempFolder.newFolder("work")
        storage = ControllableFileStorage(pdfDir, workDir)
        diagnostics = mutableListOf()
        val fakePdf = PdfGenerator { _, _ ->
            EncodedPage(100, 100, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
        }
        repository = DocumentRepository(dao, storage, fakePdf) { diagnostics.add(it) }
    }

    @Test
    fun createDocumentRemovesPdfWhenDaoInsertFails() = runBlocking {
        dao.failInsert = IllegalStateException("DB insert failed")
        val result = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), "Contrato")

        assertTrue(result.isFailure)
        assertFalse(storage.pdfFile("Contrato.pdf").exists())
    }

    @Test
    fun createDocumentFromPreparedPdfCopiesFileAndRegistersRow() = runBlocking {
        val prepared = storage.newPreviewPdfFile().apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
        val doc = repository.createDocumentFromPreparedPdf(prepared, pageCount = 12, name = "Lote").getOrThrow()

        assertEquals("Lote.pdf", doc.fileName)
        assertEquals(12, doc.pageCount)
        assertEquals(5L, doc.sizeBytes)
        assertTrue(storage.pdfFile("Lote.pdf").exists())
        assertTrue(prepared.exists())
    }

    @Test
    fun createDocumentFromPreparedPdfRollsBackTargetWhenDaoFails() = runBlocking {
        val prepared = storage.newPreviewPdfFile().apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
        dao.failInsert = IllegalStateException("DB insert failed")

        val result = repository.createDocumentFromPreparedPdf(prepared, pageCount = 3, name = "Fallo")

        assertTrue(result.isFailure)
        assertFalse(storage.pdfFile("Fallo.pdf").exists())
        assertTrue(prepared.exists())
    }

    @Test
    fun createDocumentHandlesDuplicateNamesWithoutOverwriting() = runBlocking {
        val d1 = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), "Recibo").getOrThrow()
        val d2 = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), "Recibo").getOrThrow()

        assertEquals("Recibo.pdf", d1.fileName)
        assertEquals("Recibo (2).pdf", d2.fileName)
        assertTrue(storage.pdfFile(d1.fileName).exists())
        assertTrue(storage.pdfFile(d2.fileName).exists())
    }

    @Test
    fun renameRollsBackFileWhenDaoFails() = runBlocking {
        val doc = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), "Original").getOrThrow()
        dao.failRename = IllegalStateException("DB rename failed")

        val renameResult = repository.rename(doc, "NuevoNombre")

        assertTrue(renameResult.isFailure)
        assertTrue(storage.pdfFile("Original.pdf").exists())
        assertFalse(storage.pdfFile("NuevoNombre.pdf").exists())
    }

    @Test
    fun renameUsesCurrentRoomFileNameWhenCallerHoldsStaleSnapshot() = runBlocking {
        val stale = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), "Uno").getOrThrow()
        assertTrue(repository.rename(stale, "Dos").isSuccess)

        val secondRename = repository.rename(stale, "Tres")

        assertTrue(secondRename.isSuccess)
        assertFalse(storage.pdfFile("Uno.pdf").exists())
        assertFalse(storage.pdfFile("Dos.pdf").exists())
        assertTrue(storage.pdfFile("Tres.pdf").exists())
        assertEquals("Tres.pdf", dao.findById(stale.id)?.fileName)
    }

    @Test
    fun renameFailsExplicitlyWhenDocumentNoLongerExists() = runBlocking {
        val doc = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), "Temporal").getOrThrow()
        assertTrue(repository.delete(doc).isSuccess)

        val renameDifferent = repository.rename(doc, "Otro")
        val renameSame = repository.rename(doc, doc.name)

        assertTrue(renameDifferent.isFailure)
        assertTrue(renameDifferent.exceptionOrNull() is IllegalStateException)
        assertTrue(renameSame.isFailure)
        assertTrue(renameSame.exceptionOrNull() is IllegalStateException)
        assertEquals(null, dao.findById(doc.id))
        assertTrue(pdfDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun deleteIsIdempotentAndDoesNotDeleteReusedFileNameWhenRowIsMissing() = runBlocking {
        val first = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), "MismoNombre").getOrThrow()
        assertTrue(repository.delete(first).isSuccess)

        val second = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), "MismoNombre").getOrThrow()
        assertEquals("MismoNombre.pdf", second.fileName)

        val staleDelete = repository.delete(first)

        assertTrue(staleDelete.isSuccess)
        assertNotNull(dao.findById(second.id))
        assertTrue(storage.pdfFile("MismoNombre.pdf").exists())
        assertTrue(diagnostics.any { it.contains("idempotente") })
    }

    @Test
    fun deleteRestoresFileFromQuarantineWhenDaoFails() = runBlocking {
        val doc = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), "Factura").getOrThrow()
        val file = storage.pdfFile(doc.fileName)

        dao.failDelete = IllegalStateException("DB delete failed")
        val deleteResult = repository.delete(doc)

        assertTrue(deleteResult.isFailure)
        assertTrue(file.exists())
        assertFalse(File(pdfDir, "${doc.fileName}.deleting").exists())
    }

    @Test
    fun deletePreservesQuarantineAndLogsWhenBothDaoAndRestoreFail() = runBlocking {
        val doc = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), "Critico").getOrThrow()
        dao.failDelete = IllegalStateException("DB delete failed")
        storage.failRestore = true

        val deleteResult = repository.delete(doc)

        assertTrue(deleteResult.isFailure)
        assertTrue(File(pdfDir, "${doc.fileName}.deleting").exists())
        assertTrue(diagnostics.any { it.contains("CRÍTICO") && it.contains("${doc.fileName}.deleting") })
    }

    @Test
    fun deleteLogsOrphanQuarantineWhenCleanupFailsAfterRoomDelete() = runBlocking {
        val doc = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), "Huérfano").getOrThrow()
        storage.failDeleteQuarantine = true

        val deleteResult = repository.delete(doc)

        assertTrue(deleteResult.isSuccess)
        assertEquals(null, dao.findByFileName(doc.fileName))
        assertTrue(File(pdfDir, "${doc.fileName}.deleting").exists())
        assertTrue(diagnostics.any { it.contains("cuarentena huérfana") })
    }

    @Test
    fun recoverQuarantinedFilesHandlesRestorableAmbiguousAndOrphanedConservatively() = runBlocking {
        val d1 = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), "Restaurable").getOrThrow()
        val q1 = storage.quarantinePdf(d1.fileName)!!
        assertFalse(storage.pdfFile(d1.fileName).exists())

        val d2 = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), "Ambiguo").getOrThrow()
        val q2 = File(pdfDir, "${d2.fileName}.deleting").apply { writeText("duplicado") }

        val q3 = File(pdfDir, "SinRegistro.pdf.deleting").apply { writeText("datos") }

        val report = repository.recoverQuarantinedFiles()

        assertEquals(listOf(d1.fileName), report.restored)
        assertTrue(storage.pdfFile(d1.fileName).exists())
        assertFalse(q1.exists())

        assertEquals(listOf(q2.name), report.preservedAmbiguous)
        assertTrue(q2.exists())

        assertEquals(listOf(q3.name), report.preservedOrphaned)
        assertTrue(q3.exists())
    }

    @Test
    fun concurrentRenameAndDeleteAreSerializedSafely() = runBlocking {
        repeat(50) { iteration ->
            val origName = "Concurrente_$iteration"
            val renamedName = "Renombrado_$iteration"
            val doc = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), origName).getOrThrow()
            val results = listOf(
                async { repository.rename(doc, renamedName) },
                async { repository.delete(doc) }
            ).awaitAll()

            assertEquals(2, results.size)
            val relatedFiles = pdfDir.listFiles()?.filter {
                it.name.startsWith(origName) || it.name.startsWith(renamedName)
            }.orEmpty()
            val quarantineFiles = relatedFiles.filter { it.name.endsWith(".deleting") }
            val pdfFiles = relatedFiles.filter { it.name.endsWith(".pdf") }
            assertTrue("No deben quedar archivos .deleting tras concurrencia limpia", quarantineFiles.isEmpty())

            val origRow = dao.findByFileName("$origName.pdf")
            val renamedRow = dao.findByFileName("$renamedName.pdf")
            when {
                origRow == null && renamedRow == null -> {
                    assertTrue("Si Room borró el documento, no debe quedar PDF en disco", pdfFiles.isEmpty())
                }
                origRow != null && renamedRow == null -> {
                    assertEquals(listOf("$origName.pdf"), pdfFiles.map { it.name })
                }
                origRow == null && renamedRow != null -> {
                    assertEquals(listOf("$renamedName.pdf"), pdfFiles.map { it.name })
                }
                else -> throw AssertionError("Estado inconsistente: ambos registros existen en Room")
            }
        }
    }

    @Test
    fun operationsOnDifferentDocumentsDoNotInterfere() = runBlocking {
        val d1 = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), "DocA").getOrThrow()
        val d2 = repository.createDocument(listOf(ScanPage(sourcePath = "p1.jpg")), "DocB").getOrThrow()

        val results = listOf(
            async { repository.rename(d1, "DocA_Final") },
            async { repository.delete(d2) }
        ).awaitAll()

        assertTrue(results.all { it.isSuccess })
        assertTrue(storage.pdfFile("DocA_Final.pdf").exists())
        assertFalse(storage.pdfFile("DocB.pdf").exists())
    }
}
