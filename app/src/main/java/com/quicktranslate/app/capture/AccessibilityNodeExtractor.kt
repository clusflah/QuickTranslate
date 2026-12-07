package com.quicktranslate.app.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.quicktranslate.app.model.CapturedTextBlock
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Ultra-fast (~10ms) Accessibility Node Tree text extractor.
 * Extracts visible foreground app text blocks + exact screen bounding boxes without taking screenshots.
 */
object AccessibilityNodeExtractor {

    private val IGNORED_PACKAGES = setOf(
        "com.android.systemui",
        "com.google.android.inputmethod.latin",
        "com.sohu.inputmethod.sogou",
        "com.baidu.input",
        "com.tencent.wetype",
        "org.fcitx.fcitx5.android",
    )

    data class NodeExtractionOutput(
        val blocks: List<CapturedTextBlock>,
        val sourcePackage: String,
    )

    private data class RawNodeCapture(
        val text: String,
        val bounds: Rect,
        val textSizePx: Float,
    )

    fun extractFromService(service: AccessibilityService): NodeExtractionOutput {
        val dm = service.resources.displayMetrics
        val screenRect = Rect(0, 0, dm.widthPixels, dm.heightPixels)
        val selfPkg = service.packageName

        val rawItems = ArrayList<RawNodeCapture>()
        var detectedPkg = ""

        val winList = runCatching { service.windows }.getOrNull()
        if (!winList.isNullOrEmpty()) {
            // Inspect active/focused application windows from top to bottom
            val appWindows = winList.filter { w ->
                w.type == AccessibilityWindowInfo.TYPE_APPLICATION ||
                    w.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER.inv() && w.type == AccessibilityWindowInfo.TYPE_APPLICATION
            }
            val candidates = appWindows.ifEmpty {
                winList.filter {
                    it.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                        it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY &&
                        it.type != AccessibilityWindowInfo.TYPE_SYSTEM
                }
            }

            var visitedBudget = 950
            for (win in candidates) {
                val root = win.root ?: continue
                val pkg = root.packageName?.toString().orEmpty()
                if (pkg == selfPkg || pkg in IGNORED_PACKAGES) continue
                if (detectedPkg.isBlank() && pkg.isNotBlank()) {
                    detectedPkg = pkg
                }
                visitedBudget = traverseNode(root, screenRect, rawItems, 0, visitedBudget)
                if (visitedBudget <= 0) break
            }
        }

        // Fallback to rootInActiveWindow if interactive window list returned nothing
        if (rawItems.isEmpty()) {
            val activeRoot = runCatching { service.rootInActiveWindow }.getOrNull()
            if (activeRoot != null) {
                val pkg = activeRoot.packageName?.toString().orEmpty()
                if (pkg != selfPkg && pkg !in IGNORED_PACKAGES) {
                    detectedPkg = pkg
                    traverseNode(activeRoot, screenRect, rawItems, 0, 950)
                }
            }
        }

        val cleaned = deduplicateAndOrder(rawItems, dm.density)
        return NodeExtractionOutput(
            blocks = cleaned,
            sourcePackage = detectedPkg,
        )
    }

    private fun traverseNode(
        node: AccessibilityNodeInfo,
        screenRect: Rect,
        out: MutableList<RawNodeCapture>,
        depth: Int,
        remainingBudget: Int,
    ): Int {
        if (remainingBudget <= 0 || depth > 30) return 0
        var budget = remainingBudget - 1

        if (!node.isVisibleToUser) return budget

        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val intersects = Rect.intersects(bounds, screenRect)
        if (!intersects || bounds.width() < 10 || bounds.height() < 10) {
            return budget
        }

        val clipped = Rect(bounds)
        clipped.intersect(screenRect)

        val directText = node.text?.toString()?.trim().orEmpty()
        val childCount = node.childCount

        if (directText.isNotBlank() && isMeaningfulTranslatableText(directText)) {
            val measuredPx = extractNodeTextSizePx(node, directText, clipped.width(), clipped.height())
            out.add(RawNodeCapture(directText, clipped, measuredPx))
        } else if (childCount == 0) {
            // Leaf icon/image buttons sometimes carry meaningful labels in contentDescription
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            if (desc.length >= 2 && isMeaningfulTranslatableText(desc)) {
                val measuredPx = extractNodeTextSizePx(node, desc, clipped.width(), clipped.height())
                out.add(RawNodeCapture(desc, clipped, measuredPx))
            }
        }

        for (i in 0 until childCount) {
            if (budget <= 0) break
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            budget = traverseNode(child, screenRect, out, depth + 1, budget)
        }
        return budget
    }

    internal fun isMeaningfulTranslatableText(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty() || text.length > 1200) return false
        // Must contain at least one letter or CJK/Kana/Hangul/Cyrillic character (ignore pure numbers, clocks, symbols)
        var hasLetter = false
        for (ch in text) {
            if (Character.isLetter(ch)) {
                hasLetter = true
                break
            }
        }
        if (!hasLetter) return false
        // Ignore single ASCII letter badges like "X", "V", "1"
        if (text.length == 1 && text[0].code < 128) return false
        // Ignore bare URLs
        if (text.startsWith("http://", true) || text.startsWith("https://", true)) {
            if (!text.contains(' ')) return false
        }
        return true
    }

    private fun extractNodeTextSizePx(
        node: AccessibilityNodeInfo,
        text: String,
        boxWidthPx: Int,
        boxHeightPx: Int,
    ): Float {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val exact = runCatching {
                node.extraRenderingInfo?.textSizeInPx ?: -1f
            }.getOrDefault(-1f)
            if (exact > 6f && exact < 300f) {
                return exact
            }
        }
        return estimateTextSizePx(text, boxWidthPx, boxHeightPx)
    }

    /**
     * Estimates the original single-line text font size in px when AccessibilityNodeInfo.extraRenderingInfo
     * is unavailable (Android < 11 or custom-drawn views).
     */
    internal fun estimateTextSizePx(
        text: String,
        boxWidthPx: Int,
        boxHeightPx: Int,
    ): Float {
        if (boxHeightPx <= 0 || boxWidthPx <= 0) return 0f
        val explicitLines = text.count { it == '\n' } + 1
        // Approximate visual width in "em" units (CJK ~1.0em, ASCII/Latin ~0.55em)
        var emUnits = 0f
        for (ch in text) {
            if (ch == '\n') continue
            emUnits += if (ch.code > 127) 1.0f else 0.56f
        }
        val safeEm = emUnits.coerceAtLeast(1f)
        // Solve approximate lines when wrapped inside (boxWidthPx, boxHeightPx):
        // area ≈ (safeEm * fontSize) * (1.35 * fontSize) -> fontSize ≈ sqrt(W * H / (1.35 * safeEm))
        val areaEstimate = sqrt((boxWidthPx.toFloat() * boxHeightPx.toFloat()) / (1.38f * safeEm))
        val singleLineCap = (boxHeightPx.toFloat() / explicitLines.toFloat()) * 0.64f
        val estimatedLines = if (singleLineCap > 0f) {
            ceil((safeEm * singleLineCap) / boxWidthPx.toFloat()).toInt().coerceAtLeast(explicitLines)
        } else explicitLines

        return if (estimatedLines <= 1) {
            singleLineCap.coerceIn(16f, 160f)
        } else {
            minOf(singleLineCap, areaEstimate * 0.92f).coerceIn(16f, 160f)
        }
    }

    private fun deduplicateAndOrder(
        raw: List<RawNodeCapture>,
        density: Float,
    ): List<CapturedTextBlock> {
        if (raw.isEmpty()) return emptyList()

        // Sort top-to-bottom (row quantized by ~18dp), then left-to-right
        val rowBandPx = (18f * density.coerceAtLeast(1f)).toInt().coerceAtLeast(16)
        val sorted = raw.sortedWith(
            compareBy<RawNodeCapture> { it.bounds.top / rowBandPx }
                .thenBy { it.bounds.left }
                .thenByDescending { it.text.length }
        )

        val accepted = ArrayList<RawNodeCapture>()
        for (item in sorted) {
            val normalized = item.text.replace(Regex("\\s+"), " ").trim()
            val rect = item.bounds
            val duplicate = accepted.any { existing ->
                val existingTxt = existing.text
                val existingRect = existing.bounds
                val sameText = existingTxt.equals(normalized, ignoreCase = true)
                val overlapVert = kotlin.math.abs(existingRect.centerY() - rect.centerY()) < rowBandPx * 2
                val spatiallyInside = existingRect.contains(rect) || rect.contains(existingRect)
                (sameText && (overlapVert || spatiallyInside)) ||
                    (spatiallyInside && existingTxt.contains(normalized) && existingTxt.length <= normalized.length + 6)
            }
            if (!duplicate) {
                accepted.add(RawNodeCapture(normalized, rect, item.textSizePx))
            }
            if (accepted.size >= 42) break
        }

        return accepted.mapIndexed { index, item ->
            CapturedTextBlock(
                id = index,
                text = item.text,
                bounds = item.bounds,
                fromOcr = false,
                originalTextSizePx = item.textSizePx,
            )
        }
    }
}
