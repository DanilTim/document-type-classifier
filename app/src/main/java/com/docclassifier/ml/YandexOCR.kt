package com.docclassifier.ml

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

object YandexOCR {

    private const val TAG = "YandexOCR"
    private const val API_URL = "https://ocr.api.cloud.yandex.net/ocr/v1/recognizeText"
    private const val API_KEY = ""

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun recognize(bitmap: Bitmap): String = withContext(Dispatchers.IO) {
        try {
            val base64Image = bitmapToBase64(bitmap)

            val json = JSONObject().apply {
                put("mimeType", "image/jpeg")
                put("languageCodes", JSONArray().apply {
                    put("ru")
                    put("en")
                })
                put("model", "page")
                put("content", base64Image)
            }

            val request = Request.Builder()
                .url(API_URL)
                .post(json.toString().toRequestBody("application/json".toMediaType()))
                .addHeader("Authorization", "Api-Key $API_KEY")
                .build()

            val response = client.newCall(request).execute()
            val body = response.body?.string() ?: ""

            Log.d(TAG, "HTTP ${response.code}: ${body.take(200)}")

            if (!response.isSuccessful) {
                Log.e(TAG, "Error: $body")
                return@withContext ""
            }

            parseResponse(body)

        } catch (e: Exception) {
            Log.e(TAG, "OCR error: ${e.message}")
            ""
        }
    }

    private fun bitmapToBase64(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun parseResponse(json: String): String {
        return try {
            val root = JSONObject(json)
            val result = root.getJSONObject("result")
            val textAnnotation = result.getJSONObject("textAnnotation")
            val fullText = textAnnotation.getString("fullText")
            Log.d(TAG, "Text: ${fullText.take(300)}")
            fullText
        } catch (e: Exception) {
            Log.e(TAG, "Parse error: ${e.message}, json: ${json.take(200)}")
            ""
        }
    }
}