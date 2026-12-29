package com.example.livetranslate.overlay

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.livetranslate.MainActivity
import android.widget.Toast
import kotlinx.coroutines.withContext
import com.example.livetranslate.core.TranslationSessionController
import com.example.livetranslate.ocr.ScreenOcrFallbackManager
import com.example.livetranslate.qs.LiveTranslateTileService
import com.example.livetranslate.translation.TranslationManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class OverlayForegroundService : Service() {

    companion object {
        const val ACTION_START_OVERLAY = "com.example.livetranslate.action.START_OVERLAY"
        const val ACTION_START_OCR_FALLBACK = "com.example.livetranslate.action.START_OCR_FALLBACK"
        const val ACTION_STOP_SERVICE = "com.example.livetranslate.action.STOP_SERVICE"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private const val CHANNEL_ID = "live_translate_overlay_channel"
        private const val NOTIFICATION_ID = 1001
    }

    @Inject lateinit var sessionController: TranslationSessionController
    @Inject lateinit var translationManager: TranslationManager
    @Inject lateinit var overlayWindowManager: OverlayWindowManager

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var ocrFallbackManager: ScreenOcrFallbackManager
    private var isOverlayShown = false
    private var wasActiveBeforeScreenOff = false

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    wasActiveBeforeScreenOff = sessionController.isActive.value
                    if (wasActiveBeforeScreenOff) sessionController.toggleActive()
                    sessionController.clearOverlays()
                }
                Intent.ACTION_USER_PRESENT -> {
                    if (wasActiveBeforeScreenOff && !sessionController.isActive.value) {
                        sessionController.toggleActive()
                        wasActiveBeforeScreenOff = false
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        ocrFallbackManager = ScreenOcrFallbackManager(
            context = this,
            setOverlayVisible = { visible -> overlayWindowManager.setCanvasVisible(visible) },
            onNodesExtracted = { nodes, bitmap ->
                if (!sessionController.isActive.value) return@ScreenOcrFallbackManager
                val generation = sessionController.generation
                val translated = runCatching { translationManager.translateNodes(
                    nodes = nodes,
                    sourceLang = sessionController.sourceLang.value,
                    targetLang = sessionController.targetLang.value,
                    onDownloadStateChanged = { sessionController.setDownloadingModel(it) }
                ) }.getOrElse {
                    withContext(Dispatchers.Main) { Toast.makeText(this@OverlayForegroundService, it.message, Toast.LENGTH_LONG).show() }
                    emptyList()
                }
                val enriched = translated.map { block ->
                    val colors = BoundingBoxColorSampler.sample(bitmap, block.bounds, pillAlpha = 255)
                    block.copy(
                        backgroundColor = colors.backgroundColor,
                        textColor = colors.textColor
                    )
                }
                if (generation == sessionController.generation) sessionController.updateTranslatedBlocks(enriched)
            },
            onSessionStopped = {
                sessionController.setOcrFallback(false)
                updateNotification("Live Translate Active (Accessibility)")
            },
            sourceLang = { sessionController.sourceLang.value }
        )

        // Turning OCR off in the bubble must also end screen capture
        CoroutineScope(serviceScope.coroutineContext + Dispatchers.Main.immediate).launch {
            sessionController.isOcrFallbackEnabled.collect { if (!it) ocrFallbackManager.stop() }
        }

        serviceScope.launch {
            sessionController.ocrScanRequests.collect {
                if (sessionController.isActive.value && sessionController.isOcrFallbackEnabled.value) {
                    ocrFallbackManager.triggerCleanScan()
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(screenStateReceiver, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_OCR_FALLBACK -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                if (resultCode == Activity.RESULT_OK && data != null) {
                    startTypedForeground("Live Translate Active (OCR Mode)", includeMediaProjection = true)
                    ensureOverlayVisible()
                    sessionController.setOcrFallback(true)
                    if (!sessionController.isActive.value) sessionController.toggleActive()
                    ocrFallbackManager.start(resultCode, data)
                    LiveTranslateTileService.requestTileUpdate(this)

                    // Trigger an initial scan shortly after MediaProjection starts
                    serviceScope.launch {
                        delay(300L)
                        ocrFallbackManager.triggerCleanScan()
                    }
                }
            }
            ACTION_START_OVERLAY, null -> {
                startTypedForeground("Live Translate Active (Accessibility)", includeMediaProjection = false)
                ensureOverlayVisible()
                sessionController.setOcrFallback(false)
                if (!sessionController.isActive.value) sessionController.toggleActive()
                LiveTranslateTileService.requestTileUpdate(this)
            }
        }
        return START_STICKY
    }

    private fun ensureOverlayVisible() {
        if (!isOverlayShown) {
            overlayWindowManager.show(onCloseOverlay = { stopSelf() })
            isOverlayShown = true
        }
    }

    private fun startTypedForeground(contentText: String, includeMediaProjection: Boolean) {
        val notification = buildNotification(contentText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val fgsType = if (includeMediaProjection) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            startForeground(NOTIFICATION_ID, notification, fgsType)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && includeMediaProjection) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Live Translate Overlay",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps the floating translation overlay running"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, OverlayForegroundService::class.java).apply { action = ACTION_STOP_SERVICE },
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Live Translate")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent)
            .build()
    }

    private fun updateNotification(contentText: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(contentText))
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenStateReceiver) }
        ocrFallbackManager.destroy()
        serviceScope.cancel()
        if (isOverlayShown) {
            overlayWindowManager.dismiss()
            isOverlayShown = false
        }
        if (sessionController.isActive.value) sessionController.toggleActive()
        sessionController.clearOverlays()
        LiveTranslateTileService.requestTileUpdate(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
