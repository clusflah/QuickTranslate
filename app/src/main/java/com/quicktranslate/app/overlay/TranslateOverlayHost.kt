package com.quicktranslate.app.overlay

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.getSystemService
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.quicktranslate.app.MainActivity
import com.quicktranslate.app.R
import com.quicktranslate.app.capture.ScreenCaptureCoordinator
import com.quicktranslate.app.data.AppStore
import com.quicktranslate.app.model.CaptureMode
import com.quicktranslate.app.model.OverlayDisplayMode
import com.quicktranslate.app.model.PageCaptureTranslationResult
import com.quicktranslate.app.model.SupportedLanguages
import com.quicktranslate.app.model.TranslateEngineType
import com.quicktranslate.app.model.TranslatedBlock
import com.quicktranslate.app.model.TranslationResult
import com.quicktranslate.app.privilege.SystemPrivilegeManager
import com.quicktranslate.app.service.TranslateAccessibilityService
import com.quicktranslate.app.translate.TranslationRepository
import com.quicktranslate.app.ui.theme.HudGlassCard
import com.quicktranslate.app.ui.theme.LocalHudColors
import com.quicktranslate.app.ui.theme.QuickTranslateTheme
import com.quicktranslate.app.ui.theme.bouncyClickable
import com.quicktranslate.app.util.TvCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class HudWorkTab { CAPTURE, INPUT }

/**
 * Floating Translator HUD & In-Place Screen Bubble Host.
 * Modeled after cmfa-tv's QuickHudOverlayHost:
 * - Uses TYPE_ACCESSIBILITY_OVERLAY directly when Accessibility Service is connected (zero FGS restrictions)
 * - Dynamically toggles FLAG_NOT_FOCUSABLE so soft keyboard input inside Floating HUD works natively
 *   without hijacking underlying app touches or Back navigation when idle!
 * - Supports switching in 1 tap between Floating HUD Panel & Pixel-Aligned In-Place Screen Bubbles!
 */
object TranslateOverlayHost {

    private val mainHandler = Handler(Looper.getMainLooper())

    private var hostContext: Context? = null
    private var hostScope: CoroutineScope? = null
    private var windowManager: WindowManager? = null
    private var overlayRoot: OverlayRootFrame? = null
    private var composeViewRef: ComposeView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var onDismissedCallback: (() -> Unit)? = null
    private var backCallback: Any? = null
    private var activeTaskJob: Job? = null

    @Volatile
    var isShowing: Boolean = false
        private set

    @Volatile
    var usingAccessibilityOverlay: Boolean = false
        private set

    var isMinimized by mutableStateOf(false)
        private set

    private var activeTab by mutableStateOf(HudWorkTab.CAPTURE)
    private var displayMode by mutableStateOf(OverlayDisplayMode.HUD_PANEL)
    private var interactiveFocus by mutableStateOf(false)
    private var textFieldFocused by mutableStateOf(false)
    private var overlayAlpha by mutableFloatStateOf(0.95f)

    // Capture State
    private var capturing by mutableStateOf(false)
    private var captureError by mutableStateOf<String?>(null)
    private var pageResult by mutableStateOf<PageCaptureTranslationResult?>(null)
    private var peekOriginalPressed by mutableStateOf(false)
    private var selectedBubbleBlock by mutableStateOf<TranslatedBlock?>(null)

    // Input Translate State
    private var inputText by mutableStateOf("")
    private var inputTranslating by mutableStateOf(false)
    private var inputResult by mutableStateOf<TranslationResult?>(null)
    private var inputError by mutableStateOf<String?>(null)

    // Window Position State
    private var panelX: Int = 0
    private var panelY: Int = 0
    private var miniX: Int = 16
    private var miniY: Int = 220
    private var panelPositionInitialized = false

    fun toggleFromShortcut(context: Context, wantFocus: Boolean) {
        mainHandler.post {
            if (!isShowing) {
                show(context = context, interactiveFocus = wantFocus)
            } else if (isMinimized) {
                interactiveFocus = wantFocus
                updateMinimized(false)
            } else {
                val store = AppStore.get(context)
                if (store.closeToMiniBall) {
                    updateMinimized(true)
                } else {
                    dismiss()
                }
            }
        }
    }

    fun showAndTriggerCapture(context: Context, wantFocus: Boolean) {
        mainHandler.post {
            val ok = show(context = context, interactiveFocus = wantFocus, autoCapture = true)
            if (!ok) {
                Toast.makeText(context, "请先授予无障碍或悬浮窗权限", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun show(
        context: Context,
        interactiveFocus: Boolean = false,
        initialInputText: String = "",
        autoCapture: Boolean = false,
        onDismissed: (() -> Unit)? = null,
    ): Boolean {
        val appCtx = context.applicationContext
        if (!SystemPrivilegeManager.canDrawTranslateOverlay(appCtx)) {
            return false
        }

        if (onDismissed != null) {
            onDismissedCallback = onDismissed
        }

        val store = AppStore.get(appCtx)
        overlayAlpha = store.overlayAlpha

        if (overlayRoot != null) {
            this.interactiveFocus = interactiveFocus
            if (isMinimized) {
                updateMinimized(false)
            }
            if (initialInputText.isNotBlank()) {
                displayMode = OverlayDisplayMode.HUD_PANEL
                activeTab = HudWorkTab.INPUT
                inputText = initialInputText
                syncWindowGeometryAndFlags()
                triggerInputTranslation()
            } else if (autoCapture) {
                activeTab = HudWorkTab.CAPTURE
                displayMode = store.overlayDisplayMode
                syncWindowGeometryAndFlags()
                triggerScreenCapture(overrideMode = null)
            } else {
                syncWindowGeometryAndFlags()
            }
            return true
        }

        hostContext = appCtx
        this.interactiveFocus = interactiveFocus
        this.isMinimized = false
        this.textFieldFocused = false
        this.captureError = null
        this.inputError = null
        this.selectedBubbleBlock = null
        this.displayMode = if (initialInputText.isNotBlank()) {
            OverlayDisplayMode.HUD_PANEL
        } else {
            OverlayDisplayMode.HUD_PANEL // Start in panel until capture populates in-place blocks
        }
        this.activeTab = if (initialInputText.isNotBlank()) HudWorkTab.INPUT else HudWorkTab.CAPTURE
        if (initialInputText.isNotBlank()) {
            this.inputText = initialInputText
        }

        val a11yInstance = TranslateAccessibilityService.instance
        val tryA11yFirst = a11yInstance != null &&
            (store.preferAccessibilityOverlay || !Settings.canDrawOverlays(appCtx))

        val baseUiContext: Context = if (tryA11yFirst) a11yInstance!! else context
        val themedCtx = ContextThemeWrapper(baseUiContext, R.style.Theme_QuickTranslate)

        val scope = MainScope()
        hostScope = scope

        val owner = OverlayLifecycleOwner().apply { attachAndCreate() }
        lifecycleOwner = owner

        val root = OverlayRootFrame(
            context = themedCtx,
            onBackPressed = ::handleOverlayBack,
            onOutsideTouch = {
                if (textFieldFocused || this.interactiveFocus) {
                    textFieldFocused = false
                    if (!TvCompat.isTelevision(appCtx)) {
                        this.interactiveFocus = false
                    }
                    syncWindowGeometryAndFlags()
                }
            }
        )

        val composeView = ComposeView(themedCtx).apply {
            isFocusable = true
            isFocusableInTouchMode = true
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(owner))
            setContent {
                QuickTranslateTheme {
                    OverlayRootContent(
                        onDragDelta = { dx, dy -> moveOverlayByDelta(dx, dy) }
                    )
                }
            }
        }

        root.setViewTreeLifecycleOwner(owner)
        root.setViewTreeSavedStateRegistryOwner(owner)
        root.setViewTreeViewModelStoreOwner(owner)
        root.addView(
            composeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val panelWidth = computePanelWidthPx(appCtx)
        if (!panelPositionInitialized) {
            val (ix, iy) = computeDefaultPanelPosition(appCtx, panelWidth)
            panelX = ix
            panelY = iy
            miniX = (12 * appCtx.resources.displayMetrics.density).roundToInt()
            miniY = iy
            panelPositionInitialized = true
        }

        val initFlags = computeDesiredWindowFlags(appCtx)
        var added = false

        if (tryA11yFirst) {
            val a11yWm = a11yInstance?.getSystemService<WindowManager>()
            if (a11yWm != null) {
                val lp = WindowManager.LayoutParams(
                    panelWidth,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    initFlags,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = panelX
                    y = panelY
                    softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                added = runCatching {
                    a11yWm.addView(root, lp)
                    windowManager = a11yWm
                    layoutParams = lp
                    usingAccessibilityOverlay = true
                    true
                }.getOrDefault(false)
            }
        }

        if (!added && Settings.canDrawOverlays(appCtx)) {
            val sysWm = appCtx.getSystemService<WindowManager>()
            if (sysWm != null) {
                val winType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }
                val lp = WindowManager.LayoutParams(
                    panelWidth,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    winType,
                    initFlags,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = panelX
                    y = panelY
                    softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                added = runCatching {
                    sysWm.addView(root, lp)
                    windowManager = sysWm
                    layoutParams = lp
                    usingAccessibilityOverlay = false
                    true
                }.getOrDefault(false)
            }
        }

        if (!added) {
            owner.destroy()
            lifecycleOwner = null
            scope.cancel()
            hostScope = null
            return false
        }

        overlayRoot = root
        composeViewRef = composeView
        isShowing = true
        owner.resume()
        registerBackCallback(root)

        if (initialInputText.isNotBlank()) {
            triggerInputTranslation()
        } else if (autoCapture) {
            triggerScreenCapture(overrideMode = null)
        }
        return true
    }

    fun setTemporarilyHiddenForCapture(hidden: Boolean) {
        mainHandler.post {
            overlayRoot?.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
        }
    }

    fun toggleMinimized() {
        mainHandler.post {
            if (overlayRoot != null) {
                updateMinimized(!isMinimized)
            }
        }
    }

    private fun updateMinimized(minimized: Boolean) {
        if (isMinimized == minimized) return
        isMinimized = minimized
        if (minimized) {
            textFieldFocused = false
            selectedBubbleBlock = null
            if (displayMode == OverlayDisplayMode.IN_PLACE) {
                displayMode = OverlayDisplayMode.HUD_PANEL
            }
        }
        syncWindowGeometryAndFlags()
    }

    fun onConfigurationChanged() {
        mainHandler.post {
            syncWindowGeometryAndFlags()
        }
    }

    fun onAccessibilityDisconnected(context: Context) {
        if (!isShowing || !usingAccessibilityOverlay) return
        val cb = onDismissedCallback
        dismiss(notifyOwner = false)
        if (Settings.canDrawOverlays(context)) {
            show(context = context, onDismissed = cb)
        } else {
            cb?.invoke()
        }
    }

    fun dismiss(notifyOwner: Boolean = true) {
        activeTaskJob?.cancel()
        activeTaskJob = null
        val root = overlayRoot
        unregisterBackCallback(root)
        overlayRoot = null
        composeViewRef = null
        layoutParams = null
        if (root != null) {
            runCatching { windowManager?.removeViewImmediate(root) }
        }
        windowManager = null
        hostContext = null
        usingAccessibilityOverlay = false
        isShowing = false
        textFieldFocused = false
        capturing = false
        inputTranslating = false
        selectedBubbleBlock = null
        lifecycleOwner?.destroy()
        lifecycleOwner = null
        hostScope?.cancel()
        hostScope = null

        val cb = onDismissedCallback
        onDismissedCallback = null
        if (notifyOwner) {
            cb?.invoke()
        }
    }

    private fun handleOverlayBack(): Boolean {
        if (selectedBubbleBlock != null) {
            selectedBubbleBlock = null
            return true
        }
        if (displayMode == OverlayDisplayMode.IN_PLACE) {
            displayMode = OverlayDisplayMode.HUD_PANEL
            syncWindowGeometryAndFlags()
            return true
        }
        if (textFieldFocused) {
            textFieldFocused = false
            syncWindowGeometryAndFlags()
            return true
        }
        val ctx = hostContext
        if (ctx != null && AppStore.get(ctx).closeToMiniBall && !isMinimized) {
            updateMinimized(true)
        } else {
            dismiss()
        }
        return true
    }

    private fun shouldWindowBeFocusable(ctx: Context): Boolean {
        if (isMinimized) return false
        if (displayMode == OverlayDisplayMode.IN_PLACE) return true
        if (activeTab == HudWorkTab.INPUT || textFieldFocused) return true
        if (interactiveFocus || TvCompat.isTelevision(ctx)) return true
        return false
    }

    private fun computeDesiredWindowFlags(ctx: Context): Int {
        val base = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        return if (shouldWindowBeFocusable(ctx)) {
            base
        } else {
            base or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
    }

    private fun syncWindowGeometryAndFlags() {
        val ctx = hostContext ?: return
        val lp = layoutParams ?: return
        val root = overlayRoot ?: return
        val cv = composeViewRef ?: return
        val dm = ctx.resources.displayMetrics

        lp.flags = computeDesiredWindowFlags(ctx)

        when {
            isMinimized -> {
                cv.layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
                lp.width = WindowManager.LayoutParams.WRAP_CONTENT
                lp.height = WindowManager.LayoutParams.WRAP_CONTENT
                lp.x = miniX.coerceIn(0, (dm.widthPixels - (90 * dm.density).roundToInt()).coerceAtLeast(0))
                lp.y = miniY.coerceIn(0, (dm.heightPixels - (60 * dm.density).roundToInt()).coerceAtLeast(0))
            }

            displayMode == OverlayDisplayMode.IN_PLACE && pageResult != null -> {
                cv.layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                lp.width = WindowManager.LayoutParams.MATCH_PARENT
                lp.height = WindowManager.LayoutParams.MATCH_PARENT
                lp.x = 0
                lp.y = 0
            }

            else -> {
                val w = computePanelWidthPx(ctx)
                cv.layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
                lp.width = w
                lp.height = WindowManager.LayoutParams.WRAP_CONTENT
                lp.x = panelX.coerceIn(0, (dm.widthPixels - w).coerceAtLeast(0))
                lp.y = panelY.coerceIn(0, (dm.heightPixels - (120 * dm.density).roundToInt()).coerceAtLeast(0))
            }
        }

        runCatching { windowManager?.updateViewLayout(root, lp) }
    }

    private fun moveOverlayByDelta(dxPx: Float, dyPx: Float) {
        val ctx = hostContext ?: return
        val lp = layoutParams ?: return
        val root = overlayRoot ?: return
        if (displayMode == OverlayDisplayMode.IN_PLACE && !isMinimized) return

        val dm = ctx.resources.displayMetrics
        val curW = root.width.coerceAtLeast((80 * dm.density).roundToInt())
        val curH = root.height.coerceAtLeast((48 * dm.density).roundToInt())
        val nextX = (lp.x + dxPx.roundToInt()).coerceIn(0, (dm.widthPixels - curW).coerceAtLeast(0))
        val nextY = (lp.y + dyPx.roundToInt()).coerceIn(0, (dm.heightPixels - curH).coerceAtLeast(0))
        lp.x = nextX
        lp.y = nextY
        if (isMinimized) {
            miniX = nextX
            miniY = nextY
        } else {
            panelX = nextX
            panelY = nextY
        }
        runCatching { windowManager?.updateViewLayout(root, lp) }
    }

    private fun triggerScreenCapture(overrideMode: CaptureMode?) {
        val ctx = hostContext ?: return
        val scope = hostScope ?: return
        activeTaskJob?.cancel()
        capturing = true
        captureError = null
        selectedBubbleBlock = null

        activeTaskJob = scope.launch {
            val res = ScreenCaptureCoordinator.captureAndTranslateCurrentScreen(
                context = ctx,
                overrideMode = overrideMode,
            )
            capturing = false
            res.onSuccess { page ->
                pageResult = page
                val preferredDisplay = AppStore.get(ctx).overlayDisplayMode
                displayMode = preferredDisplay
                syncWindowGeometryAndFlags()
            }.onFailure { err ->
                captureError = err.message ?: "捕获失败"
                displayMode = OverlayDisplayMode.HUD_PANEL
                syncWindowGeometryAndFlags()
            }
        }
    }

    private fun triggerInputTranslation() {
        val ctx = hostContext ?: return
        val scope = hostScope ?: return
        val raw = inputText.trim()
        if (raw.isEmpty()) {
            inputError = "请输入或粘贴需要翻译的文字"
            return
        }
        activeTaskJob?.cancel()
        inputTranslating = true
        inputError = null

        activeTaskJob = scope.launch {
            val res = TranslationRepository.translateInput(ctx, raw, recordToHistory = true)
            inputTranslating = false
            res.onSuccess { out ->
                inputResult = out
            }.onFailure { err ->
                inputError = err.message ?: "翻译失败"
            }
        }
    }

    @Composable
    private fun OverlayRootContent(
        onDragDelta: (Float, Float) -> Unit,
    ) {
        val ctx = LocalContext.current
        when {
            isMinimized -> {
                MiniFloatingBall(
                    capturing = capturing,
                    onExpand = { updateMinimized(false) },
                    onQuickCapture = {
                        updateMinimized(false)
                        activeTab = HudWorkTab.CAPTURE
                        triggerScreenCapture(overrideMode = null)
                    },
                    onDragDelta = onDragDelta,
                )
            }

            displayMode == OverlayDisplayMode.IN_PLACE && pageResult != null -> {
                InPlaceScreenBubblesOverlay(
                    result = pageResult!!,
                    peekOriginal = peekOriginalPressed,
                    onPeekChange = { peekOriginalPressed = it },
                    selectedBlock = selectedBubbleBlock,
                    onSelectBlock = { selectedBubbleBlock = it },
                    onSwitchToPanel = {
                        AppStore.get(ctx).overlayDisplayMode = OverlayDisplayMode.HUD_PANEL
                        displayMode = OverlayDisplayMode.HUD_PANEL
                        syncWindowGeometryAndFlags()
                    },
                    onRecapture = { forceOcr ->
                        triggerScreenCapture(if (forceOcr) CaptureMode.OCR_ONLY else null)
                    },
                    onClose = { dismiss() },
                )
            }

            else -> {
                HudPanelCard(
                    onDragDelta = onDragDelta,
                )
            }
        }
    }

    @Composable
    private fun MiniFloatingBall(
        capturing: Boolean,
        onExpand: () -> Unit,
        onQuickCapture: () -> Unit,
        onDragDelta: (Float, Float) -> Unit,
    ) {
        val ext = LocalHudColors.current
        HudGlassCard(
            cornerRadius = 24.dp,
            highlighted = true,
            elevated = true,
            alphaOverride = 0.94f,
            modifier = Modifier
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDragDelta(dragAmount.x, dragAmount.y)
                    }
                }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(ext.accentCyan.copy(alpha = 0.18f))
                        .clickable { onExpand() }
                ) {
                    if (capturing) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = ext.accentCyan,
                            modifier = Modifier.size(14.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Translate,
                            contentDescription = "展开悬浮窗",
                            tint = ext.accentCyan,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Text(
                    text = "捕获译",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.clickable { onQuickCapture() }
                )
            }
        }
    }

    @Composable
    private fun HudPanelCard(
        onDragDelta: (Float, Float) -> Unit,
    ) {
        val ctx = LocalContext.current
        val ext = LocalHudColors.current
        val store = remember(ctx) { AppStore.get(ctx) }
        var targetLang by remember { mutableStateOf(store.targetLang) }
        var engineType by remember { mutableStateOf(store.engineType) }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color.Transparent,
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 2.dp)
        ) {
            HudGlassCard(
                cornerRadius = 18.dp,
                highlighted = true,
                elevated = true,
                alphaOverride = if (ext.isDark) overlayAlpha else 0.98f,
                modifier = Modifier.fillMaxWidth()
            ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                // 1. Draggable Top Header Bar
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                onDragDelta(dragAmount.x, dragAmount.y)
                            }
                        }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Translate,
                        contentDescription = null,
                        tint = ext.accentCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "极速译 HUD",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )

                    // Engine toggle pill (Free <-> AI)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(ext.recessedSurface)
                            .border(0.8.dp, ext.cardBorder, RoundedCornerShape(8.dp))
                            .bouncyClickable {
                                val next = if (engineType == TranslateEngineType.FREE_WEB) {
                                    TranslateEngineType.AI_LLM
                                } else {
                                    TranslateEngineType.FREE_WEB
                                }
                                engineType = next
                                store.engineType = next
                            }
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (engineType == TranslateEngineType.AI_LLM) "AI引擎" else "免费引擎",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (engineType == TranslateEngineType.AI_LLM) ext.accentViolet else ext.accentCyan,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    // Open Main App Settings
                    IconButton(
                        onClick = {
                            runCatching {
                                ctx.startActivity(
                                    Intent(ctx, MainActivity::class.java)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                            updateMinimized(true)
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "打开主程序",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    // Minimize to Floating Capsule
                    IconButton(
                        onClick = { updateMinimized(true) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = "最小化为悬浮球",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }

                    // Close Overlay
                    IconButton(
                        onClick = { dismiss() },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                // 2. Mode Switcher (Page Capture vs Input Translate) + Target Language Pills
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SegTabChip(
                        selected = activeTab == HudWorkTab.CAPTURE,
                        icon = Icons.Rounded.DocumentScanner,
                        label = "捕获页面",
                        onClick = {
                            activeTab = HudWorkTab.CAPTURE
                            textFieldFocused = false
                            syncWindowGeometryAndFlags()
                        }
                    )
                    SegTabChip(
                        selected = activeTab == HudWorkTab.INPUT,
                        icon = Icons.Rounded.EditNote,
                        label = "输入翻译",
                        onClick = {
                            activeTab = HudWorkTab.INPUT
                            syncWindowGeometryAndFlags()
                        }
                    )

                    Spacer(modifier = Modifier.weight(1f))

                    // Cycle Target Language Pill
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                    ) {
                        for (lang in listOf("zh-CN", "en", "ja")) {
                            val active = targetLang.equals(lang, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (active) ext.accentCyan.copy(alpha = 0.2f) else ext.recessedSurface)
                                    .border(
                                        0.8.dp,
                                        if (active) ext.accentCyan else ext.cardBorder,
                                        RoundedCornerShape(7.dp)
                                    )
                                    .clickable {
                                        targetLang = lang
                                        store.targetLang = lang
                                    }
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = SupportedLanguages.shortOf(lang),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) ext.accentCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = ext.cardBorder)

                // 3. Tab Body
                when (activeTab) {
                    HudWorkTab.CAPTURE -> CaptureTabBody()
                    HudWorkTab.INPUT -> InputTabBody()
                }
            }
            }
        }
    }

    @Composable
    private fun SegTabChip(
        selected: Boolean,
        icon: androidx.compose.ui.graphics.vector.ImageVector,
        label: String,
        onClick: () -> Unit,
    ) {
        val ext = LocalHudColors.current
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(if (selected) ext.accentCyan else ext.recessedSurface)
                .bouncyClickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    @Composable
    private fun CaptureTabBody() {
        val ctx = LocalContext.current
        val ext = LocalHudColors.current
        val store = remember(ctx) { AppStore.get(ctx) }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Action Buttons Row
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Primary: Smart Dual-Mode Capture
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ext.accentCyan)
                        .bouncyClickable(enabled = !capturing) {
                            triggerScreenCapture(overrideMode = null)
                        }
                        .padding(vertical = 8.dp, horizontal = 8.dp)
                ) {
                    if (capturing) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "识别中...",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "一键捕获",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }

                // Force Screenshot OCR button (for images/games/manga)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(ext.recessedSurface)
                        .border(1.dp, ext.cardBorder, RoundedCornerShape(10.dp))
                        .bouncyClickable(enabled = !capturing) {
                            triggerScreenCapture(overrideMode = CaptureMode.OCR_ONLY)
                        }
                        .padding(vertical = 8.dp, horizontal = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = null,
                        tint = ext.accentViolet,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "截屏OCR",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                    )
                }

                // Switch to In-Place Screen Overlay Bubbles
                if (pageResult != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(ext.accentViolet.copy(alpha = 0.18f))
                            .border(1.dp, ext.accentViolet.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                            .bouncyClickable {
                                store.overlayDisplayMode = OverlayDisplayMode.IN_PLACE
                                displayMode = OverlayDisplayMode.IN_PLACE
                                syncWindowGeometryAndFlags()
                            }
                            .padding(vertical = 8.dp, horizontal = 9.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Layers,
                            contentDescription = null,
                            tint = ext.accentViolet,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "原位贴字",
                            style = MaterialTheme.typography.labelMedium,
                            color = ext.accentViolet,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            if (!captureError.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ext.danger.copy(alpha = 0.14f))
                        .border(1.dp, ext.danger.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = captureError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.danger,
                    )
                }
            }

            val page = pageResult
            if (page == null && !capturing && captureError == null) {
                Text(
                    text = "点击「一键捕获当前页」自动提取屏幕上所有文字并翻译；遇到图片、漫画或游戏画面可点「截屏OCR」。捕获后可一键切换为「原位贴字」覆盖在原文位置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
            } else if (page != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${if (page.usedOcr) "截屏OCR" else "无障碍节点"} · ${page.blocks.size}段 · ${page.providerName} (${page.elapsedMs}ms)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                copyToClipboard(ctx, page.combinedTranslated)
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            tint = ext.accentCyan,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "复制全部",
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.accentCyan,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 270.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 4.dp)
                ) {
                    items(page.blocks, key = { it.id }) { blk ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ext.recessedSurface)
                                .border(0.8.dp, ext.cardBorder, RoundedCornerShape(10.dp))
                                .clickable { copyToClipboard(ctx, blk.translated) }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = blk.original,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = blk.translated,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun InputTabBody() {
        val ctx = LocalContext.current
        val ext = LocalHudColors.current

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = {
                    Text(
                        "在此输入或粘贴要翻译的词句...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                minLines = 2,
                maxLines = 4,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { triggerInputTranslation() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ext.accentCyan,
                    unfocusedBorderColor = ext.cardBorder,
                    focusedContainerColor = ext.recessedSurface,
                    unfocusedContainerColor = ext.recessedSurface,
                ),
                shape = RoundedCornerShape(11.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { st ->
                        if (textFieldFocused != st.isFocused) {
                            textFieldFocused = st.isFocused
                            syncWindowGeometryAndFlags()
                        }
                    }
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Paste from Clipboard & Translate immediately
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(ext.recessedSurface)
                        .border(1.dp, ext.cardBorder, RoundedCornerShape(9.dp))
                        .bouncyClickable {
                            val clipTxt = readClipboardText(ctx)
                            if (clipTxt.isNotBlank()) {
                                inputText = clipTxt
                                triggerInputTranslation()
                            } else {
                                Toast.makeText(ctx, "剪贴板为空或系统限制后台读取，请长按输入框粘贴", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentPaste,
                        contentDescription = null,
                        tint = ext.accentCyan,
                        modifier = Modifier.size(14.dp)
                    )
                    Text("粘贴并译", style = MaterialTheme.typography.labelMedium)
                }

                if (inputText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(ext.recessedSurface)
                            .border(1.dp, ext.cardBorder, RoundedCornerShape(9.dp))
                            .clickable {
                                inputText = ""
                                inputResult = null
                                inputError = null
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text("清空", style = MaterialTheme.typography.labelMedium)
                    }
                }

                Spacer(Modifier.weight(1f))

                // Translate Button
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(ext.accentCyan)
                        .bouncyClickable(enabled = !inputTranslating) {
                            triggerInputTranslation()
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    if (inputTranslating) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Text(
                        text = if (inputTranslating) "翻译中..." else "立即翻译",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }

            if (!inputError.isNullOrBlank()) {
                Text(
                    text = inputError!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.danger,
                )
            }

            val res = inputResult
            if (res != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(ext.recessedSurface)
                        .border(1.dp, ext.accentCyan.copy(alpha = 0.35f), RoundedCornerShape(11.dp))
                        .clickable { copyToClipboard(ctx, res.translatedText) }
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${res.providerName} · -> ${SupportedLanguages.shortOf(res.targetLang)} (${res.elapsedMs}ms)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                tint = ext.accentCyan,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "点此复制",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.accentCyan
                            )
                        }
                    }
                    Text(
                        text = res.translatedText,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }

    /**
     * Pixel-aligned In-Place Screen Overlay Bubbles!
     * Uses real-time `positionOnScreen()` offset compensation so every bubble lands on the exact
     * screen pixel rect regardless of status bar height, display cutout, or split-screen offset.
     */
    @Composable
    private fun InPlaceScreenBubblesOverlay(
        result: PageCaptureTranslationResult,
        peekOriginal: Boolean,
        onPeekChange: (Boolean) -> Unit,
        selectedBlock: TranslatedBlock?,
        onSelectBlock: (TranslatedBlock?) -> Unit,
        onSwitchToPanel: () -> Unit,
        onRecapture: (forceOcr: Boolean) -> Unit,
        onClose: () -> Unit,
    ) {
        val ctx = LocalContext.current
        val ext = LocalHudColors.current
        val density = LocalDensity.current
        val textMeasurer = rememberTextMeasurer()

        var rootScreenX by remember { mutableIntStateOf(0) }
        var rootScreenY by remember { mutableIntStateOf(0) }
        var rootHeightPx by remember { mutableIntStateOf(0) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (peekOriginal) 0.02f else 0.14f))
                .onGloballyPositioned { coords ->
                    val pos = coords.positionOnScreen()
                    rootScreenX = pos.x.roundToInt()
                    rootScreenY = pos.y.roundToInt()
                    rootHeightPx = coords.size.height
                }
                .pointerInput(selectedBlock) {
                    detectTapGestures {
                        if (selectedBlock != null) {
                            onSelectBlock(null)
                        }
                    }
                }
        ) {
            // 1. Render translated blocks cleanly over their exact screen Rects:
            //    - Follow original text size (Android 11+ extraRenderingInfo.textSizeInPx / OCR line height)
            //    - Dynamically shrink font via TextMeasurer to fit available width & height without squeezing/truncating
            //    - Respect both right-hand and below neighbor boundaries so adjacent bubbles never collide
            val bubbleAlpha = if (peekOriginal) 0.08f else 1f
            val displayBlocks = result.blocks
                .filter { !it.translated.trim().equals(it.original.trim(), ignoreCase = true) }
                .ifEmpty { result.blocks }
            val screenBounds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching { ctx.getSystemService<WindowManager>()?.maximumWindowMetrics?.bounds }.getOrNull()
            } else null
            val screenW = screenBounds?.width()?.takeIf { it > 0 } ?: ctx.resources.displayMetrics.widthPixels
            val screenH = screenBounds?.height()?.takeIf { it > 0 } ?: ctx.resources.displayMetrics.heightPixels
            val scaledDensity = (density.density * density.fontScale).coerceAtLeast(1f)

            for (blk in displayBlocks) {
                val localLeftPx = (blk.bounds.left - rootScreenX).coerceAtLeast(2)
                val localTopPx = (blk.bounds.top - rootScreenY).coerceAtLeast(2)

                // Detect nearest sibling block on the same horizontal row to the right
                val rightNeighborLeftPx = displayBlocks
                    .filter { other ->
                        other.id != blk.id &&
                            other.bounds.left >= blk.bounds.left + 20 &&
                            minOf(other.bounds.bottom, blk.bounds.bottom) - maxOf(other.bounds.top, blk.bounds.top) > 8
                    }
                    .minOfOrNull { it.bounds.left - rootScreenX }

                // Detect nearest block directly underneath to cap vertical growth and prevent row collisions
                val belowNeighborTopPx = displayBlocks
                    .filter { other ->
                        other.id != blk.id &&
                            other.bounds.top >= blk.bounds.bottom - 4 &&
                            minOf(other.bounds.right, blk.bounds.right + 32) - maxOf(other.bounds.left, blk.bounds.left - 32) > 12
                    }
                    .minOfOrNull { it.bounds.top - rootScreenY }

                val availableWidthPx = if (rightNeighborLeftPx != null) {
                    (rightNeighborLeftPx - localLeftPx - 6).coerceAtLeast(56)
                } else {
                    (screenW - localLeftPx - 10).coerceAtLeast(90)
                }

                // Prefer fitting inside the original text box width when spacious; allow expanding into free margin if needed
                val preferredFitWidthPx = if (rightNeighborLeftPx != null) {
                    availableWidthPx
                } else {
                    maxOf(blk.bounds.width(), (blk.bounds.width() * 1.18f).roundToInt())
                        .coerceAtMost(availableWidthPx)
                }

                val rawOrigTextPx = if (blk.originalTextSizePx > 4f) {
                    blk.originalTextSizePx
                } else {
                    blk.bounds.height().toFloat() * 0.62f
                }
                val baseFontSp = (rawOrigTextPx / scaledDensity).coerceIn(9.5f, 28f)

                val maxBubbleHeightPx = if (belowNeighborTopPx != null) {
                    (belowNeighborTopPx - localTopPx - 4).coerceAtLeast(blk.bounds.height())
                } else {
                    minOf(
                        screenH - localTopPx - 8,
                        maxOf((blk.bounds.height() * 1.45f).roundToInt(), (rawOrigTextPx * 2.8f).roundToInt())
                    ).coerceAtLeast(blk.bounds.height())
                }

                val allowMultiLine = maxBubbleHeightPx >= (rawOrigTextPx * 1.95f) ||
                    blk.bounds.height() >= (rawOrigTextPx * 1.95f)

                val fittedSp = remember(
                    blk.id,
                    blk.translated,
                    preferredFitWidthPx,
                    availableWidthPx,
                    maxBubbleHeightPx,
                    baseFontSp,
                    allowMultiLine,
                ) {
                    val minSp = 8.0f
                    fun fitsAt(candidateSp: Float, boxW: Int): Boolean {
                        val hPadPx = with(density) { (if (candidateSp < 11f) 3.5.dp else 6.dp).roundToPx() }
                        val vPadPx = with(density) { (if (candidateSp < 11f) 1.5.dp else 2.5.dp).roundToPx() }
                        val innerW = (boxW - hPadPx * 2).coerceAtLeast(24)
                        val innerH = (maxBubbleHeightPx - vPadPx * 2).coerceAtLeast(16)
                        val lineStepPx = (candidateSp * scaledDensity * 1.16f).coerceAtLeast(12f)
                        val candidateMaxLines = if (allowMultiLine) {
                            (innerH / lineStepPx).toInt().coerceIn(2, 36)
                        } else {
                            1
                        }
                        val measured = textMeasurer.measure(
                            text = blk.translated,
                            style = TextStyle(
                                fontSize = candidateSp.sp,
                                lineHeight = (candidateSp * 1.16f).sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            maxLines = candidateMaxLines,
                            overflow = TextOverflow.Clip,
                            constraints = Constraints(maxWidth = innerW, maxHeight = innerH),
                        )
                        return !measured.hasVisualOverflow &&
                            !measured.didOverflowHeight &&
                            !measured.didOverflowWidth &&
                            measured.size.height <= innerH
                    }

                    // 1. Keep exact original font size if it fits comfortably inside preferred width
                    if (fitsAt(baseFontSp, preferredFitWidthPx)) {
                        baseFontSp
                    } else if (preferredFitWidthPx < availableWidthPx && fitsAt(baseFontSp, availableWidthPx)) {
                        // 2. Keep original font size by borrowing free horizontal margin when no right neighbor exists
                        baseFontSp
                    } else {
                        // 3. Smooth binary search down to minSp so full text fits without squeezing or truncation
                        var lo = minSp
                        var hi = baseFontSp
                        repeat(7) {
                            val mid = (lo + hi) * 0.5f
                            if (fitsAt(mid, availableWidthPx)) {
                                lo = mid
                            } else {
                                hi = mid
                            }
                        }
                        lo
                    }
                }

                val padHDp = if (fittedSp < 11f) 3.5.dp else 6.dp
                val padVDp = if (fittedSp < 11f) 1.5.dp else 2.5.dp
                // Shift the bubble up-left by its own padding so translated glyphs start exactly where the
                // original glyphs start, instead of being indented and vertically centered away from them.
                val padHPx = with(density) { padHDp.roundToPx() }
                val padVPx = with(density) { padVDp.roundToPx() }
                val bubbleLeftPx = (localLeftPx - padHPx).coerceAtLeast(0)
                val bubbleTopPx = (localTopPx - padVPx).coerceAtLeast(0)
                val extraLeftPx = localLeftPx - bubbleLeftPx
                val extraTopPx = localTopPx - bubbleTopPx
                val minWidthDp = with(density) {
                    (blk.bounds.width().coerceAtMost(availableWidthPx) + extraLeftPx).toDp().coerceAtLeast(32.dp)
                }
                val maxWidthDp = with(density) { (availableWidthPx + extraLeftPx).toDp().coerceAtLeast(minWidthDp) }
                val maxHeightDp = with(density) { (maxBubbleHeightPx + extraTopPx).toDp().coerceAtLeast(20.dp) }
                val minHeightDp = with(density) {
                    (blk.bounds.height() + extraTopPx).toDp().coerceIn(20.dp, 420.dp).coerceAtMost(maxHeightDp)
                }
                // Multi-line paragraphs: pin translation to the first original line (top), not the box center
                val isParagraphBlock = blk.bounds.height() >= rawOrigTextPx * 1.9f
                val finalMaxLines = if (allowMultiLine) {
                    val vPadPx = with(density) { padVDp.roundToPx() }
                    val innerH = (maxBubbleHeightPx - vPadPx * 2).coerceAtLeast(16)
                    val lineStepPx = (fittedSp * scaledDensity * 1.16f).coerceAtLeast(12f)
                    (innerH / lineStepPx).toInt().coerceIn(2, 36)
                } else {
                    1
                }

                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = Color(0xFF0B1220),
                    border = BorderStroke(
                        width = 0.8.dp,
                        color = ext.accentCyan.copy(alpha = if (peekOriginal) 0.05f else 0.55f)
                    ),
                    shadowElevation = if (peekOriginal) 0.dp else 3.dp,
                    modifier = Modifier
                        .offset { IntOffset(bubbleLeftPx, bubbleTopPx) }
                        .widthIn(min = minWidthDp, max = maxWidthDp)
                        .heightIn(min = minHeightDp, max = maxHeightDp)
                        .graphicsLayer { alpha = bubbleAlpha }
                        .clickable { onSelectBlock(blk) }
                ) {
                    Box(
                        contentAlignment = if (isParagraphBlock) Alignment.TopStart else Alignment.CenterStart,
                        modifier = Modifier.padding(horizontal = padHDp, vertical = padVDp)
                    ) {
                        Text(
                            text = blk.translated,
                            color = Color(0xFFF1F5F9),
                            fontSize = fittedSp.sp,
                            lineHeight = (fittedSp * 1.16f).sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = finalMaxLines,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // 2. Selected Block Detail Popup (Original vs Translated + Copy)
            if (selectedBlock != null) {
                HudGlassCard(
                    cornerRadius = 14.dp,
                    highlighted = true,
                    elevated = true,
                    alphaOverride = 0.98f,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 36.dp)
                        .fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "段落对照详情",
                                style = MaterialTheme.typography.labelMedium,
                                color = ext.accentCyan,
                                fontWeight = FontWeight.Bold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "复制译文",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ext.accentCyan,
                                    modifier = Modifier.clickable {
                                        copyToClipboard(ctx, selectedBlock.translated)
                                        onSelectBlock(null)
                                    }
                                )
                                Text(
                                    text = "关闭",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.clickable { onSelectBlock(null) }
                                )
                            }
                        }
                        Text(
                            text = selectedBlock.original,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = selectedBlock.translated,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // 3. Floating Control Pill Bar: auto-placed at top or bottom (whichever hides fewer translated
            //    bubbles, e.g. avoids covering the app's toolbar title), and vertically draggable.
            val viewH = if (rootHeightPx > 0) rootHeightPx else screenH
            val pillTopMarginPx = with(density) { 38.dp.roundToPx() }
            val pillBottomMarginPx = with(density) { 28.dp.roundToPx() }
            val pillHeightPx = with(density) { 48.dp.roundToPx() }
            val pillAtBottom = remember(result, rootScreenY, viewH) {
                fun overlapArea(bandTop: Int, bandBottom: Int): Long = displayBlocks.sumOf { b ->
                    val t = b.bounds.top - rootScreenY
                    val bt = b.bounds.bottom - rootScreenY
                    val h = (minOf(bt, bandBottom) - maxOf(t, bandTop)).coerceAtLeast(0)
                    h.toLong() * b.bounds.width().toLong()
                }
                val topCost = overlapArea(pillTopMarginPx, pillTopMarginPx + pillHeightPx)
                val bottomCost = overlapArea(viewH - pillBottomMarginPx - pillHeightPx, viewH - pillBottomMarginPx)
                bottomCost < topCost
            }
            var pillDragY by remember(result) { mutableFloatStateOf(0f) }
            val pillMinDrag = if (pillAtBottom) {
                -(viewH - pillBottomMarginPx - pillHeightPx).toFloat()
            } else {
                -pillTopMarginPx.toFloat()
            }
            val pillMaxDrag = if (pillAtBottom) {
                pillBottomMarginPx.toFloat()
            } else {
                (viewH - pillTopMarginPx - pillHeightPx).toFloat()
            }
            HudGlassCard(
                cornerRadius = 22.dp,
                highlighted = true,
                elevated = true,
                alphaOverride = 0.96f,
                modifier = Modifier
                    .align(if (pillAtBottom) Alignment.BottomCenter else Alignment.TopCenter)
                    .padding(
                        top = if (pillAtBottom) 0.dp else 38.dp,
                        bottom = if (pillAtBottom) 28.dp else 0.dp,
                        start = 10.dp,
                        end = 10.dp,
                    )
                    .offset { IntOffset(0, pillDragY.roundToInt()) }
                    .pointerInput(pillAtBottom, viewH) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            pillDragY = (pillDragY + dragAmount.y)
                                .coerceIn(pillMinDrag, pillMaxDrag.coerceAtLeast(pillMinDrag))
                        }
                    }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    // Hold to Peek Original Screen
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (peekOriginal) ext.accentCyan else ext.recessedSurface)
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onPress = {
                                        onPeekChange(true)
                                        tryAwaitRelease()
                                        onPeekChange(false)
                                    }
                                )
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = null,
                            tint = if (peekOriginal) MaterialTheme.colorScheme.onPrimary else ext.accentCyan,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "按住看原文",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (peekOriginal) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Switch to HUD Panel list comparison
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(ext.recessedSurface)
                            .clickable { onSwitchToPanel() }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "面板对照",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    // Recapture
                    IconButton(
                        onClick = { onRecapture(false) },
                        modifier = Modifier.size(26.dp)
                    ) {
                        if (capturing) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = ext.accentCyan,
                                modifier = Modifier.size(14.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "重新捕获",
                                tint = ext.accentCyan,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    // Force OCR Recapture
                    IconButton(
                        onClick = { onRecapture(true) },
                        modifier = Modifier.size(26.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = "强制截屏OCR",
                            tint = ext.accentViolet,
                            modifier = Modifier.size(15.dp)
                        )
                    }

                    // Exit In-Place Overlay
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(26.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭贴字",
                            tint = ext.danger,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
    }

    private fun copyToClipboard(context: Context, text: String) {
        if (text.isBlank()) return
        context.getSystemService<ClipboardManager>()
            ?.setPrimaryClip(ClipData.newPlainText("QuickTranslate", text))
        Toast.makeText(context, "已复制译文", Toast.LENGTH_SHORT).show()
    }

    private fun readClipboardText(context: Context): String {
        val cm = context.getSystemService<ClipboardManager>() ?: return ""
        val clip = cm.primaryClip ?: return ""
        if (clip.itemCount <= 0) return ""
        return clip.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
    }

    private fun computePanelWidthPx(ctx: Context): Int {
        val dm = ctx.resources.displayMetrics
        val widthDp = dm.widthPixels / dm.density
        val maxDp = when {
            TvCompat.isTelevision(ctx) || widthDp >= 840f -> 480f
            widthDp >= 600f -> 430f
            else -> 372f
        }
        return (dm.widthPixels * 0.92f).roundToInt()
            .coerceAtMost((maxDp * dm.density).roundToInt())
    }

    private fun computeDefaultPanelPosition(ctx: Context, panelWidthPx: Int): Pair<Int, Int> {
        val dm = ctx.resources.displayMetrics
        val x = ((dm.widthPixels - panelWidthPx) / 2).coerceAtLeast(0)
        val y = (54 * dm.density).roundToInt()
        return x to y
    }

    private fun registerBackCallback(root: OverlayRootFrame) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            root.post {
                runCatching {
                    val dispatcher = root.findOnBackInvokedDispatcher() ?: return@runCatching
                    val cb = OnBackInvokedCallback { handleOverlayBack() }
                    dispatcher.registerOnBackInvokedCallback(
                        OnBackInvokedDispatcher.PRIORITY_OVERLAY,
                        cb
                    )
                    backCallback = cb
                }
            }
        }
    }

    private fun unregisterBackCallback(root: OverlayRootFrame?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && root != null) {
            val cb = backCallback as? OnBackInvokedCallback
            if (cb != null) {
                runCatching { root.findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(cb) }
            }
        }
        backCallback = null
    }

    private class OverlayRootFrame(
        context: Context,
        private val onBackPressed: () -> Boolean,
        private val onOutsideTouch: () -> Unit,
    ) : FrameLayout(context) {

        init {
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            isFocusable = false
            isFocusableInTouchMode = false
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                onOutsideTouch()
                return false
            }
            return super.dispatchTouchEvent(ev)
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (TvCompat.isDpadNavigationEvent(event)) {
                TvCompat.dpadSessionActive = true
            }
            if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                    onBackPressed()
                }
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }

    private class OverlayLifecycleOwner :
        LifecycleOwner,
        SavedStateRegistryOwner,
        ViewModelStoreOwner {

        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateController = SavedStateRegistryController.create(this)
        override val viewModelStore: ViewModelStore = ViewModelStore()

        override val lifecycle: Lifecycle get() = lifecycleRegistry
        override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

        fun attachAndCreate() {
            savedStateController.performAttach()
            savedStateController.performRestore(null)
            lifecycleRegistry.currentState = Lifecycle.State.CREATED
        }

        fun resume() {
            lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        }

        fun destroy() {
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
            viewModelStore.clear()
        }
    }
}
