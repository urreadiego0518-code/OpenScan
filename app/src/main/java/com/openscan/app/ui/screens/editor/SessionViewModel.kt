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
    val isImporting: Boolean = false,
    val message: String? = null
) {
    val selectedIndex: Int
        get() {
            val i = pages.indexOfFirst { it.id == selectedId }
            return if (i < 0 && pages.isNotEmpty()) 0 else i
        }
    val selectedPage: ScanPage? get() = pages.getOrNull(selectedIndex)
}

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val done: Int, val total: Int) : ExportState
    data class Done(val document: ScannedDocument) : ExportState
    data class Failed(val message: String) : ExportState
}

/** Estado de la sesión de escaneo actual. Se comparte entre cámara, recorte y editor. */
class SessionViewModel(
    private val repository: DocumentRepository,
    private val storage: FileStorage
) : ViewModel() {

    private val _state = MutableStateFlow(SessionUiState())
    val state: StateFlow<SessionUiState> = _state.asStateFlow()

    private val _export = MutableStateFlow<ExportState>(ExportState.Idle)
    val export: StateFlow<ExportState> = _export.asStateFlow()

    private var exportJob: Job? = null
    private var importJob: Job? = null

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
            _state.update { s ->
                if (file == null) {
                    s.copy(message = "No se pudo procesar la foto.")
                } else {
                    val page = ScanPage(sourcePath = file.absolutePath)
                    s.copy(pages = s.pages + page, selectedId = page.id)
                }
            }
        }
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
            _state.update { s ->
                val added = files.map { ScanPage(sourcePath = it.absolutePath) }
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
                    message = message
                )
            }
            onDone(files.size)
        }
    }

    fun select(id: String) = _state.update { it.copy(selectedId = id) }

    fun updateQuad(id: String, quad: Quad) {
        BitmapCache.evictForPage(id)
        updatePage(id) { it.copy(quad = quad) }
    }

    fun setFilter(id: String, filter: ScanFilter) {
        BitmapCache.evictForPage(id)
        updatePage(id) { it.copy(filter = filter) }
    }

    fun setFilterForAll(filter: ScanFilter) {
        BitmapCache.clear()
        _state.update { s -> s.copy(pages = s.pages.map { it.copy(filter = filter) }) }
    }

    fun rotate(id: String) {
        BitmapCache.evictForPage(id)
        updatePage(id) { it.rotatedRight() }
    }

    /** Mueve la página [delta] posiciones (-1 izquierda, +1 derecha). */
    fun move(id: String, delta: Int) = _state.update { s ->
        val from = s.pages.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in s.pages.indices) {
            s
        } else {
            val list = s.pages.toMutableList()
            list.add(to, list.removeAt(from))
            s.copy(pages = list)
        }
    }

    fun delete(id: String) {
        val page = _state.value.pages.firstOrNull { it.id == id } ?: return
        BitmapCache.evictForPage(id)
        _state.update { s ->
            val index = s.pages.indexOfFirst { it.id == id }
            val rest = s.pages.filterNot { it.id == id }
            val newSelected = if (s.selectedId == id || s.selectedId == null) {
                rest.getOrNull(min(index, rest.lastIndex))?.id
            } else {
                s.selectedId
            }
            s.copy(pages = rest, selectedId = newSelected)
        }
        viewModelScope.launch(Dispatchers.IO) { storage.deleteWorkFile(page.sourcePath) }
    }

    private fun updatePage(id: String, transform: (ScanPage) -> ScanPage) =
        _state.update { s -> s.copy(pages = s.pages.map { if (it.id == id) transform(it) else it }) }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun suggestedName(): String = defaultDocumentName()

    fun exportPdf(name: String) {
        val pages = _state.value.pages
        if (pages.isEmpty() || _export.value is ExportState.Running) return
        _export.value = ExportState.Running(0, pages.size)
        exportJob = viewModelScope.launch {
            try {
                val result = repository.createDocument(pages, name) { done, total ->
                    _export.value = ExportState.Running(done, total)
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

    /** Descarta la sesión actual y borra sus imágenes temporales. */
    fun clearSession() {
        exportJob?.cancel()
        exportJob = null
        importJob?.cancel()
        importJob = null
        val paths = _state.value.pages.map { it.sourcePath }
        BitmapCache.clear()
        _state.value = SessionUiState()
        _export.value = ExportState.Idle
        viewModelScope.launch(Dispatchers.IO) { paths.forEach(storage::deleteWorkFile) }
    }

    override fun onCleared() {
        exportJob?.cancel()
        importJob?.cancel()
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
