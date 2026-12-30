package com.openscan.app.ui.screens.editor

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.openscan.app.OpenScanApp
import com.openscan.app.core.BitmapCache
import com.openscan.app.core.PdfGenerator
import com.openscan.app.core.defaultDocumentName
import com.openscan.app.data.DocumentRepository
import com.openscan.app.data.FileStorage
import com.openscan.app.domain.Quad
import com.openscan.app.domain.ScanFilter
import com.openscan.app.domain.ScanPage
import com.openscan.app.domain.ScannedDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

data class SessionUiState(
    val pages: List<ScanPage> = emptyList(),
    val selectedId: String? = null,
    val lastCapturedId: String? = null,
    val sessionRevision: Long = 0L,
    val isImporting: Boolean = false,
    val message: String? = null
) {
    val selectedIndex: Int
        get() {
            val i = pages.indexOfFirst { it.id == selectedId }
            return if (i < 0 && pages.isNotEmpty()) 0 else i
        }
    val selectedPage: ScanPage? get() = pages.getOrNull(selectedIndex)
    val lastCapturedPage: ScanPage? get() = pages.firstOrNull { it.id == lastCapturedId }
}

sealed interface PreviewState {
    data object Idle : PreviewState
    data class Generating(val done: Int, val total: Int) : PreviewState
    data class Ready(val file: File, val pageCount: Int, val revision: Long) : PreviewState
    data class Failed(val message: String) : PreviewState
}

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val done: Int, val total: Int) : ExportState
    data class Done(val document: ScannedDocument) : ExportState
    data class Failed(val message: String) : ExportState
}

/** Estado de la sesión de escaneo actual. Se comparte entre cámara, recorte, editor, organizador y vista previa. */
class SessionViewModel(
    private val repository: DocumentRepository,
    private val storage: FileStorage,
    private val previewPdfGenerator: PdfGenerator = PdfGenerator()
) : ViewModel() {

    private val _state = MutableStateFlow(SessionUiState())
    val state: StateFlow<SessionUiState> = _state.asStateFlow()

    private val _previewPdf = MutableStateFlow<PreviewState>(PreviewState.Idle)
    val previewPdf: StateFlow<PreviewState> = _previewPdf.asStateFlow()

    private val _export = MutableStateFlow<ExportState>(ExportState.Idle)
    val export: StateFlow<ExportState> = _export.asStateFlow()

    private var exportJob: Job? = null
    private var importJob: Job? = null
    private var previewJob: Job? = null
    private var currentPreviewPath: String? = null

    suspend fun createCaptureFile(): File = withContext(Dispatchers.IO) {
        storage.newWorkFile("capture")
    }

    fun releaseCaptureFile(raw: File) {
        viewModelScope.launch(Dispatchers.IO) {
            storage.releaseAndDelete(raw.canonicalPath)
        }
    }

    fun addCapture(raw: File) {
        viewModelScope.launch {
            val file = try {
                storage.importCapture(raw)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                storage.releaseAndDelete(raw.canonicalPath)
                null
            }
            if (file != null) invalidatePreview()
            _state.update { s ->
                if (file == null) {
                    s.copy(message = "No se pudo procesar la foto.")
                } else {
                    val page = ScanPage(sourcePath = file.canonicalPath)
                    s.copy(
                        pages = s.pages + page,
                        selectedId = page.id,
                        lastCapturedId = page.id,
                        sessionRevision = s.sessionRevision + 1L
                    )
                }
            }
        }
    }

    /** Descarta la última foto capturada (útil para repetir una toma desde la cámara). */
    fun retakeLastCapture() {
        val lastId = _state.value.lastCapturedId ?: return
        delete(lastId)
    }

    fun importUris(uris: List<Uri>, onDone: (added: Int) -> Unit = {}) {
        if (uris.isEmpty()) return
        var started = false
        _state.update { s ->
            if (s.isImporting) {
                s
            } else {
                started = true
                s.copy(isImporting = true)
            }
        }
        if (!started) return

        importJob = viewModelScope.launch {
            val files = mutableListOf<File>()
            var failed = 0
            try {
                for (uri in uris) {
                    val file = storage.importFromUri(uri)
                    if (file != null) files += file else failed++
                }
            } catch (e: CancellationException) {
                files.forEach { storage.releaseAndDelete(it.canonicalPath) }
                _state.update { it.copy(isImporting = false) }
                throw e
            }
            if (files.isNotEmpty()) invalidatePreview()
            _state.update { s ->
                val added = files.map { ScanPage(sourcePath = it.canonicalPath) }
                val message = when {
                    failed > 0 && files.isEmpty() ->
                        "No se pudo importar ninguna de las $failed imagen(es) seleccionadas."
                    failed > 0 ->
                        "Se importaron ${files.size} imagen(es). No se pudieron importar $failed."
                    else -> s.message
                }
                s.copy(
                    isImporting = false,
                    pages = s.pages + added,
                    selectedId = added.firstOrNull()?.id ?: s.selectedId,
                    sessionRevision = if (added.isNotEmpty()) s.sessionRevision + 1L else s.sessionRevision,
                    message = message
                )
            }
            onDone(files.size)
        }
    }

    fun select(id: String) = _state.update { it.copy(selectedId = id) }

    fun updateQuad(id: String, quad: Quad) {
        BitmapCache.evictForPage(id)
        invalidatePreview()
        updatePage(id) { it.copy(quad = quad) }
    }

    fun setFilter(id: String, filter: ScanFilter) {
        BitmapCache.evictForPage(id)
        invalidatePreview()
        updatePage(id) { it.copy(filter = filter) }
    }

    fun setFilterForAll(filter: ScanFilter) {
        BitmapCache.clear()
        invalidatePreview()
        _state.update { s ->
            s.copy(
                pages = s.pages.map { it.copy(filter = filter) },
                sessionRevision = s.sessionRevision + 1L
            )
        }
    }

    fun rotate(id: String) {
        BitmapCache.evictForPage(id)
        invalidatePreview()
        updatePage(id) { it.rotatedRight() }
    }

    /** Mueve la página [delta] posiciones (-1 izquierda/arriba, +1 derecha/abajo). */
    fun move(id: String, delta: Int) {
        val from = _state.value.pages.indexOfFirst { it.id == id }
        if (from < 0) return
        moveTo(id, from + delta)
    }

    /** Mueve la página [id] al índice absoluto [targetIndex] manteniendo sincronizado el orden del PDF. */
    fun moveTo(id: String, targetIndex: Int) {
        var changed = false
        _state.update { s ->
            val from = s.pages.indexOfFirst { it.id == id }
            if (from < 0 || targetIndex !in s.pages.indices || from == targetIndex) {
                s
            } else {
                changed = true
                val list = s.pages.toMutableList()
                list.add(targetIndex, list.removeAt(from))
                s.copy(pages = list, sessionRevision = s.sessionRevision + 1L)
            }
        }
        if (changed) invalidatePreview()
    }

    fun delete(id: String) {
        val page = _state.value.pages.firstOrNull { it.id == id } ?: return
        BitmapCache.evictForPage(id)
        invalidatePreview()
        _state.update { s ->
            val index = s.pages.indexOfFirst { it.id == id }
            val rest = s.pages.filterNot { it.id == id }
            val newSelected = if (s.selectedId == id || s.selectedId == null) {
                rest.getOrNull(min(index, rest.lastIndex))?.id
            } else {
                s.selectedId
            }
            val newLastCaptured = if (s.lastCapturedId == id) rest.lastOrNull()?.id else s.lastCapturedId
            s.copy(
                pages = rest,
                selectedId = newSelected,
                lastCapturedId = newLastCaptured,
                sessionRevision = s.sessionRevision + 1L
            )
        }
        viewModelScope.launch(Dispatchers.IO) { storage.deleteWorkFile(page.sourcePath) }
    }

    private fun updatePage(id: String, transform: (ScanPage) -> ScanPage) =
        _state.update { s ->
            s.copy(
                pages = s.pages.map { if (it.id == id) transform(it) else it },
                sessionRevision = s.sessionRevision + 1L
            )
        }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun suggestedName(): String = defaultDocumentName()

    /**
     * Genera (o reutiliza) un único PDF temporal para la vista previa.
     * Se invalida automáticamente cuando cambia [SessionUiState.sessionRevision].
     */
    fun ensurePreviewPdf(force: Boolean = false) {
        val snapshot = _state.value
        val pages = snapshot.pages
        val revision = snapshot.sessionRevision
        if (pages.isEmpty()) {
            invalidatePreview()
            return
        }
        val current = _previewPdf.value
        if (!force && current is PreviewState.Ready && current.revision == revision && current.file.exists()) {
            return
        }
        if (!force && current is PreviewState.Generating) return

        cancelPreview()
        deleteCurrentPreviewFile()

        _previewPdf.value = PreviewState.Generating(0, pages.size)
        previewJob = viewModelScope.launch {
            val previewFile = withContext(Dispatchers.IO) { storage.newPreviewPdfFile() }
            currentPreviewPath = previewFile.canonicalPath
            try {
                val result = previewPdfGenerator.generate(pages, previewFile, "Docluma Preview") { done, total ->
                    _previewPdf.value = PreviewState.Generating(done, total)
                }
                val latestRevision = _state.value.sessionRevision
                if (latestRevision != revision) {
                    withContext(Dispatchers.IO) { storage.releaseAndDelete(previewFile.canonicalPath) }
                    if (currentPreviewPath == previewFile.canonicalPath) currentPreviewPath = null
                    _previewPdf.value = PreviewState.Idle
                    return@launch
                }
                _previewPdf.value = result.fold(
                    onSuccess = {
                        PreviewState.Ready(
                            file = previewFile,
                            pageCount = pages.size,
                            revision = revision
                        )
                    },
                    onFailure = { error ->
                        withContext(Dispatchers.IO) { storage.releaseAndDelete(previewFile.canonicalPath) }
                        if (currentPreviewPath == previewFile.canonicalPath) currentPreviewPath = null
                        PreviewState.Failed(error.message ?: "No se pudo generar la vista previa.")
                    }
                )
            } catch (e: CancellationException) {
                withContext(Dispatchers.IO) { storage.releaseAndDelete(previewFile.canonicalPath) }
                if (currentPreviewPath == previewFile.canonicalPath) currentPreviewPath = null
                _previewPdf.value = PreviewState.Idle
                throw e
            }
        }
    }

    fun cancelPreview() {
        previewJob?.cancel()
        previewJob = null
        if (_previewPdf.value is PreviewState.Generating) {
            _previewPdf.value = PreviewState.Idle
        }
    }

    fun invalidatePreview() {
        previewJob?.cancel()
        previewJob = null
        deleteCurrentPreviewFile()
        _previewPdf.value = PreviewState.Idle
    }

    private fun deleteCurrentPreviewFile() {
        val path = currentPreviewPath ?: return
        currentPreviewPath = null
        viewModelScope.launch(Dispatchers.IO) { storage.releaseAndDelete(path) }
    }

    fun exportPdf(name: String) {
        val snapshot = _state.value
        val pages = snapshot.pages
        if (pages.isEmpty() || _export.value is ExportState.Running) return

        val readyPreview = _previewPdf.value as? PreviewState.Ready
        val canReusePreview = readyPreview != null &&
            readyPreview.revision == snapshot.sessionRevision &&
            readyPreview.file.exists()

        _export.value = ExportState.Running(0, pages.size)
        exportJob = viewModelScope.launch {
            try {
                val result = if (canReusePreview && readyPreview != null) {
                    repository.createDocumentFromPreparedPdf(
                        preparedFile = readyPreview.file,
                        pageCount = readyPreview.pageCount,
                        name = name
                    )
                } else {
                    repository.createDocument(pages, name) { done, total ->
                        _export.value = ExportState.Running(done, total)
                    }
                }
                _export.value = result.fold(
                    onSuccess = { ExportState.Done(it) },
                    onFailure = { ExportState.Failed(it.message ?: "No se pudo generar el PDF.") }
                )
            } catch (e: CancellationException) {
                _export.value = ExportState.Idle
                throw e
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        _export.value = ExportState.Idle
    }

    fun dismissExport() {
        _export.value = ExportState.Idle
    }

    fun fileFor(document: ScannedDocument): File? = repository.fileFor(document)

    /** Descarta la sesión actual y borra sus imágenes temporales y el PDF de vista previa. */
    fun clearSession() {
        exportJob?.cancel()
        exportJob = null
        importJob?.cancel()
        importJob = null
        previewJob?.cancel()
        previewJob = null
        val paths = _state.value.pages.map { it.sourcePath }
        val previewPath = currentPreviewPath
        currentPreviewPath = null
        BitmapCache.clear()
        _state.value = SessionUiState()
        _previewPdf.value = PreviewState.Idle
        _export.value = ExportState.Idle
        viewModelScope.launch(Dispatchers.IO) {
            paths.forEach(storage::deleteWorkFile)
            if (previewPath != null) storage.releaseAndDelete(previewPath)
        }
    }

    override fun onCleared() {
        exportJob?.cancel()
        importJob?.cancel()
        previewJob?.cancel()
        val previewPath = currentPreviewPath
        currentPreviewPath = null
        if (previewPath != null) {
            storage.releaseAndDelete(previewPath)
        }
        super.onCleared()
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as OpenScanApp
                SessionViewModel(app.container.repository, app.container.storage)
            }
        }
    }
}
