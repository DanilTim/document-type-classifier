package com.docclassifier.ml

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.channels.FileChannel
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class DocumentClassifier(private val context: Context) {

    companion object {
        private const val TAG = "DocumentClassifier"
        private const val MODEL_FILE = "mobilenet_v2.tflite"
        private const val NUM_THREADS = 4
        private const val TFLITE_WEIGHT = 0.10f
        private const val OCR_WEIGHT = 0.90f

        private val IMAGENET_TO_DOC_TYPE = mapOf(
            919 to DocumentType.PASSPORT,
            920 to DocumentType.PASSPORT,
            921 to DocumentType.PASSPORT,
            441 to DocumentType.PASSPORT,
            459 to DocumentType.ZAGRANPASSPORT,
            463 to DocumentType.ZAGRANPASSPORT,
            458 to DocumentType.ZAGRANPASSPORT,
            654 to DocumentType.INN,
            653 to DocumentType.INN,
            440 to DocumentType.INN,
            700 to DocumentType.SNILS,
            701 to DocumentType.SNILS,
            799 to DocumentType.BIRTH_CERTIFICATE,
            893 to DocumentType.BIRTH_CERTIFICATE
        )
    }

    private var interpreter: Interpreter? = null
    fun initialize(): Boolean {
        return try {
            val afd = context.assets.openFd(MODEL_FILE)
            val buffer = FileInputStream(afd.fileDescriptor).channel
                .map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
            interpreter = Interpreter(buffer, Interpreter.Options().apply { numThreads = NUM_THREADS })
            Log.i(TAG, "TFLite OK")
            true
        } catch (e: Exception) {
            Log.e(TAG, "TFLite failed: ${e.message}")
            false
        }
    }

    suspend fun classify(bitmap: Bitmap): DocumentAnalysisResult = withContext(Dispatchers.Default) {
        val startTime = System.currentTimeMillis()
        val tfliteScores = runTFLite(bitmap)
        val (ocrScores, extractedText) = runOCR(bitmap)
        val combined = combineScores(tfliteScores, ocrScores)

        val top3 = combined.entries
            .sortedByDescending { it.value }
            .take(3)
            .map { (type, score) ->
                ClassificationResult(type, score.coerceIn(0f, 1f), ClassificationSource.COMBINED)
            }

        DocumentAnalysisResult(
            top3 = top3,
            bestMatch = top3.first(),
            extractedText = extractedText,
            processingTimeMs = System.currentTimeMillis() - startTime,
            imageWidth = bitmap.width,
            imageHeight = bitmap.height
        )
    }

    private fun runTFLite(bitmap: Bitmap): Map<DocumentType, Float> {
        val interp = interpreter ?: return getEqualScores(0.1f)
        return try {
            val input = ImagePreprocessor.preprocess(bitmap, normalize = true)
            val output = Array(1) { FloatArray(1000) }
            interp.run(input, output)
            mapToDocTypes(output[0])
        } catch (e: Exception) {
            Log.e(TAG, "TFLite error: ${e.message}")
            getEqualScores(0.1f)
        }
    }

    private fun mapToDocTypes(probs: FloatArray): Map<DocumentType, Float> {
        val scores = DocumentType.values().associateWith { 0.1f }.toMutableMap()
        IMAGENET_TO_DOC_TYPE.forEach { (idx, type) ->
            if (idx < probs.size) scores[type] = (scores[type] ?: 0f) + probs[idx] * 10f
        }
        scores.remove(DocumentType.UNKNOWN)
        val total = scores.values.sum()
        if (total > 0) scores.entries.forEach { scores[it.key] = it.value / total }
        return scores
    }

    private suspend fun runOCR(bitmap: Bitmap): Pair<Map<DocumentType, Float>, String> {
        return try {
            val text = YandexOCR.recognize(bitmap)
            Log.d(TAG, "OCR: ${text.take(300)}")
            scoreByKeywords(text.lowercase()) to text
        } catch (e: Exception) {
            Log.e(TAG, "OCR error: ${e.message}")
            getEqualScores(0.05f) to ""
        }
    }
    private fun scoreByKeywords(text: String): Map<DocumentType, Float> {
        val scores = mutableMapOf<DocumentType, Float>()
        DocumentType.values().filter { it != DocumentType.UNKNOWN }.forEach { type ->
            var match = 0f
            var total = 0f
            type.keywords.forEach { kw ->
                val w = if (kw.length > 5) 2f else 1f
                total += w
                if (text.contains(kw.lowercase())) {
                    match += w
                    Log.d(TAG, "Match: $kw -> ${type.displayName}")
                }
            }
            scores[type] = if (total > 0) match / total else 0f
        }
        return scores
    }

    private fun combineScores(
        tflite: Map<DocumentType, Float>,
        ocr: Map<DocumentType, Float>
    ): Map<DocumentType, Float> {
        val totalOcr = ocr.values.sum()
        val combined = DocumentType.values()
            .filter { it != DocumentType.UNKNOWN }
            .associateWith { type ->
                val t = tflite[type] ?: 0.1f
                val o = ocr[type] ?: 0f
                if (totalOcr > 0) t * TFLITE_WEIGHT + o * OCR_WEIGHT else t
            }.toMutableMap()
        val total = combined.values.sum()
        if (total > 0) combined.entries.forEach { combined[it.key] = it.value / total }
        return combined
    }

    private fun getEqualScores(v: Float) =
        DocumentType.values().filter { it != DocumentType.UNKNOWN }.associateWith { v }

    fun close() {
        interpreter?.close()
    }
}