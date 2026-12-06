package com.quicktranslate.app.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.getSystemService
import com.quicktranslate.app.data.AppStore
import com.quicktranslate.app.model.HotkeyAction
import com.quicktranslate.app.overlay.TranslateOverlayHost
import com.quicktranslate.app.util.TvCompat
import kotlin.math.abs

/**
 * Accessibility Engine modeled after cmfa-tv's CmfaAccessibilityService:
 * 1. Phone Volume Key Shortcut (Double Vol-, Long Vol+, Vol+ & Vol- Chord) with ZERO volume drift!
 * 2. TV Remote 1-Key Shortcut (Double Menu, Long Menu, Red/Green/Yellow/Blue, Info, or Custom Key)
 * 3. Screen Node Tree Extraction + Android 11+ Silent Screenshot OCR
 * 4. Native TYPE_ACCESSIBILITY_OVERLAY floating window & in-place bubble host (zero FGS background limits)
 */
class TranslateAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())

    // Phone Volume Chord state
    private var volUpPressed = false
    private var volDownPressed = false
    private var volUpDownUptimeMs = 0L
    private var volDownDownUptimeMs = 0L
    private var volChordFiredInCycle = false
    private var lastChordTriggerUptimeMs = 0L

    // Phone Vol- double-tap state (zero volume drop on double-tap; preserves single tap & hold)
    private var volDownSingleTapPending = false
    private var volDownDoubleFired = false
    private var volDownHolding = false
    private var volDownHoldStartedLowering = false
    private val volDownSingleTapRunnable = Runnable {
        if (volDownSingleTapPending) {
            volDownSingleTapPending = false
            adjustVolumeStep(AudioManager.ADJUST_LOWER)
        }
    }
    private val volDownHoldRepeatRunnable = object : Runnable {
        override fun run() {
            if (volDownHolding) {
                volDownHoldStartedLowering = true
                adjustVolumeStep(AudioManager.ADJUST_LOWER)
                mainHandler.postDelayed(this, VOLUME_HOLD_REPEAT_MS)
            }
        }
    }

    // Phone Vol+ long-press state (zero volume raise on long-press; short tap raises 1 notch)
    private var volUpLongPending = false
    private var volUpLongFired = false
    private val volUpLongRunnable = Runnable {
        if (volUpLongPending && !volUpLongFired) {
            volUpLongFired = true
            lastChordTriggerUptimeMs = SystemClock.uptimeMillis()
            dispatchConfiguredShortcutAction(interactiveFocus = TvCompat.isTelevision(this))
        }
    }

    // TV remote double-press / long-press state
    private var lastDoubleCandidateKeyCode = 0
    private var lastDoubleCandidateUpMs = 0L
    private var consumedNonVolKeyUpCode = 0
    private var longMenuPending = false
    private var longMenuFired = false
    private val longMenuRunnable = Runnable {
        if (longMenuPending && !longMenuFired) {
            longMenuFired = true
            dispatchConfiguredShortcutAction(interactiveFocus = true)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        runCatching {
            val info = serviceInfo
            if (info != null) {
                info.flags = info.flags or
                    AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                    AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
                serviceInfo = info
            }
        }
        refreshConfigCache(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Passive listener: we never scrape text in the background; capture runs strictly on user trigger.
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        val action = event.action

        // 1. Allow custom TV remote key recorder dialog in Settings to capture a key press
        val recorder = remoteKeyCaptureListener
        if (recorder != null && !TvCompat.isReservedNavigationKey(keyCode)) {
            if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (recorder.invoke(keyCode)) {
                    consumedNonVolKeyUpCode = keyCode
                    return true
                }
            } else if (action == KeyEvent.ACTION_UP && consumedNonVolKeyUpCode == keyCode) {
                consumedNonVolKeyUpCode = 0
                return true
            }
        }

        if (action == KeyEvent.ACTION_UP && consumedNonVolKeyUpCode == keyCode) {
            consumedNonVolKeyUpCode = 0
            return true
        }

        val isVolumeTrigger = (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) &&
            cachedPhoneVolumeEnabled
        val isTvTrigger = cachedTvShortcutEnabled && isTvShortcutCandidateKey(keyCode)
        if (!isVolumeTrigger && !isTvTrigger) {
            return false
        }

        if (getSystemService<KeyguardManager>()?.isKeyguardLocked == true) {
            return false
        }

        if (isVolumeTrigger) {
            return handleVolumeKeyTrigger(event)
        }

        if (isTvTrigger && handleTvRemoteShortcut(event)) {
            return true
        }

        return false
    }

    private fun isTvShortcutCandidateKey(keyCode: Int): Boolean {
        return when (cachedTvShortcutPreset) {
            "double_menu", "long_menu" -> keyCode == KeyEvent.KEYCODE_MENU
            "prog_red" -> keyCode == KeyEvent.KEYCODE_PROG_RED
            "prog_green" -> keyCode == KeyEvent.KEYCODE_PROG_GREEN
            "prog_yellow" -> keyCode == KeyEvent.KEYCODE_PROG_YELLOW
            "prog_blue" -> keyCode == KeyEvent.KEYCODE_PROG_BLUE
            "info" -> keyCode == KeyEvent.KEYCODE_INFO || keyCode == KeyEvent.KEYCODE_GUIDE
            "custom" -> cachedTvCustomKeyCode > 0 && keyCode == cachedTvCustomKeyCode
            else -> false
        }
    }

    private fun adjustVolumeStep(direction: Int) {
        runCatching {
            val am = getSystemService<AudioManager>() ?: return
            am.adjustSuggestedStreamVolume(
                direction,
                AudioManager.USE_DEFAULT_STREAM_TYPE,
                AudioManager.FLAG_SHOW_UI
            )
        }
    }

    private fun handleVolumeKeyTrigger(event: KeyEvent): Boolean {
        val now = SystemClock.uptimeMillis()
        val isUpKey = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP

        if (volUpPressed && (now - volUpDownUptimeMs) > 2500L) volUpPressed = false
        if (volDownPressed && (now - volDownDownUptimeMs) > 2500L) volDownPressed = false
        if (!volUpPressed && !volDownPressed) volChordFiredInCycle = false

        return when (cachedPhoneVolumeMode) {
            "vol_down_double" -> {
                if (isUpKey) return false
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> {
                        if (event.repeatCount == 0) {
                            if (volDownSingleTapPending &&
                                (now - lastChordTriggerUptimeMs) >= VOLUME_CHORD_COOLDOWN_MS
                            ) {
                                mainHandler.removeCallbacks(volDownSingleTapRunnable)
                                mainHandler.removeCallbacks(volDownHoldRepeatRunnable)
                                volDownSingleTapPending = false
                                volDownHolding = false
                                volDownHoldStartedLowering = false
                                volDownDoubleFired = true
                                lastChordTriggerUptimeMs = now
                                dispatchConfiguredShortcutAction(interactiveFocus = TvCompat.isTelevision(this))
                                return true
                            }
                            volDownDoubleFired = false
                            volDownHolding = true
                            volDownHoldStartedLowering = false
                            mainHandler.removeCallbacks(volDownHoldRepeatRunnable)
                            mainHandler.postDelayed(volDownHoldRepeatRunnable, VOLUME_HOLD_START_MS)
                        }
                        true
                    }

                    KeyEvent.ACTION_UP -> {
                        mainHandler.removeCallbacks(volDownHoldRepeatRunnable)
                        volDownHolding = false
                        if (volDownDoubleFired) {
                            volDownDoubleFired = false
                            return true
                        }
                        if (volDownHoldStartedLowering) {
                            volDownHoldStartedLowering = false
                            return true
                        }
                        volDownSingleTapPending = true
                        mainHandler.removeCallbacks(volDownSingleTapRunnable)
                        mainHandler.postDelayed(volDownSingleTapRunnable, VOLUME_DOUBLE_TAP_DELAY_MS)
                        true
                    }

                    else -> false
                }
            }

            "vol_up_long" -> {
                if (!isUpKey) return false
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> {
                        if (event.repeatCount == 0) {
                            volUpLongPending = true
                            volUpLongFired = false
                            mainHandler.removeCallbacks(volUpLongRunnable)
                            mainHandler.postDelayed(volUpLongRunnable, LONG_PRESS_VOL_MS)
                        }
                        true
                    }

                    KeyEvent.ACTION_UP -> {
                        mainHandler.removeCallbacks(volUpLongRunnable)
                        val fired = volUpLongFired
                        val wasPending = volUpLongPending
                        volUpLongPending = false
                        volUpLongFired = false
                        if (!fired && wasPending) {
                            adjustVolumeStep(AudioManager.ADJUST_RAISE)
                        }
                        true
                    }

                    else -> false
                }
            }

            else -> {
                // "vol_chord": simultaneous Vol+ & Vol- or quick alternating rocker
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> {
                        if (event.repeatCount == 0) {
                            val otherDownAt = if (isUpKey) volDownDownUptimeMs else volUpDownUptimeMs
                            val otherPressed = if (isUpKey) volDownPressed else volUpPressed

                            if (isUpKey) {
                                volUpPressed = true
                                volUpDownUptimeMs = now
                            } else {
                                volDownPressed = true
                                volDownDownUptimeMs = now
                            }

                            val inCooldown = (now - lastChordTriggerUptimeMs) < VOLUME_CHORD_COOLDOWN_MS
                            val simultaneous =
                                otherPressed && abs(volUpDownUptimeMs - volDownDownUptimeMs) <= VOLUME_CHORD_SIMULTANEOUS_MS
                            val quickRockerPair = otherDownAt > 0L && (now - otherDownAt) <= VOLUME_CHORD_ROCKER_MS

                            if (!inCooldown && !volChordFiredInCycle && (simultaneous || quickRockerPair)) {
                                volChordFiredInCycle = true
                                lastChordTriggerUptimeMs = now
                                volUpDownUptimeMs = 0L
                                volDownDownUptimeMs = 0L
                                dispatchConfiguredShortcutAction(interactiveFocus = TvCompat.isTelevision(this))
                                return true
                            }
                        }
                        volChordFiredInCycle
                    }

                    KeyEvent.ACTION_UP -> {
                        val consumeUp = volChordFiredInCycle
                        if (isUpKey) volUpPressed = false else volDownPressed = false
                        if (!volUpPressed && !volDownPressed) {
                            volChordFiredInCycle = false
                        }
                        consumeUp
                    }

                    else -> false
                }
            }
        }
    }

    private fun handleTvRemoteShortcut(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        return when (cachedTvShortcutPreset) {
            "double_menu" -> if (keyCode == KeyEvent.KEYCODE_MENU) handleDoubleTapShortcut(event, keyCode) else false
            "long_menu" -> {
                if (keyCode != KeyEvent.KEYCODE_MENU) return false
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> {
                        if (event.repeatCount == 0) {
                            longMenuPending = true
                            longMenuFired = false
                            mainHandler.removeCallbacks(longMenuRunnable)
                            mainHandler.postDelayed(longMenuRunnable, LONG_PRESS_MENU_MS)
                        }
                        longMenuFired
                    }
                    KeyEvent.ACTION_UP -> {
                        mainHandler.removeCallbacks(longMenuRunnable)
                        val fired = longMenuFired
                        longMenuPending = false
                        longMenuFired = false
                        fired
                    }
                    else -> false
                }
            }
            "prog_red" -> handleSingleKeyShortcut(event, KeyEvent.KEYCODE_PROG_RED)
            "prog_green" -> handleSingleKeyShortcut(event, KeyEvent.KEYCODE_PROG_GREEN)
            "prog_yellow" -> handleSingleKeyShortcut(event, KeyEvent.KEYCODE_PROG_YELLOW)
            "prog_blue" -> handleSingleKeyShortcut(event, KeyEvent.KEYCODE_PROG_BLUE)
            "info" -> if (keyCode == KeyEvent.KEYCODE_INFO || keyCode == KeyEvent.KEYCODE_GUIDE) {
                handleSingleKeyShortcut(event, keyCode)
            } else false
            "custom" -> {
                val target = cachedTvCustomKeyCode
                if (target <= 0 || keyCode != target || TvCompat.isReservedNavigationKey(target)) {
                    false
                } else if (cachedTvCustomDoubleTap) {
                    handleDoubleTapShortcut(event, target)
                } else {
                    handleSingleKeyShortcut(event, target)
                }
            }
            else -> false
        }
    }

    private fun handleSingleKeyShortcut(event: KeyEvent, targetKeyCode: Int): Boolean {
        if (event.keyCode != targetKeyCode) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            TvCompat.dpadSessionActive = true
            consumedNonVolKeyUpCode = targetKeyCode
            dispatchConfiguredShortcutAction(interactiveFocus = true)
            return true
        }
        return event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0
    }

    private fun handleDoubleTapShortcut(event: KeyEvent, targetKeyCode: Int): Boolean {
        val now = SystemClock.uptimeMillis()
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0 &&
                    lastDoubleCandidateKeyCode == targetKeyCode &&
                    now - lastDoubleCandidateUpMs <= DOUBLE_TAP_WINDOW_MS
                ) {
                    lastDoubleCandidateKeyCode = 0
                    lastDoubleCandidateUpMs = 0L
                    TvCompat.dpadSessionActive = true
                    consumedNonVolKeyUpCode = targetKeyCode
                    dispatchConfiguredShortcutAction(interactiveFocus = true)
                    return true
                }
            }
            KeyEvent.ACTION_UP -> {
                lastDoubleCandidateKeyCode = targetKeyCode
                lastDoubleCandidateUpMs = now
            }
        }
        return false
    }

    private fun dispatchConfiguredShortcutAction(interactiveFocus: Boolean) {
        mainHandler.post {
            refreshConfigCache(this)
            val store = AppStore.get(this)
            when (store.hotkeyAction) {
                HotkeyAction.TOGGLE_HUD -> {
                    TranslateOverlayHost.toggleFromShortcut(this, interactiveFocus)
                }
                HotkeyAction.INSTANT_CAPTURE -> {
                    if (TranslateOverlayHost.isShowing && !TranslateOverlayHost.isMinimized) {
                        TranslateOverlayHost.dismiss()
                    } else {
                        TranslateOverlayHost.showAndTriggerCapture(this, interactiveFocus)
                    }
                }
            }
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        cleanupInstance()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanupInstance()
        super.onDestroy()
    }

    private fun cleanupInstance() {
        mainHandler.removeCallbacks(longMenuRunnable)
        mainHandler.removeCallbacks(volUpLongRunnable)
        mainHandler.removeCallbacks(volDownSingleTapRunnable)
        mainHandler.removeCallbacks(volDownHoldRepeatRunnable)
        if (instance === this) {
            instance = null
        }
        TranslateOverlayHost.onAccessibilityDisconnected(this)
    }

    companion object {
        private const val VOLUME_CHORD_SIMULTANEOUS_MS = 500L
        private const val VOLUME_CHORD_ROCKER_MS = 420L
        private const val VOLUME_CHORD_COOLDOWN_MS = 550L
        private const val VOLUME_DOUBLE_TAP_DELAY_MS = 270L
        private const val VOLUME_HOLD_START_MS = 320L
        private const val VOLUME_HOLD_REPEAT_MS = 95L
        private const val DOUBLE_TAP_WINDOW_MS = 420L
        private const val LONG_PRESS_MENU_MS = 480L
        private const val LONG_PRESS_VOL_MS = 420L

        @Volatile
        var instance: TranslateAccessibilityService? = null
            private set

        val isConnected: Boolean
            get() = instance != null

        @Volatile
        var remoteKeyCaptureListener: ((Int) -> Boolean)? = null

        @Volatile
        private var cachedPhoneVolumeEnabled = true

        @Volatile
        private var cachedPhoneVolumeMode = "vol_down_double"

        @Volatile
        private var cachedTvShortcutEnabled = true

        @Volatile
        private var cachedTvShortcutPreset = "double_menu"

        @Volatile
        private var cachedTvCustomKeyCode = 0

        @Volatile
        private var cachedTvCustomDoubleTap = false

        fun refreshConfigCache(context: Context) {
            runCatching {
                val store = AppStore.get(context)
                cachedPhoneVolumeEnabled = store.phoneVolumeShortcutEnabled
                cachedPhoneVolumeMode = store.phoneVolumeTriggerMode
                cachedTvShortcutEnabled = store.tvShortcutEnabled
                cachedTvShortcutPreset = store.tvShortcutPreset
                cachedTvCustomKeyCode = store.tvShortcutCustomKeyCode
                cachedTvCustomDoubleTap = store.tvShortcutCustomDoubleTap
            }
        }
    }
}
