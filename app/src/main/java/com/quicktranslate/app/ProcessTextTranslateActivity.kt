package com.quicktranslate.app

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.quicktranslate.app.overlay.TranslateOverlayService
import com.quicktranslate.app.privilege.SystemPrivilegeManager

/**
 * Handles Android system text-selection toolbar ("快捷翻译" via ACTION_PROCESS_TEXT)
 * and Share menu ("分享 -> 快捷翻译" via ACTION_SEND).
 */
class ProcessTextTranslateActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val incoming = when (intent?.action) {
            Intent.ACTION_PROCESS_TEXT ->
                intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty()
            Intent.ACTION_SEND ->
                intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            else -> ""
        }.trim()

        if (incoming.isNotEmpty()) {
            if (SystemPrivilegeManager.canDrawTranslateOverlay(this)) {
                TranslateOverlayService.launchOrShow(this, initialText = incoming)
            } else {
                startActivity(
                    Intent(this, MainActivity::class.java).apply {
                        putExtra(MainActivity.EXTRA_SEED_TEXT, incoming)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                )
            }
        }
        finish()
    }
}
