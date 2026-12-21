package com.quicktranslate.app.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.view.Display
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.quicktranslate.app.model.CapturedTextBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Silent Android 11+ (API 30+) Accessibility Screenshot + Bundled On-Device Multi-Script OCR.
 * Requires zero MediaProjection dialog and works completely offline without Google Play Services.
 */
object OcrExtractor {

    private val screenshotExecutor by lazy { Executors.newSingleThreadExecutor() }

    private val chineseLatinRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    private val japaneseRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    private val latinRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun captureAndRecognize(
        service: AccessibilityService,
        sourceLang: String,
    ): List<CapturedTextBlock> = withContext(Dispatchers.Default) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            throw IOException("静默无障碍截屏 OCR 需要 Android 11 (API 30) 及以上系统")
        }

        val bitmap = withTimeoutOrNull(4500L) {
            takeAccessibilityScreenshot(service)
        } ?: throw IOException("截屏超时，当前页面可能开启了防截屏保护 (FLAG_SECURE)")

        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val primaryRecognizer = when {
                sourceLang.equals("ja", ignoreCase = true) -> japaneseRecognizer
                sourceLang.equals("en", ignoreCase = true) ||
                    sourceLang.equals("fr", ignoreCase = true) ||
                    sourceLang.equals("de", ignoreCase = true) ||
                    sourceLang.equals("es", ignoreCase = true) -> latinRecognizer
                else -> chineseLatinRecognizer
            }

            var visionText = primaryRecognizer.process(image).awaitTask()
            val statusBarSkipPx = computeStatusBarSkipPx(service, bitmap.height)
            var blocks = parseVisionTextToBlocks(visionText, bitmap.width, bitmap.height, statusBarSkipPx)

            // If auto-detect yielded nothing with Chinese+Latin, try Japanese recognizer before giving up
            if (blocks.isEmpty() && sourceLang.equals("auto", ignoreCase = true)) {
                visionText = japaneseRecognizer.process(image).awaitTask()
                blocks = parseVisionTextToBlocks(visionText, bitmap.width, bitmap.height, statusBarSkipPx)
            }
            blocks
        } finally {
            runCatching { bitmap.recycle() }
        }
    }

    private suspend fun takeAccessibilityScreenshot(service: AccessibilityService): Bitmap =
        suspendCancellableCoroutine { cont ->
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                cont.resumeWithException(IOException("Requires Android 11+"))
                return@suspendCancellableCoroutine
            }
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                screenshotExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        val hwBuffer = screenshot.hardwareBuffer
                        try {
                            val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                            val softwareCopy = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                            hwBitmap?.recycle()
                            if (softwareCopy != null) {
                                if (cont.isActive) cont.resume(softwareCopy)
                            } else {
                                if (cont.isActive) {
                                    cont.resumeWithException(IOException("无法解析屏幕图像缓冲区"))
                                }
                            }
                        } catch (t: Throwable) {
                            if (cont.isActive) cont.resumeWithException(t)
                        } finally {
                            runCatching { hwBuffer.close() }
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        if (!cont.isActive) return
                        val reason = when (errorCode) {
                            AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW ->
                                "当前应用窗口开启了隐私防截屏保护 (FLAG_SECURE)"
                            AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT ->
                                "截屏过于频繁，请稍候 1 秒再试"
                            else -> "无障碍截屏失败 (错误码 $errorCode)"
                        }
                        cont.resumeWithException(IOException(reason))
                    }
                }
            )
        }

    private fun computeStatusBarSkipPx(service: AccessibilityService, imgHeight: Int): Int {
        val resId = service.resources.getIdentifier("status_bar_height", "dimen", "android")
        val sysBarPx = if (resId > 0) service.resources.getDimensionPixelSize(resId) else 0
        val minRatioPx = (imgHeight * 0.048f).toInt()
        return maxOf(sysBarPx + 14, minRatioPx)
    }

    private data class RawOcrSegment(
        val text: String,
        val bounds: Rect,
        val avgLineHeightPx: Int,
    )

    private fun parseVisionTextToBlocks(
        visionText: Text,
        imgWidth: Int,
        imgHeight: Int,
        statusBarSkipPx: Int,
    ): List<CapturedTextBlock> {
        val rawSegments = ArrayList<RawOcrSegment>()

        for (block in visionText.textBlocks) {
            val lines = block.lines
            if (lines.isEmpty()) continue

            // Group contiguous lines in a paragraph together, but split if there is a big vertical UI gap
            var curText = StringBuilder()
            var curRect: Rect? = null
            var prevBottom = -1
            var avgLineH = 24

            for (line in lines) {
                val box = line.boundingBox ?: continue
                if (box.bottom <= statusBarSkipPx) continue
                val lineTxt = line.text.trim()
                if (lineTxt.isEmpty()) continue

                val h = box.height().coerceAtLeast(12)
                if (curRect == null) {
                    curText.append(lineTxt)
                    curRect = Rect(box)
                    prevBottom = box.bottom
                    avgLineH = h
                } else {
                    val vGap = box.top - prevBottom
                    if (vGap > (avgLineH * 1.65f)) {
                        flushSegment(curText.toString(), curRect, avgLineH, rawSegments)
                        curText = StringBuilder(lineTxt)
                        curRect = Rect(box)
                        avgLineH = h
                    } else {
                        val joinWithSpace = curText.lastOrNull()?.let { it.code < 128 } == true &&
                            lineTxt.firstOrNull()?.let { it.code < 128 } == true
                        if (joinWithSpace) curText.append(' ')
                        curText.append(lineTxt)
                        curRect.union(box)
                        avgLineH = (avgLineH + h) / 2
                    }
                    prevBottom = box.bottom
                }
            }
            if (curRect != null && curText.isNotEmpty()) {
                flushSegment(curText.toString(), curRect, avgLineH, rawSegments)
            }
        }

        val sorted = rawSegments
            .sortedWith(compareBy<RawOcrSegment> { it.bounds.top / 32 }.thenBy { it.bounds.left })
            .take(120)

        return sorted.mapIndexed { idx, seg ->
            CapturedTextBlock(
                id = idx,
                text = seg.text,
                bounds = seg.bounds,
                fromOcr = true,
                originalTextSizePx = seg.avgLineHeightPx * 0.78f,
            )
        }
    }

    private fun flushSegment(
        text: String,
        rect: Rect,
        avgLineH: Int,
        out: MutableList<RawOcrSegment>,
    ) {
        val cleaned = text.replace(Regex("\\s+"), " ").trim()
        if (AccessibilityNodeExtractor.isMeaningfulTranslatableText(cleaned) &&
            rect.width() >= 14 && rect.height() >= 12
        ) {
            out.add(RawOcrSegment(cleaned, Rect(rect), avgLineH))
        }
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { res ->
            if (cont.isActive) cont.resume(res)
        }
        addOnFailureListener { err ->
            if (cont.isActive) cont.resumeWithException(err)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }
}
