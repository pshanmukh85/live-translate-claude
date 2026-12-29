package com.example.livetranslate.overlay

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.livetranslate.MainActivity
import com.example.livetranslate.extraction.LiveTranslateAccessibilityService
import com.example.livetranslate.core.TranslatedBlock
import com.example.livetranslate.core.TranslationSessionController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class OverlayLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    fun onCreate() {
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    }
}

class OverlayWindowManager(
    private val context: Context,
    private val sessionController: TranslationSessionController
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val lifecycleOwner = OverlayLifecycleOwner()

    private var canvasView: ComposeView? = null
    private var canvasWindowManager: WindowManager = windowManager
    private var bubbleView: ComposeView? = null
    private lateinit var bubbleParams: WindowManager.LayoutParams

    fun show(onCloseOverlay: () -> Unit) {
        lifecycleOwner.onCreate()
        attachTranslationCanvas()
        attachFloatingBubble(onCloseOverlay)
    }

    suspend fun setCanvasVisible(visible: Boolean) = withContext(Dispatchers.Main) {
        canvasView?.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        bubbleView?.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    fun dismiss() {
        canvasView?.let { runCatching { canvasWindowManager.removeView(it) } }
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        canvasView = null
        bubbleView = null
        lifecycleOwner.onDestroy()
    }

    private fun attachTranslationCanvas() {
        // Android 12+ blocks all touches under an opaque app overlay. An accessibility
        // overlay is exempt; without the service, stay at 80% opacity instead.
        val service = LiveTranslateAccessibilityService.instance
        val host: Context = service ?: context
        canvasWindowManager = host.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (service != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (service == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) alpha = 0.8f
            // Without this, Android 11+ pushes every box down by the status bar height
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) fitInsetsTypes = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        canvasView = createComposeView(host) {
            val blocks by sessionController.translatedBlocks.collectAsState()
            TranslationCanvasOverlay(blocks = blocks)
        }
        canvasWindowManager.addView(canvasView, params)
    }

    private fun attachFloatingBubble(onCloseOverlay: () -> Unit) {
        val (savedX, savedY) = sessionController.bubblePosition.value
        bubbleParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX
            y = savedY
        }

        bubbleView = createComposeView {
            FloatingQuickSettingsBubble(
                sessionController = sessionController,
                onDrag = { dx, dy ->
                    bubbleParams.x += dx.roundToInt()
                    bubbleParams.y += dy.roundToInt()
                    bubbleView?.let { windowManager.updateViewLayout(it, bubbleParams) }
                },
                onDragEnd = {
                    sessionController.saveBubblePosition(bubbleParams.x, bubbleParams.y)
                },
                onRequestOcrPermission = {
                    val intent = Intent(context, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                },
                onCloseOverlay = onCloseOverlay
            )
        }
        windowManager.addView(bubbleView, bubbleParams)
    }

    private fun createComposeView(host: Context = context, content: @Composable () -> Unit): ComposeView {
        return ComposeView(host).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent(content)
        }
    }
}

@Composable
private fun TranslationCanvasOverlay(blocks: List<TranslatedBlock>) {
    val density = LocalDensity.current
    val isDarkTheme = isSystemInDarkTheme()
    val defaultSurfaceBg = if (isDarkTheme) Color(0xFF181A1F) else Color(0xFFF5F6F8)
    val defaultTextColor = if (isDarkTheme) Color(0xFFF8FAFC) else Color(0xFF111827)

    val padX = with(density) { 4.dp.roundToPx() }
    val padY = with(density) { 2.dp.roundToPx() }

    Box(modifier = Modifier.fillMaxSize()) {
        blocks.forEach { block ->
            val leftPx = (block.bounds.left - padX).coerceAtLeast(0)
            val topPx = (block.bounds.top - padY).coerceAtLeast(0)
            val widthDp = with(density) { (block.bounds.width + padX * 2).toDp() }
            val heightDp = with(density) { (block.bounds.height + padY * 2).toDp() }

            val useDefaultTheme = block.backgroundColor == TranslatedBlock.DEFAULT_PILL_BG
            val opaqueBg = if (useDefaultTheme) defaultSurfaceBg else Color(block.backgroundColor).copy(alpha = 1f)
            val fgColor = if (useDefaultTheme) defaultTextColor else Color(block.textColor)

            Box(
                modifier = Modifier
                    .offset { IntOffset(leftPx, topPx) }
                    .size(width = widthDp, height = heightDp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(opaqueBg)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                AutoSizingOverlayText(
                    text = block.translatedText,
                    color = fgColor,
                    minFontSize = 8.sp,
                    maxFontSize = 22.sp
                )
            }
        }
    }
}
