package com.quicktranslate.app.capture

import android.content.Context
import com.quicktranslate.app.data.AppStore
import com.quicktranslate.app.model.CaptureMode
import com.quicktranslate.app.model.CapturedTextBlock
import com.quicktranslate.app.model.PageCaptureTranslationResult
import com.quicktranslate.app.overlay.TranslateOverlayHost
import com.quicktranslate.app.service.TranslateAccessibilityService
import com.quicktranslate.app.translate.TranslationRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Orchestrates Dual-Mode Screen Capture:
 * 1. Temporarily hides our own Floating HUD / Screen Bubbles so we never translate our own overlay!
 * 2. Runs Accessibility Node Extraction and/or Android 11+ Silent Screenshot OCR according to CaptureMode.
 * 3. Translates all captured blocks in batch and returns exact per-block screen coordinates.
 */
object ScreenCaptureCoordinator {

    suspend fun captureAndTranslateCurrentScreen(
        context: Context,
        overrideMode: CaptureMode? = null,
    ): Result<PageCaptureTranslationResult> = withContext(Dispatchers.Default) {
        runCatching {
            val a11y = TranslateAccessibilityService.instance
                ?: throw IOException("请先开启「极速译无障碍服务」后再捕获屏幕内容")

            val store = AppStore.get(context)
            val mode = overrideMode ?: store.captureMode

            val wasOverlayVisible = TranslateOverlayHost.isShowing
            if (wasOverlayVisible) {
                TranslateOverlayHost.setTemporarilyHiddenForCapture(true)
                // Wait ~110ms for WindowManager compositor to flush the frame without our floating window
                delay(115L)
            }

            val blocks: List<CapturedTextBlock>
            val usedOcr: Boolean
            val sourcePkg: String

            try {
                when (mode) {
                    CaptureMode.NODE_ONLY -> {
                        val nodeRes = AccessibilityNodeExtractor.extractFromService(a11y)
                        blocks = nodeRes.blocks
                        usedOcr = false
                        sourcePkg = nodeRes.sourcePackage
                    }

                    CaptureMode.OCR_ONLY -> {
                        blocks = OcrExtractor.captureAndRecognize(a11y, store.sourceLang)
                        usedOcr = true
                        sourcePkg = ""
                    }

                    CaptureMode.AUTO_DUAL -> {
                        val nodeRes = AccessibilityNodeExtractor.extractFromService(a11y)
                        val totalChars = nodeRes.blocks.sumOf { it.text.length }
                        if (nodeRes.blocks.size >= 2 || totalChars >= 12) {
                            blocks = nodeRes.blocks
                            usedOcr = false
                            sourcePkg = nodeRes.sourcePackage
                        } else {
                            // Game / Image / Manga / Custom Canvas with no Accessibility nodes -> auto Silent OCR!
                            blocks = OcrExtractor.captureAndRecognize(a11y, store.sourceLang)
                            usedOcr = true
                            sourcePkg = nodeRes.sourcePackage
                        }
                    }
                }
            } finally {
                if (wasOverlayVisible) {
                    TranslateOverlayHost.setTemporarilyHiddenForCapture(false)
                }
            }

            if (blocks.isEmpty()) {
                throw IOException(
                    if (mode == CaptureMode.NODE_ONLY) {
                        "当前页面未暴露无障碍文字节点，建议点「截屏 OCR」识别图片/自绘界面"
                    } else {
                        "未在当前屏幕识别到可翻译文字"
                    }
                )
            }

            TranslationRepository.translateCapturedBlocks(
                context = context,
                blocks = blocks,
                usedOcr = usedOcr,
                sourcePackage = sourcePkg,
            ).getOrThrow()
        }
    }
}
