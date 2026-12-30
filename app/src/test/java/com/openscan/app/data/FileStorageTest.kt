package com.openscan.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class FileStorageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test(expected = SecurityException::class)
    fun pdfFileRejectsPathTraversal() {
        val storage = FileStorage(tempFolder.newFolder("pdfs"), tempFolder.newFolder("work"))
        storage.pdfFile("../secreto.pdf")
    }

    @Test
    fun pdfFileRejectsSymlinkEscapingPdfDir() {
        val pdfDir = tempFolder.newFolder("pdfs")
        val outside = tempFolder.newFile("outside.pdf").apply { writeText("secret") }
        val link = File(pdfDir, "escape.pdf").toPath()
        val symlinkCreated = try {
            Files.createSymbolicLink(link, outside.toPath())
            true
        } catch (_: Exception) {
            false
        }
        assumeTrue("El sistema no permite crear symlinks en este entorno", symlinkCreated)

        val storage = FileStorage(pdfDir, tempFolder.newFolder("work"))
        val rejected = try {
            storage.pdfFile("escape.pdf")
            false
        } catch (_: SecurityException) {
            true
        }
        assertTrue("El symlink fuera de pdfDir debe ser rechazado", rejected)
    }

    @Test
    fun clearInactiveTempKeepsActiveFileAndDeletesOrphan() = runBlocking {
        val pdfDir = tempFolder.newFolder("pdfs")
        val workDir = tempFolder.newFolder("work")
        val storage = FileStorage(pdfDir, workDir)

        val active = storage.newWorkFile("active").apply { writeText("ok") }
        val orphan = File(workDir, "orphan.jpg").apply { writeText("old") }

        storage.clearInactiveTemp()

        assertTrue(active.exists())
        assertFalse(orphan.exists())
        assertEquals(1, storage.activeWorkCount())

        storage.releaseAndDelete(active.canonicalPath)
        assertFalse(active.exists())
        assertEquals(0, storage.activeWorkCount())
    }

    @Test
    fun previewPdfFileIsProtectedUntilReleased() = runBlocking {
        val pdfDir = tempFolder.newFolder("pdfs")
        val workDir = tempFolder.newFolder("work")
        val storage = FileStorage(pdfDir, workDir)

        val preview = storage.newPreviewPdfFile().apply { writeText("%PDF-1.4") }
        val orphan = File(workDir, "orphan_preview.pdf").apply { writeText("old") }

        storage.clearInactiveTemp()

        assertTrue("El PDF de vista previa activo debe preservarse", preview.exists())
        assertFalse("El PDF huérfano debe eliminarse", orphan.exists())
        assertEquals(1, storage.activeWorkCount())

        storage.releaseAndDelete(preview.canonicalPath)
        assertFalse(preview.exists())
        assertEquals(0, storage.activeWorkCount())
    }

    @Test
    fun deterministicToctouAfterListFilesPreservesNewActiveFile() = runBlocking {
        val pdfDir = tempFolder.newFolder("pdfs")
        val workDir = tempFolder.newFolder("work")
        val storage = FileStorage(pdfDir, workDir)
        val orphan = File(workDir, "orphan_after.jpg").apply { writeText("old") }

        val listedLatch = CountDownLatch(1)
        val resumeCleanupLatch = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()

        try {
            val cleanupFuture = executor.submit {
                runBlocking {
                    storage.clearInactiveTempForTest(
                        onAfterList = {
                            listedLatch.countDown()
                            assertTrue(
                                "Timeout esperando señal para reanudar limpieza",
                                resumeCleanupLatch.await(5, TimeUnit.SECONDS)
                            )
                        }
                    )
                }
            }

            assertTrue("Timeout esperando listFiles()", listedLatch.await(5, TimeUnit.SECONDS))
            val active = storage.newWorkFile("active_after").apply { writeText("active_payload") }
            resumeCleanupLatch.countDown()
            cleanupFuture.get(5, TimeUnit.SECONDS)

            assertFalse("El archivo huérfano debe haberse eliminado", orphan.exists())
            assertTrue("El archivo activo debe permanecer intacto", active.exists())
            assertEquals(1, storage.activeWorkCount())

            storage.releaseAndDelete(active.canonicalPath)
            assertFalse(active.exists())
            assertEquals(0, storage.activeWorkCount())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun deterministicToctouBeforeListFilesPreservesNewActiveFile() = runBlocking {
        val pdfDir = tempFolder.newFolder("pdfs")
        val workDir = tempFolder.newFolder("work")
        val storage = FileStorage(pdfDir, workDir)
        val orphan = File(workDir, "orphan_before.jpg").apply { writeText("old") }

        val beforeListLatch = CountDownLatch(1)
        val resumeCleanupLatch = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()

        try {
            val cleanupFuture = executor.submit {
                runBlocking {
                    storage.clearInactiveTempForTest(
                        onBeforeList = {
                            beforeListLatch.countDown()
                            assertTrue(
                                "Timeout esperando señal antes de listFiles()",
                                resumeCleanupLatch.await(5, TimeUnit.SECONDS)
                            )
                        }
                    )
                }
            }

            assertTrue("Timeout esperando entrada antes de listFiles()", beforeListLatch.await(5, TimeUnit.SECONDS))
            val active = storage.newWorkFile("active_before").apply { writeText("active_payload") }
            resumeCleanupLatch.countDown()
            cleanupFuture.get(5, TimeUnit.SECONDS)

            assertFalse("El archivo huérfano debe haberse eliminado", orphan.exists())
            assertTrue("El archivo activo creado antes de listFiles() debe permanecer intacto", active.exists())
            assertEquals(1, storage.activeWorkCount())

            storage.releaseAndDelete(active.canonicalPath)
            assertFalse(active.exists())
            assertEquals(0, storage.activeWorkCount())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun concurrentNewWorkFileAndClearInactiveTempOnMultiThreadPool() = runBlocking(Dispatchers.Default) {
        val pdfDir = tempFolder.newFolder("pdfs")
        val workDir = tempFolder.newFolder("work")
        val storage = FileStorage(pdfDir, workDir)

        val activeFiles = (1..20).map { i ->
            async {
                val f = storage.newWorkFile("conc_$i").apply { writeText("payload_$i") }
                storage.clearInactiveTemp()
                assertTrue("El archivo activo ${f.name} fue eliminado prematuramente", f.exists())
                f
            }
        }.awaitAll()

        activeFiles.forEach { storage.releaseAndDelete(it.canonicalPath) }
        assertEquals(0, storage.activeWorkCount())
    }

    @Test
    fun importCaptureReleasesRawFileEvenWhenSourceIsUnreadable() = runBlocking {
        val pdfDir = tempFolder.newFolder("pdfs")
        val workDir = tempFolder.newFolder("work")
        val storage = object : FileStorage(pdfDir, workDir) {
            override fun normalize(open: () -> InputStream?): File? = null
        }

        val raw = storage.newWorkFile("capture").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertEquals(1, storage.activeWorkCount())

        val result = storage.importCapture(raw)

        assertEquals(null, result)
        assertFalse(raw.exists())
        assertEquals(0, storage.activeWorkCount())
    }
}
