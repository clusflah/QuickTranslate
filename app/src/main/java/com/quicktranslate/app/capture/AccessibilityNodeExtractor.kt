package com.quicktranslate.app.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.quicktranslate.app.model.CapturedTextBlock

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

    fun extractFromService(service: AccessibilityService): NodeExtractionOutput {
        val dm = service.resources.displayMetrics
        val screenRect = Rect(0, 0, dm.widthPixels, dm.heightPixels)
        val selfPkg = service.packageName

        val rawItems = ArrayList<Pair<String, Rect>>()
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
        out: MutableList<Pair<String, Rect>>,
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
            out.add(directText to clipped)
        } else if (childCount == 0) {
            // Leaf icon/image buttons sometimes carry meaningful labels in contentDescription
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            if (desc.length >= 2 && isMeaningfulTranslatableText(desc)) {
                out.add(desc to clipped)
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

    private fun deduplicateAndOrder(
        raw: List<Pair<String, Rect>>,
        density: Float,
    ): List<CapturedTextBlock> {
        if (raw.isEmpty()) return emptyList()

        // Sort top-to-bottom (row quantized by ~18dp), then left-to-right
        val rowBandPx = (18f * density.coerceAtLeast(1f)).toInt().coerceAtLeast(16)
        val sorted = raw.sortedWith(
            compareBy<Pair<String, Rect>> { it.second.top / rowBandPx }
                .thenBy { it.second.left }
                .thenByDescending { it.first.length }
        )

        val accepted = ArrayList<Pair<String, Rect>>()
        for ((txt, rect) in sorted) {
            val normalized = txt.replace(Regex("\\s+"), " ").trim()
            val duplicate = accepted.any { (existingTxt, existingRect) ->
                val sameText = existingTxt.equals(normalized, ignoreCase = true)
                val overlapVert = kotlin.math.abs(existingRect.centerY() - rect.centerY()) < rowBandPx * 2
                val spatiallyInside = existingRect.contains(rect) || rect.contains(existingRect)
                (sameText && (overlapVert || spatiallyInside)) ||
                    (spatiallyInside && existingTxt.contains(normalized) && existingTxt.length <= normalized.length + 6)
            }
            if (!duplicate) {
                accepted.add(normalized to rect)
            }
            if (accepted.size >= 42) break
        }

        return accepted.mapIndexed { index, (txt, rect) ->
            CapturedTextBlock(
                id = index,
                text = txt,
                bounds = rect,
                fromOcr = false,
            )
        }
    }
}
