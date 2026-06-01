package com.docclassifier.ui

import android.app.Application
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.docclassifier.ml.DocumentAnalysisResult
import com.docclassifier.ml.DocumentClassifier
import com.docclassifier.ml.ModelDownloader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    sealed class UiState {
        object Idle : UiState()
        object DownloadingModel : UiState()
        data class DownloadProgress(val percent: Int) : UiState()
        object ModelReady : UiState()
        object Classifying : UiState()
        data class Result(val result: DocumentAnalysisResult) : UiState()
        data class Error(val message: String) : UiState()
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _currentBitmap = MutableStateFlow<Bitmap?>(null)
    val currentBitmap: StateFlow<Bitmap?> = _currentBitmap.asStateFlow()

    private var classifier: DocumentClassifier? = null

    init {
        initializeModel()
    }

    fun initializeModel() {
        viewModelScope.launch {
            try {
                val context = getApplication<Application>()
                if (!ModelDownloader.isDownloaded(context)) {
                    _uiState.value = UiState.DownloadingModel
                    ModelDownloader.downloadIfNeeded(context) { progress ->
                        _uiState.value = UiState.DownloadProgress(progress)
                    }
                }
                classifier = DocumentClassifier(context)
                classifier!!.initialize()
                _uiState.value = UiState.ModelReady
                Log.i("MainViewModel", "Classifier ready")
            } catch (e: Exception) {
                Log.e("MainViewModel", "Init error: ${e.message}")
                _uiState.value = UiState.Error("Ошибка инициализации: ${e.message}")
            }
        }
    }

    fun classifyDocument(bitmap: Bitmap) {
        val clf = classifier ?: run {
            _uiState.value = UiState.Error("Классификатор не готов")
            return
        }
        _currentBitmap.value = bitmap
        _uiState.value = UiState.Classifying
        viewModelScope.launch {
            try {
                val result = clf.classify(bitmap)
                _uiState.value = UiState.Result(result)
            } catch (e: Exception) {
                _uiState.value = UiState.Error("Ошибка: ${e.message}")
            }
        }
    }

    fun resetToReady() {
        _uiState.value = UiState.ModelReady
        _currentBitmap.value = null
    }

    override fun onCleared() {
        super.onCleared()
        classifier?.close()
    }
}