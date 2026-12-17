package com.openscan.app.ui.screens.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.openscan.app.OpenScanApp
import com.openscan.app.data.DocumentRepository
import com.openscan.app.domain.ScannedDocument
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class HistoryViewModel(private val repository: DocumentRepository) : ViewModel() {

    /** null = cargando. */
    val documents: StateFlow<List<ScannedDocument>?> = repository.observeDocuments()
        .map<List<ScannedDocument>, List<ScannedDocument>?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun fileFor(document: ScannedDocument): File? = repository.fileFor(document)

    fun rename(document: ScannedDocument, newName: String) {
        viewModelScope.launch {
            repository.rename(document, newName)
                .onSuccess { _message.value = "Documento renombrado." }
                .onFailure { _message.value = it.message ?: "No se pudo renombrar." }
        }
    }

    fun delete(document: ScannedDocument) {
        viewModelScope.launch {
            repository.delete(document)
                .onSuccess { _message.value = "Documento borrado." }
                .onFailure { _message.value = it.message ?: "No se pudo borrar." }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as OpenScanApp
                HistoryViewModel(app.container.repository)
            }
        }
    }
}
