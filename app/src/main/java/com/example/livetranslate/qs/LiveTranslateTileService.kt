package com.example.livetranslate.qs

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.example.livetranslate.MainActivity
import com.example.livetranslate.core.TranslationSessionController
import com.example.livetranslate.overlay.OverlayForegroundService
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class LiveTranslateTileService : TileService() {

    @Inject lateinit var sessionController: TranslationSessionController

    companion object {
        fun requestTileUpdate(context: Context) {
            requestListeningState(
                context,
                ComponentName(context, LiveTranslateTileService::class.java)
            )
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        syncTileUi()
    }

    override fun onClick() {
        super.onClick()
        if (!Settings.canDrawOverlays(this)) {
            openAppAndCollapse()
            return
        }

        if (sessionController.isActive.value) {
            sessionController.toggleActive()
            startService(
                Intent(this, OverlayForegroundService::class.java).apply {
                    action = OverlayForegroundService.ACTION_STOP_SERVICE
                }
            )
        } else {
            ContextCompat.startForegroundService(
                this,
                Intent(this, OverlayForegroundService::class.java).apply {
                    action = OverlayForegroundService.ACTION_START_OVERLAY
                }
            )
        }
        syncTileUi()
    }

    private fun syncTileUi() {
        val tile = qsTile ?: return
        val hasOverlayPerm = Settings.canDrawOverlays(this)
        val isActive = sessionController.isActive.value

        tile.state = if (hasOverlayPerm && isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (!hasOverlayPerm) {
                "Setup required"
            } else {
                "${sessionController.sourceLang.value.uppercase()} -> ${sessionController.targetLang.value.uppercase()}"
            }
        }
        tile.updateTile()
    }

    private fun openAppAndCollapse() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
