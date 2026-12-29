package com.example.livetranslate.ocr

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.WindowManager
import com.example.livetranslate.android.toTextBounds
import com.example.livetranslate.core.ExtractedNode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.example.livetranslate.core.BoundingBoxParagraphMerger
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.concurrent.atomic.AtomicBoolean

class ScreenOcrFallbackManager(
    private val context: Context,
    private val setOverlayVisible: suspend (Boolean) -> Unit,
    private val onNodesExtracted: suspend (List<ExtractedNode>, Bitmap) -> Unit,
    private val onSessionStopped: () -> Unit,
    private val sourceLang: () -> String
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val recognizers = java.util.concurrent.ConcurrentHashMap<String, TextRecognizer>()
    private val rescanRequested = AtomicBoolean(false)
    private var projectionCallback: MediaProjection.Callback? = null

    private fun recognizerFor(lang: String): TextRecognizer = recognizers.getOrPut(lang) {
        TextRecognition.getClient(
            when (lang) {
                "ja" -> JapaneseTextRecognizerOptions.Builder().build()
                "zh" -> ChineseTextRecognizerOptions.Builder().build()
                "ko" -> KoreanTextRecognizerOptions.Builder().build()
                "hi" -> DevanagariTextRecognizerOptions.Builder().build()
                else -> TextRecognizerOptions.DEFAULT_OPTIONS
            }
        )
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null

    private val isScanning = AtomicBoolean(false)
    @Volatile private var latestBitmap: Bitmap? = null
    private val bitmapLock = Any()

    private var captureWidth = 0
    private var captureHeight = 0

    fun start(resultCode: Int, data: Intent) {
        stop()

        val projectionManager =
            context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = projectionManager.getMediaProjection(resultCode, data) ?: return
        mediaProjection = projection

        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            captureWidth = bounds.width()
            captureHeight = bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            captureWidth = metrics.widthPixels
            captureHeight = metrics.heightPixels
        }
        val densityDpi = context.resources.displayMetrics.densityDpi

        captureThread = HandlerThread("ScreenOcrCapture").apply { start() }
        val handler = Handler(captureThread!!.looper)

        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                stop()
                onSessionStopped()
            }
        }
        projectionCallback = callback
        projection.registerCallback(callback, handler)

        imageReader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ reader ->
                val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                val bmp = try {
                    imageToBitmap(image, captureWidth, captureHeight)
                } catch (_: Exception) {
                    null
                } finally {
                    image.close()
                }
                if (bmp != null) {
                    synchronized(bitmapLock) {
                        latestBitmap?.recycle()
                        latestBitmap = bmp
                    }
                }
            }, handler)
        }

        virtualDisplay = projection.createVirtualDisplay(
            "LiveTranslateOcrDisplay",
            captureWidth,
            captureHeight,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            handler
        )
    }

    fun triggerCleanScan() {
        if (mediaProjection == null) return
        if (!isScanning.compareAndSet(false, true)) {
            rescanRequested.set(true)
            return
        }

        scope.launch {
            var cleanBitmap: Bitmap? = null
            try {
                // Hide first, then wait, so we never OCR our own translations
                setOverlayVisible(false)
                delay(150L)
                cleanBitmap = synchronized(bitmapLock) {
                    latestBitmap?.takeIf { !it.isRecycled }?.copy(Bitmap.Config.ARGB_8888, false)
                }
            } finally {
                setOverlayVisible(true)
            }

            try {
                val bitmap = cleanBitmap ?: return@launch
                val inputImage = InputImage.fromBitmap(bitmap, 0)
                val visionText = recognizerFor(sourceLang()).process(inputImage).await()

                // Merge lines only inside one detected block, so separate labels stay separate
                val nodes = visionText.textBlocks.flatMap { block ->
                    BoundingBoxParagraphMerger.merge(
                        block.lines.mapNotNull { line ->
                            val box = line.boundingBox ?: return@mapNotNull null
                            val text = line.text.trim()
                            if (text.isEmpty()) return@mapNotNull null
                            ExtractedNode("${box.left}_${box.top}_${text.hashCode()}", text, box.toTextBounds())
                        }
                    )
                }
                onNodesExtracted(nodes, bitmap)
            } finally {
                cleanBitmap?.recycle()
                isScanning.set(false)
                if (rescanRequested.getAndSet(false)) triggerCleanScan()
            }
        }
    }

    private fun imageToBitmap(image: Image, width: Int, height: Int): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * width

        val paddedBitmap = Bitmap.createBitmap(
            width + rowPadding / pixelStride,
            height,
            Bitmap.Config.ARGB_8888
        )
        paddedBitmap.copyPixelsFromBuffer(buffer)

        return if (rowPadding == 0) {
            paddedBitmap
        } else {
            val cropped = Bitmap.createBitmap(paddedBitmap, 0, 0, width, height)
            paddedBitmap.recycle()
            cropped
        }
    }

    fun stop() {
        // Unregister first, or stopping the old session would also kill the new one
        projectionCallback?.let { mediaProjection?.unregisterCallback(it) }
        projectionCallback = null
        synchronized(bitmapLock) {
            latestBitmap?.recycle()
            latestBitmap = null
        }
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        mediaProjection?.stop()
        mediaProjection = null
        captureThread?.quitSafely()
        captureThread = null
    }

    fun destroy() {
        stop()
        recognizers.values.forEach { it.close() }
        scope.cancel()
    }
}
