package com.example.livetranslate.extraction

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.livetranslate.android.toTextBounds
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import com.example.livetranslate.core.ExtractedNode
import com.example.livetranslate.core.TranslationSessionController
import com.example.livetranslate.translation.TranslationManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class LiveTranslateAccessibilityService : AccessibilityService() {

    @Inject lateinit var sessionController: TranslationSessionController
    @Inject lateinit var translationManager: TranslationManager

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var debounceJob: Job? = null
    private var dirty = false

    companion object {
        @Volatile var instance: LiveTranslateAccessibilityService? = null
            private set

        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
        private const val MIN_BOX_WIDTH_PX = 24
        private const val MIN_BOX_HEIGHT_PX = 18
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        // Translate right away on start, resume or language change, even if the screen is static
        serviceScope.launch {
            combine(
                sessionController.isActive,
                sessionController.sourceLang,
                sessionController.targetLang,
                sessionController.isOcrFallbackEnabled
            ) { active, _, _, _ -> active }.collect { active ->
                if (active) requestRefresh(300L, restart = true) else debounceJob?.cancel()
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !sessionController.isActive.value) return
        val pkg = event.packageName?.toString() ?: return
        val windowChanged = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val moved = windowChanged || event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED
        val ocr = sessionController.isOcrFallbackEnabled.value
        val ignored = pkg == applicationContext.packageName || pkg == SYSTEM_UI_PACKAGE

        if (windowChanged && !ignored) sessionController.updateForegroundPackage(pkg)
        if (ignored && (ocr || !windowChanged)) return
        if (ocr && !moved) return

        if (moved) sessionController.clearOverlays()
        // Content changes must not restart the timer: busy screens would never get translated
        requestRefresh(if (ocr) 650L else 300L, restart = moved)
    }

    // Only called on the main thread
    private fun requestRefresh(delayMs: Long, restart: Boolean) {
        if (restart) {
            debounceJob?.cancel()
        } else if (debounceJob?.isActive == true) {
            dirty = true
            return
        }
        debounceJob = serviceScope.launch {
            delay(delayMs)
            do {
                dirty = false
                refresh()
                if (dirty) delay(500L)
            } while (dirty)
        }
    }

    private suspend fun refresh() {
        val root = rootInActiveWindow ?: return
        val rootPkg = root.packageName?.toString()
        if (rootPkg == applicationContext.packageName ||
            rootPkg == SYSTEM_UI_PACKAGE ||
            rootPkg in sessionController.excludedPackages.value
        ) {
            sessionController.clearOverlays()
            return
        }
        if (sessionController.isOcrFallbackEnabled.value) {
            sessionController.requestOcrScan()
            return
        }

        try {
            val extracted = mutableListOf<ExtractedNode>()
            val metrics = resources.displayMetrics
            traverseLeafNodes(root, extracted, metrics.widthPixels, Int.MAX_VALUE)
            // Each node is already a complete label or paragraph; merging them mixes up sentences
            val translated = translationManager.translateNodes(
                nodes = extracted,
                sourceLang = sessionController.sourceLang.value,
                targetLang = sessionController.targetLang.value,
                onDownloadStateChanged = { sessionController.setDownloadingModel(it) }
            )
            sessionController.updateTranslatedBlocks(translated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Toast.makeText(this, e.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun traverseLeafNodes(
        node: AccessibilityNodeInfo,
        outList: MutableList<ExtractedNode>,
        screenWidth: Int,
        screenHeight: Int,
        depth: Int = 0
    ) {
        if (depth > 80 || !node.isVisibleToUser || node.isPassword) return

        val before = outList.size
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            traverseLeafNodes(child, outList, screenWidth, screenHeight, depth + 1)
        }
        if (outList.size > before) return

        val rawText = node.text?.toString()?.trim()
        if (rawText.isNullOrBlank()) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val isOnScreen = rect.right > 0 && rect.bottom > 0 &&
            rect.left < screenWidth && rect.top < screenHeight
        if (isOnScreen && rect.width() >= MIN_BOX_WIDTH_PX && rect.height() >= MIN_BOX_HEIGHT_PX) {
            val stableId = "${rect.left}_${rect.top}_${rawText.hashCode()}"
            outList.add(ExtractedNode(stableId, rawText, rect.toTextBounds()))
        }
    }

    override fun onInterrupt() {
        debounceJob?.cancel()
        sessionController.clearOverlays()
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
        serviceScope.cancel()
    }
}
