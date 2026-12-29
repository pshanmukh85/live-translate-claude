package com.example.livetranslate.overlay

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import com.example.livetranslate.core.TextBounds

data class SampledPillColors(
    val backgroundColor: Int,
    val textColor: Int
)

object BoundingBoxColorSampler {

    fun sample(screenBitmap: Bitmap, bounds: TextBounds, pillAlpha: Int = 255): SampledPillColors {
        val width = screenBitmap.width
        val height = screenBitmap.height
        if (width == 0 || height == 0) {
            return SampledPillColors(0xFF181A1F.toInt(), Color.WHITE)
        }

        val margin = 3
        val left = (bounds.left - margin).coerceIn(0, width - 1)
        val right = (bounds.right + margin).coerceIn(0, width - 1)
        val top = (bounds.top - margin).coerceIn(0, height - 1)
        val bottom = (bounds.bottom + margin).coerceIn(0, height - 1)

        val bucketCounts = HashMap<Int, Int>(32)
        val bucketSumR = HashMap<Int, Long>(32)
        val bucketSumG = HashMap<Int, Long>(32)
        val bucketSumB = HashMap<Int, Long>(32)

        fun recordPixel(x: Int, y: Int) {
            val pixel = screenBitmap.getPixel(x, y)
            val r = Color.red(pixel)
            val g = Color.green(pixel)
            val b = Color.blue(pixel)
            val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)

            bucketCounts[key] = (bucketCounts[key] ?: 0) + 1
            bucketSumR[key] = (bucketSumR[key] ?: 0L) + r
            bucketSumG[key] = (bucketSumG[key] ?: 0L) + g
            bucketSumB[key] = (bucketSumB[key] ?: 0L) + b
        }

        val stepX = ((right - left) / 16).coerceAtLeast(1)
        val stepY = ((bottom - top) / 8).coerceAtLeast(1)

        var x = left
        while (x <= right) {
            recordPixel(x, top)
            recordPixel(x, bottom)
            x += stepX
        }
        var y = top
        while (y <= bottom) {
            recordPixel(left, y)
            recordPixel(right, y)
            y += stepY
        }

        val dominantKey = bucketCounts.maxByOrNull { it.value }?.key
            ?: return SampledPillColors(0xFF181A1F.toInt(), Color.WHITE)

        val count = bucketCounts[dominantKey]!!.toInt()
        val avgR = (bucketSumR[dominantKey]!! / count).toInt()
        val avgG = (bucketSumG[dominantKey]!! / count).toInt()
        val avgB = (bucketSumB[dominantKey]!! / count).toInt()

        val opaqueBg = Color.rgb(avgR, avgG, avgB)
        val finalBg = Color.argb(pillAlpha, avgR, avgG, avgB)
        val luminance = ColorUtils.calculateLuminance(opaqueBg)
        val textColor = if (luminance > 0.45) 0xFF121212.toInt() else Color.WHITE

        return SampledPillColors(backgroundColor = finalBg, textColor = textColor)
    }
}
