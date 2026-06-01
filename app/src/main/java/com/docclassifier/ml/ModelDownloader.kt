package com.docclassifier.ml

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object ModelDownloader {

    private const val TAG = "ModelDownloader"
    private const val MODEL_FILENAME = "mobilenet_v2.tflite"

    // MobileNetV2 с TF Hub (публичный, без авторизации)
    private const val MODEL_URL =
        "https://storage.googleapis.com/tfhub-lite-models/google/lite-model/imagenet/mobilenet_v2_100_224/classification/5/default/1.tflite"

    sealed class DownloadResult {
        data class Success(val file: File) : DownloadResult()
        data class Error(val message: String) : DownloadResult()
        object AlreadyExists : DownloadResult()
    }


    suspend fun downloadIfNeeded(
        context: Context,
        onProgress: (Int) -> Unit = {}
    ): DownloadResult = withContext(Dispatchers.IO) {

        val modelFile = File(context.filesDir, MODEL_FILENAME)

        // Уже скачана?
        if (modelFile.exists() && modelFile.length() > 1_000_000) {
            Log.i(TAG, "Model already exists: ${modelFile.length() / 1024}KB")
            return@withContext DownloadResult.AlreadyExists
        }

        return@withContext try {
            Log.i(TAG, "Downloading MobileNetV2 from TF Hub...")
            val url = URL(MODEL_URL)
            val connection = url.openConnection() as HttpURLConnection
            connection.apply {
                connectTimeout = 30_000
                readTimeout    = 60_000
                requestMethod  = "GET"
                connect()
            }

            val fileSize = connection.contentLength
            Log.i(TAG, "Model size: ${fileSize / 1024 / 1024} MB")

            val tempFile = File(context.filesDir, "$MODEL_FILENAME.tmp")
            var downloaded = 0

            connection.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(8 * 1024)
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        output.write(buffer, 0, bytesRead)
                        downloaded += bytesRead
                        if (fileSize > 0) {
                            onProgress((downloaded * 100 / fileSize).coerceIn(0, 100))
                        }
                    }
                }
            }

            // Переименовываем из .tmp в финальное имя (атомарно)
            tempFile.renameTo(modelFile)
            Log.i(TAG, "Model downloaded successfully: ${modelFile.length() / 1024}KB")
            DownloadResult.Success(modelFile)

        } catch (e: Exception) {
            Log.e(TAG, "Download failed: ${e.message}")
            DownloadResult.Error("Ошибка загрузки модели: ${e.message}")
        }
    }


    fun getModelFile(context: Context): File? {
        val file = File(context.filesDir, MODEL_FILENAME)
        return if (file.exists() && file.length() > 0) file else null
    }

    fun isDownloaded(context: Context): Boolean =
        File(context.filesDir, MODEL_FILENAME).let { it.exists() && it.length() > 1_000_000 }
}
