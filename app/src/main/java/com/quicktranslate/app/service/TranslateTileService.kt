package com.quicktranslate.app.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.quicktranslate.app.MainActivity
import com.quicktranslate.app.overlay.TranslateOverlayHost
import com.quicktranslate.app.overlay.TranslateOverlayService
import com.quicktranslate.app.privilege.SystemPrivilegeManager

/**
 * Quick Settings Tile ("快捷翻译") in the system pull-down Control Center.
 * Tapping toggles the Floating Translator HUD or opens MainActivity if permissions are missing.
 */
class TranslateTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        if (TranslateOverlayHost.isShowing) {
            TranslateOverlayHost.dismiss()
            syncTileState()
            return
        }

        if (SystemPrivilegeManager.canDrawTranslateOverlay(this)) {
            TranslateOverlayService.launchOrShow(this)
            syncTileState()
        } else {
            Toast.makeText(this, "请先授予无障碍或悬浮窗权限", Toast.LENGTH_SHORT).show()
            val intent = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    701,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        tile.state = if (TranslateOverlayHost.isShowing) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (TranslateOverlayHost.isShowing) "悬浮窗已开启" else "点击呼出翻译"
        }
        tile.updateTile()
    }
}
