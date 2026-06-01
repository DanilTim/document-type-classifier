package com.docclassifier.ml

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * =====================================================
 *  ImagePreprocessor
 * =====================================================
 *
 * Предобработка изображений для подачи в TFLite модель.
 *
 * MobileNetV2 ожидает на входе:
 *   • Размер: 224 × 224 пикселей
 *   • Формат: float32 RGB
 *   • Нормализация: [-1.0, 1.0]  (pixel/127.5 - 1.0)
 *     или [0.0, 1.0] (pixel/255.0) — зависит от модели
 *
 * Для нашей задачи также делаем:
 *   • Центральную обрезку (center crop) чтобы сохранить пропорции
 *   • Лёгкое повышение контраста для лучшего чтения текста
 */
object ImagePreprocessor {

    private const val TAG = "ImagePreprocessor"

    // Размер входа MobileNetV2
    const val INPUT_SIZE = 224
    const val PIXEL_SIZE = 3           // RGB каналы
    const val BATCH_SIZE = 1

    // Размер ByteBuffer = batch * height * width * channels * 4 байта (float32)
    const val BUFFER_SIZE = BATCH_SIZE * INPUT_SIZE * INPUT_SIZE * PIXEL_SIZE * 4


    fun preprocess(bitmap: Bitmap, normalize: Boolean = true): ByteBuffer {
        val startTime = System.currentTimeMillis()

        // Шаг 1: Center Crop — вырезаем квадратную область из центра
        val croppedBitmap = centerCrop(bitmap)

        // Шаг 2: Resize до 224×224
        val resizedBitmap = Bitmap.createScaledBitmap(croppedBitmap, INPUT_SIZE, INPUT_SIZE, true)

        // Шаг 3: Повышаем контраст для документов
        val enhancedBitmap = enhanceContrast(resizedBitmap, contrast = 1.2f)

        // Шаг 4: Конвертируем пиксели в ByteBuffer (float32)
        val byteBuffer = convertToByteBuffer(enhancedBitmap, normalize)

        Log.d(TAG, "Preprocessing done in ${System.currentTimeMillis() - startTime}ms | " +
                   "Input: ${bitmap.width}×${bitmap.height} → Output: ${INPUT_SIZE}×${INPUT_SIZE}")

        // Освобождаем промежуточные битмапы
        if (croppedBitmap != bitmap) croppedBitmap.recycle()
        if (resizedBitmap != croppedBitmap) resizedBitmap.recycle()
        if (enhancedBitmap != resizedBitmap) enhancedBitmap.recycle()

        return byteBuffer
    }


    private fun centerCrop(bitmap: Bitmap): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val minDim = minOf(width, height)

        val startX = (width - minDim) / 2
        val startY = (height - minDim) / 2

        return if (startX == 0 && startY == 0) {
            bitmap  // уже квадратное — не копируем
        } else {
            Bitmap.createBitmap(bitmap, startX, startY, minDim, minDim)
        }
    }


    private fun enhanceContrast(bitmap: Bitmap, contrast: Float): Bitmap {
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint()

        val offset = 128f * (1f - contrast)
        val colorMatrix = ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, offset,
            0f, contrast, 0f, 0f, offset,
            0f, 0f, contrast, 0f, offset,
            0f, 0f, 0f, 1f, 0f
        ))
        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        return result
    }


    private fun convertToByteBuffer(bitmap: Bitmap, normalize: Boolean): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(BUFFER_SIZE).apply {
            order(ByteOrder.nativeOrder())
            rewind()
        }

        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        bitmap.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)

        for (pixelValue in pixels) {
            val r = (pixelValue shr 16 and 0xFF).toFloat()
            val g = (pixelValue shr 8  and 0xFF).toFloat()
            val b = (pixelValue        and 0xFF).toFloat()

            if (normalize) {
                // MobileNetV2 нормализация: диапазон [-1.0, 1.0]
                buffer.putFloat((r - 127.5f) / 127.5f)
                buffer.putFloat((g - 127.5f) / 127.5f)
                buffer.putFloat((b - 127.5f) / 127.5f)
            } else {
                // EfficientNet / общая нормализация: диапазон [0.0, 1.0]
                buffer.putFloat(r / 255.0f)
                buffer.putFloat(g / 255.0f)
                buffer.putFloat(b / 255.0f)
            }
        }

        buffer.rewind()
        return buffer
    }


    fun rotateBitmap(bitmap: Bitmap, degrees: Float): Bitmap {
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }


    fun looksLikeDocument(bitmap: Bitmap): Boolean {
        val sampleSize = 50  // сэмплируем каждый 50й пиксель для скорости
        var lightPixels = 0
        var totalSampled = 0

        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)

        pixels.forEachIndexed { index, pixel ->
            if (index % sampleSize == 0) {
                val r = pixel shr 16 and 0xFF
                val g = pixel shr 8  and 0xFF
                val b = pixel        and 0xFF
                if (r > 180 && g > 180 && b > 180) lightPixels++
                totalSampled++
            }
        }

        val lightRatio = lightPixels.toFloat() / totalSampled
        Log.d(TAG, "Document heuristic: light pixels ratio = ${"%.2f".format(lightRatio)}")
        return lightRatio > 0.30f  // > 30% светлых пикселей → похоже на документ
    }
}
