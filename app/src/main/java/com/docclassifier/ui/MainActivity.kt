package com.docclassifier.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.docclassifier.R
import com.docclassifier.databinding.ActivityMainBinding
import com.docclassifier.ml.ClassificationResult
import com.docclassifier.ml.DocumentAnalysisResult
import com.docclassifier.ml.ImagePreprocessor
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "MainActivity"
    }

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()

    // Временный файл для фото с камеры
    private var tempPhotoFile: File? = null
    private var tempPhotoUri: Uri? = null


    // LAUNCHERS


    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchCamera()
        else Toast.makeText(this, "Нужен доступ к камере", Toast.LENGTH_SHORT).show()
    }

    private val galleryPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchGallery()
        else Toast.makeText(this, "Нужен доступ к галерее", Toast.LENGTH_SHORT).show()
    }

    // Launcher камеры — сохраняет фото во временный файл
    private val cameraLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            tempPhotoUri?.let { uri ->
                val bitmap = loadBitmapFromUri(uri)
                bitmap?.let { viewModel.classifyDocument(it) }
            }
        }
    }

    // Launcher галереи
    private val galleryLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            val bitmap = loadBitmapFromUri(it)
            bitmap?.let { bmp -> viewModel.classifyDocument(bmp) }
        }
    }

    // LIFECYCLE


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupButtons()
        observeViewModel()
    }


    // UI SETUP


    private fun setupButtons() {
        binding.btnCamera.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) launchCamera()
            else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }

        binding.btnGallery.setOnClickListener {
            val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                Manifest.permission.READ_MEDIA_IMAGES
            else Manifest.permission.READ_EXTERNAL_STORAGE

            if (ContextCompat.checkSelfPermission(this, permission)
                == PackageManager.PERMISSION_GRANTED) launchGallery()
            else galleryPermissionLauncher.launch(permission)
        }

        binding.btnRetry.setOnClickListener {
            viewModel.resetToReady()
        }

        binding.btnRetryModel.setOnClickListener {
            viewModel.initializeModel()
        }
    }

    // ================================================
    // OBSERVERS
    // ================================================

    private fun observeViewModel() {
        lifecycleScope.launch {
            viewModel.uiState.collectLatest { state ->
                handleUiState(state)
            }
        }
        lifecycleScope.launch {
            viewModel.currentBitmap.collectLatest { bitmap ->
                bitmap?.let { binding.ivDocument.setImageBitmap(it) }
            }
        }
    }

    private fun handleUiState(state: MainViewModel.UiState) {
        // Скрываем все панели
        hideAllPanels()

        when (state) {
            is MainViewModel.UiState.Idle -> {
                showWelcomePanel()
            }

            is MainViewModel.UiState.DownloadingModel -> {
                showLoadingPanel("📥 Загрузка модели MobileNetV2...")
            }

            is MainViewModel.UiState.DownloadProgress -> {
                showLoadingPanel("📥 Загрузка модели: ${state.percent}%")
                binding.progressBar.progress = state.percent
                binding.progressBar.visibility = View.VISIBLE
            }

            is MainViewModel.UiState.ModelReady -> {
                showWelcomePanel()
                showToast("✅ Модель готова к работе")
            }

            is MainViewModel.UiState.Classifying -> {
                showLoadingPanel("🔍 Анализ документа...")
                binding.ivDocument.visibility = View.VISIBLE
            }

            is MainViewModel.UiState.Result -> {
                showResultPanel(state.result)
            }

            is MainViewModel.UiState.Error -> {
                showErrorPanel(state.message)
            }
        }
    }

    // ================================================
    // ПАНЕЛИ UI
    // ================================================

    private fun hideAllPanels() {
        binding.panelWelcome.visibility    = View.GONE
        binding.panelLoading.visibility    = View.GONE
        binding.panelResult.visibility     = View.GONE
        binding.panelError.visibility      = View.GONE
        binding.progressBar.visibility     = View.GONE
        binding.ivDocument.visibility      = View.GONE
    }

    private fun showWelcomePanel() {
        binding.panelWelcome.visibility = View.VISIBLE
    }

    private fun showLoadingPanel(message: String) {
        binding.panelLoading.visibility = View.VISIBLE
        binding.tvLoadingMessage.text = message
    }

    private fun showErrorPanel(message: String) {
        binding.panelError.visibility = View.VISIBLE
        binding.tvErrorMessage.text = message
    }

    /**
     * Отображение результатов классификации:
     *  - Фото документа
     *  - Лучший результат с большим confidence
     *  - Топ-3 кандидата с progress bar'ами
     *  - Распознанный текст (OCR)
     *  - Метаданные: время обработки, размер
     */
    private fun showResultPanel(result: DocumentAnalysisResult) {
        binding.ivDocument.visibility = View.VISIBLE
        binding.panelResult.visibility = View.VISIBLE

        val best = result.bestMatch

        // ===== ЛУЧШИЙ РЕЗУЛЬТАТ =====
        binding.tvBestDocType.text   = "${best.documentType.emoji} ${best.documentType.displayName}"
        binding.tvBestDescription.text = best.documentType.description
        binding.tvBestConfidence.text  = "${best.confidencePercent}%"
        binding.tvConfidenceLabel.text = best.confidenceLabel

        // Цвет уверенности: зелёный > жёлтый > красный
        val confidenceColor = when {
            best.confidence >= 0.70f -> Color.parseColor("#4CAF50")
            best.confidence >= 0.40f -> Color.parseColor("#FF9800")
            else                     -> Color.parseColor("#F44336")
        }
        binding.tvBestConfidence.setTextColor(confidenceColor)
        binding.cardBestResult.strokeColor = confidenceColor

        // ===== ТОП-3 СПИСОК =====
        val top3Views = listOf(
            Triple(binding.tvRank1Type, binding.tvRank1Conf, binding.progressRank1),
            Triple(binding.tvRank2Type, binding.tvRank2Conf, binding.progressRank2),
            Triple(binding.tvRank3Type, binding.tvRank3Conf, binding.progressRank3)
        )

        result.top3.forEachIndexed { index, classResult ->
            if (index < top3Views.size) {
                val (tvType, tvConf, progress) = top3Views[index]
                tvType.text     = "${classResult.documentType.emoji} ${classResult.documentType.displayName}"
                tvConf.text     = "${classResult.confidencePercent}%"
                progress.progress = classResult.confidencePercent

                // Первый результат — выделяем
                val alpha = if (index == 0) 1.0f else 0.65f
                tvType.alpha  = alpha
                tvConf.alpha  = alpha
                progress.alpha = alpha
            }
        }

        // ===== OCR ТЕКСТ =====
        if (result.extractedText.isNotBlank()) {
            binding.cardOcrText.visibility = View.VISIBLE
            binding.tvOcrText.text = result.extractedText.take(300) +
                    if (result.extractedText.length > 300) "..." else ""
        } else {
            binding.cardOcrText.visibility = View.GONE
        }

        // ===== МЕТАДАННЫЕ =====
        binding.tvMetadata.text =
            "⏱ ${result.processingTimeMs} мс  |  " +
            "📐 ${result.imageWidth}×${result.imageHeight}  |  " +
            "🧠 TFLite + Yandex OCR"

        // ===== ПРЕДУПРЕЖДЕНИЕ если не уверен =====
        binding.tvLowConfidenceWarning.visibility =
            if (!result.isConfident) View.VISIBLE else View.GONE

        binding.btnRetry.visibility = View.VISIBLE
    }
    // камера галерея
    private fun launchCamera() {
        try {
            tempPhotoFile = createTempImageFile()
            tempPhotoUri = FileProvider.getUriForFile(
                this,
                "${packageName}.fileprovider",
                tempPhotoFile!!
            )
            cameraLauncher.launch(tempPhotoUri)
        } catch (e: IOException) {
            Log.e(TAG, "Error creating temp file: ${e.message}")
            Toast.makeText(this, "Ошибка запуска камеры", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchGallery() {
        galleryLauncher.launch("image/*")
    }

    private fun createTempImageFile(): File {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val storageDir = externalCacheDir ?: cacheDir
        return File.createTempFile("DOC_${timestamp}_", ".jpg", storageDir)
    }


    private fun loadBitmapFromUri(uri: Uri): Bitmap? {
        return try {
            val inputStream = contentResolver.openInputStream(uri)
            val bitmap = BitmapFactory.decodeStream(inputStream)
            inputStream?.close()

            // Поворот по EXIF
            val rotationDegrees = getExifRotation(uri)
            if (rotationDegrees != 0f) {
                ImagePreprocessor.rotateBitmap(bitmap, rotationDegrees)
            } else {
                bitmap
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error loading bitmap: ${e.message}")
            null
        }
    }

    private fun getExifRotation(uri: Uri): Float {
        return try {
            contentResolver.openInputStream(uri)?.use { stream ->
                val exif = androidx.exifinterface.media.ExifInterface(stream)
                when (exif.getAttributeInt(
                    androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
                    androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
                )) {
                    androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90  -> 90f
                    androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (e: Exception) { 0f }
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
