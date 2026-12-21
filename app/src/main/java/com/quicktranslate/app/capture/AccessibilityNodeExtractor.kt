package com.quicktranslate.app.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.quicktranslate.app.model.CapturedTextBlock
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Ultra-fast (~10ms) Accessibility Node Tree text extractor.
 * Extracts visible foreground app text blocks + exact screen bounding boxes without taking screenshots.
 */
object AccessibilityNodeExtractor {

    private const val MAX_TRAVERSE_DEPTH = 64
    private const val MAX_VISITED_NODES = 4000
    private const val MAX_CAPTURED_BLOCKS = 120
    private const val MAX_TEXT_LENGTH = 3000

    private val STANDALONE_BULLET_REGEX = Regex("^[•·◦▪▫‣\\-*]+$")
    private val NO_SPACE_BEFORE_CHARS = setOf(
        '.', ',', ';', ':', '!', '?', ')', ']', '}', '%',
        '。', '，', '；', '：', '！', '？', '）', '】', '、',
    )
    private val NO_SPACE_AFTER_CHARS = setOf('(', '[', '{', '（', '【', '“', '‘', '/')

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

    internal data class BoxRect(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    ) {
        val width: Int get() = (right - left).coerceAtLeast(0)
        val height: Int get() = (bottom - top).coerceAtLeast(0)
        val centerY: Int get() = (top + bottom) / 2

        fun contains(other: BoxRect): Boolean =
            left <= other.left && top <= other.top && right >= other.right && bottom >= other.bottom

        fun union(other: BoxRect): BoxRect = BoxRect(
            left = minOf(left, other.left),
            top = minOf(top, other.top),
            right = maxOf(right, other.right),
            bottom = maxOf(bottom, other.bottom),
        )
    }

    internal data class RawNodeCapture(
        val text: String,
        val bounds: BoxRect,
        val textSizePx: Float,
        val hasExactTextSize: Boolean = false,
        val isClickable: Boolean = false,
        val isBlock: Boolean = false,
    )

    fun extractFromService(service: AccessibilityService): NodeExtractionOutput {
        val dm = service.resources.displayMetrics
        val screenRect = resolveScreenRect(service)
        val selfPkg = service.packageName

        val rawItems = ArrayList<RawNodeCapture>()
        var detectedPkg = ""

        val winList = runCatching { service.windows }.getOrNull()
        if (!winList.isNullOrEmpty()) {
            // Inspect active/focused application windows from top to bottom
            val appWindows = winList.filter { w ->
                w.type == AccessibilityWindowInfo.TYPE_APPLICATION
            }
            val candidates = appWindows.ifEmpty {
                winList.filter {
                    it.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                        it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY &&
                        it.type != AccessibilityWindowInfo.TYPE_SYSTEM
                }
            }

            var visitedBudget = MAX_VISITED_NODES
            for (win in candidates) {
                val root = win.root ?: continue
                val pkg = root.packageName?.toString().orEmpty()
                if (pkg == selfPkg || pkg in IGNORED_PACKAGES) continue
                if (detectedPkg.isBlank() && pkg.isNotBlank()) {
                    detectedPkg = pkg
                }
                visitedBudget = traverseNode(
                    node = root,
                    screenRect = screenRect,
                    out = rawItems,
                    depth = 0,
                    remainingBudget = visitedBudget,
                    inWebView = false,
                    density = dm.density,
                )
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
                    traverseNode(
                        node = activeRoot,
                        screenRect = screenRect,
                        out = rawItems,
                        depth = 0,
                        remainingBudget = MAX_VISITED_NODES,
                        inWebView = false,
                        density = dm.density,
                    )
                }
            }
        }

        val cleaned = deduplicateAndOrderRaw(rawItems, dm.density).mapIndexed { index, item ->
            CapturedTextBlock(
                id = index,
                text = item.text,
                bounds = Rect(item.bounds.left, item.bounds.top, item.bounds.right, item.bounds.bottom),
                fromOcr = false,
                originalTextSizePx = item.textSizePx,
            )
        }
        return NodeExtractionOutput(
            blocks = cleaned,
            sourcePackage = detectedPkg,
        )
    }

    private fun resolveScreenRect(service: AccessibilityService): Rect {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = runCatching {
                service.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
            }.getOrNull()
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                return Rect(0, 0, bounds.width(), bounds.height())
            }
        }
        val dm = service.resources.displayMetrics
        return Rect(0, 0, dm.widthPixels, dm.heightPixels)
    }

    private fun traverseNode(
        node: AccessibilityNodeInfo,
        screenRect: Rect,
        out: MutableList<RawNodeCapture>,
        depth: Int,
        remainingBudget: Int,
        inWebView: Boolean,
        density: Float,
    ): Int {
        if (remainingBudget <= 0) return 0
        // Only prune this deep branch — NEVER zero out remainingBudget for sibling subtrees!
        if (depth > MAX_TRAVERSE_DEPTH) return remainingBudget
        var budget = remainingBudget - 1

        if (!node.isVisibleToUser) return budget

        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val hasValidBounds = bounds.width() >= 10 && bounds.height() >= 10
        val intersects = Rect.intersects(bounds, screenRect)
        // Prune clearly offscreen subtrees, but still traverse 0-size CSS/layout wrappers that may hold visible children
        if (!bounds.isEmpty && !intersects) {
            return budget
        }

        val childCount = node.childCount
        if (!hasValidBounds && childCount == 0) {
            return budget
        }

        val cls = node.className?.toString().orEmpty()
        val nowInWebView = inWebView || cls.contains("WebView", ignoreCase = true)
        val clipped = if (hasValidBounds && intersects) {
            Rect(bounds).apply { intersect(screenRect) }
        } else {
            null
        }

        val directText = node.text?.toString()?.trim().orEmpty()
        val clickable = node.isClickable
        val startIdx = out.size
        var addedDirect = false

        if (clipped != null && directText.isNotBlank() && isExtractableNodeText(directText, nowInWebView)) {
            val (measuredPx, exact) = extractNodeTextSizePx(node, directText, clipped.width(), clipped.height())
            out.add(
                RawNodeCapture(
                    text = directText,
                    bounds = BoxRect(clipped.left, clipped.top, clipped.right, clipped.bottom),
                    textSizePx = measuredPx,
                    hasExactTextSize = exact,
                    isClickable = clickable,
                    isBlock = false,
                )
            )
            addedDirect = true
        }

        var childStartIdx = out.size
        for (i in 0 until childCount) {
            if (budget <= 0) break
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            budget = traverseNode(child, screenRect, out, depth + 1, budget, nowInWebView, density)
        }

        // Remove duplicate child text when parent already emitted the exact same text (common on <a> / buttons)
        if (addedDirect && out.size > childStartIdx) {
            val normDirect = normalizeWhitespace(directText)
            var idx = out.size - 1
            while (idx >= childStartIdx) {
                if (normalizeWhitespace(out[idx].text).equals(normDirect, ignoreCase = true)) {
                    out.removeAt(idx)
                }
                idx--
            }
            // Container nodes (editable WebView mail bodies, Compose/RN text containers) often expose the
            // concatenated text of ALL descendants with a huge bounding box. Translating it renders one giant
            // squeezed bubble far from the real text, so prefer the finely positioned descendant runs instead.
            if (out.size > childStartIdx && isContainerOfRuns(directText, out.subList(childStartIdx, out.size))) {
                out.removeAt(startIdx)
                addedDirect = false
                childStartIdx = startIdx
            }
        }

        // Propagate clickability from inline link wrappers (e.g. <a><span>examples</span></a>) to their sole text run
        if (!addedDirect && clickable && out.size - childStartIdx == 1) {
            val only = out[childStartIdx]
            if (!only.isClickable) {
                out[childStartIdx] = only.copy(isClickable = true)
            }
        }

        // Fallback to contentDescription if neither this node nor any descendant emitted text
        if (out.size == startIdx && clipped != null) {
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            if (desc.length >= 2 && isMeaningfulTranslatableText(desc)) {
                val (measuredPx, exact) = extractNodeTextSizePx(node, desc, clipped.width(), clipped.height())
                out.add(
                    RawNodeCapture(
                        text = desc,
                        bounds = BoxRect(clipped.left, clipped.top, clipped.right, clipped.bottom),
                        textSizePx = measuredPx,
                        hasExactTextSize = exact,
                        isClickable = clickable,
                        isBlock = false,
                    )
                )
            }
        }

        // Inside WebViews, merge fragmented inline runs (e.g. text + <a>link</a> + text inside <p>/<li>)
        // into one coherent paragraph so links translate in context and wrapped rects don't hide sibling bubbles.
        if (nowInWebView && !addedDirect && out.size - childStartIdx >= 2) {
            val slice = out.subList(childStartIdx, out.size).toList()
            val merged = mergeInlineSiblingRuns(slice, density)
            if (merged.size < slice.size) {
                out.subList(childStartIdx, out.size).clear()
                out.addAll(merged)
            }
        }

        return budget
    }

    private fun isExtractableNodeText(raw: String, inWebView: Boolean): Boolean {
        val text = raw.trim()
        if (text.isEmpty() || text.length > MAX_TEXT_LENGTH) return false
        if (STANDALONE_BULLET_REGEX.matches(text)) return false
        if (isMeaningfulTranslatableText(text)) return true
        // Keep short inline connectors/punctuation inside WebViews so inline merge preserves full sentences;
        // any unmerged non-meaningful fragments are filtered out later in deduplicateAndOrderRaw.
        return inWebView && text.length <= 8
    }

    internal fun isMeaningfulTranslatableText(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty() || text.length > MAX_TEXT_LENGTH) return false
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
    ): Pair<Float, Boolean> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val exact = runCatching {
                node.extraRenderingInfo?.textSizeInPx ?: -1f
            }.getOrDefault(-1f)
            if (exact > 6f && exact < 300f) {
                return exact to true
            }
        }
        return estimateTextSizePx(text, boxWidthPx, boxHeightPx) to false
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

    /**
     * Merges consecutive inline text/link runs emitted by the same WebView paragraph or list item
     * (e.g. "Here are some " + <a>"examples"</a> + " of common actions...") while leaving standalone
     * clickable nav bars, separate paragraphs, and distinct table columns untouched.
     */
    internal fun mergeInlineSiblingRuns(
        runs: List<RawNodeCapture>,
        density: Float,
    ): List<RawNodeCapture> {
        if (runs.size < 2) return runs
        val safeDensity = density.coerceAtLeast(1f)
        val result = ArrayList<RawNodeCapture>(runs.size)

        var current = runs[0]
        var currentHasPlainText = !current.isClickable
        var currentMergedCount = 1

        fun finalizeCurrent() {
            if (currentMergedCount > 1) {
                val finalSize = if (current.hasExactTextSize && current.textSizePx > 6f) {
                    current.textSizePx
                } else {
                    estimateTextSizePx(current.text, current.bounds.width, current.bounds.height)
                }
                result.add(
                    current.copy(
                        textSizePx = finalSize,
                        isBlock = true,
                    )
                )
            } else {
                result.add(current)
            }
        }

        for (i in 1 until runs.size) {
            val next = runs[i]
            if (canMergeInlineRun(current, currentHasPlainText, next, safeDensity)) {
                val mergedText = joinInlineText(current.text, next.text)
                val mergedBounds = current.bounds.union(next.bounds)
                val exactSize = when {
                    current.hasExactTextSize && current.textSizePx > 6f -> current.textSizePx to true
                    next.hasExactTextSize && next.textSizePx > 6f -> next.textSizePx to true
                    else -> minOf(
                        current.textSizePx.takeIf { it > 6f } ?: Float.MAX_VALUE,
                        next.textSizePx.takeIf { it > 6f } ?: Float.MAX_VALUE,
                    ).let { if (it == Float.MAX_VALUE) 0f else it } to false
                }
                current = RawNodeCapture(
                    text = mergedText,
                    bounds = mergedBounds,
                    textSizePx = exactSize.first,
                    hasExactTextSize = exactSize.second,
                    isClickable = current.isClickable && next.isClickable,
                    isBlock = false,
                )
                currentHasPlainText = currentHasPlainText || !next.isClickable
                currentMergedCount++
            } else {
                finalizeCurrent()
                current = next
                currentHasPlainText = !next.isClickable
                currentMergedCount = 1
            }
        }
        finalizeCurrent()
        return result
    }

    private fun canMergeInlineRun(
        cur: RawNodeCapture,
        curHasPlainText: Boolean,
        next: RawNodeCapture,
        density: Float,
    ): Boolean {
        if (cur.isBlock || next.isBlock) return false
        if (cur.text.length + next.text.length > MAX_TEXT_LENGTH) return false
        // Never merge a pure bar of clickable buttons/links with no plain prose text
        if (!curHasPlainText && cur.isClickable && next.isClickable) return false

        // Reject drastically different font sizes (e.g. heading vs body paragraph)
        if (cur.textSizePx > 8f && next.textSizePx > 8f) {
            val maxRatio = if (cur.hasExactTextSize && next.hasExactTextSize) 1.3f else 1.65f
            val larger = maxOf(cur.textSizePx, next.textSizePx)
            val smaller = minOf(cur.textSizePx, next.textSizePx)
            if (larger > smaller * maxRatio) return false
        }

        val refFontPx = when {
            cur.textSizePx > 8f && next.textSizePx > 8f -> minOf(cur.textSizePx, next.textSizePx)
            cur.textSizePx > 8f -> cur.textSizePx
            next.textSizePx > 8f -> next.textSizePx
            else -> minOf(cur.bounds.height, next.bounds.height).toFloat() * 0.65f
        }.coerceAtLeast(14f * density)
        val lineH = (refFontPx * 1.45f).coerceAtLeast(22f * density)

        val overlapY = minOf(cur.bounds.bottom, next.bounds.bottom) - maxOf(cur.bounds.top, next.bounds.top)
        val minH = minOf(cur.bounds.height, next.bounds.height).coerceAtLeast(1)
        val sameLineOrOverlapping = overlapY >= (minH * 0.2f).toInt().coerceAtLeast(2)

        if (sameLineOrOverlapping) {
            val hGap = maxOf(0, maxOf(next.bounds.left - cur.bounds.right, cur.bounds.left - next.bounds.right))
            return hGap <= (lineH * 2.2f).toInt()
        }

        // Direct line wrap inside the same paragraph (e.g. link at end of line 1, continuation on line 2)
        if (next.bounds.top >= cur.bounds.bottom - 4) {
            val vGap = next.bounds.top - cur.bounds.bottom
            val maxWrapGap = (lineH * 0.45f).toInt().coerceAtLeast((8f * density).toInt())
            val overlapX = minOf(cur.bounds.right, next.bounds.right) - maxOf(cur.bounds.left, next.bounds.left)
            val alignedLeft = abs(next.bounds.left - cur.bounds.left) <= (lineH * 3f).toInt()
            return vGap <= maxWrapGap && (overlapX > 0 || alignedLeft)
        }

        return false
    }

    internal fun joinInlineText(first: String, second: String): String {
        val a = first.trim()
        val b = second.trim()
        if (a.isEmpty()) return b
        if (b.isEmpty()) return a
        val lastCh = a.last()
        val firstCh = b.first()
        val noSpace = firstCh in NO_SPACE_BEFORE_CHARS ||
            lastCh in NO_SPACE_AFTER_CHARS ||
            (isCjkLike(lastCh) && isCjkLike(firstCh))
        return if (noSpace) "$a$b" else "$a $b"
    }

    private fun isCjkLike(ch: Char): Boolean {
        val script = Character.UnicodeScript.of(ch.code)
        return script == Character.UnicodeScript.HAN ||
            script == Character.UnicodeScript.HIRAGANA ||
            script == Character.UnicodeScript.KATAKANA
    }

    private fun normalizeWhitespace(text: String): String =
        text.replace(Regex("\\s+"), " ").trim()

    private fun compactKey(text: String): String =
        text.filterNot { it.isWhitespace() }.lowercase(Locale.ROOT)

    /**
     * True when [containerText] is an aggregate of the given runs: it textually contains at least two of them,
     * or a single one that covers most of it. Offscreen descendants are pruned, so coverage ratio alone
     * is unreliable for long scrolled containers — hence the "≥ 2 contained runs" rule.
     */
    internal fun isContainerOfRuns(containerText: String, runs: List<RawNodeCapture>): Boolean {
        val containerKey = compactKey(containerText)
        if (containerKey.isEmpty()) return false
        var containedCount = 0
        var coveredLen = 0
        for (r in runs) {
            val k = compactKey(r.text)
            if (k.length < 2 || k.length >= containerKey.length) continue
            if (containerKey.contains(k)) {
                containedCount++
                coveredLen += k.length
            }
        }
        return containedCount >= 2 || (containedCount == 1 && coveredLen >= containerKey.length * 0.7f)
    }

    /** Global pass: drops aggregate runs whose rect spatially encloses the runs whose text they repeat. */
    internal fun removeContainerRuns(raw: List<RawNodeCapture>): List<RawNodeCapture> {
        if (raw.size < 2) return raw
        val tol = 6
        return raw.filterIndexed { i, a ->
            val inside = raw.filterIndexed { j, b ->
                j != i &&
                    b.bounds.left >= a.bounds.left - tol &&
                    b.bounds.top >= a.bounds.top - tol &&
                    b.bounds.right <= a.bounds.right + tol &&
                    b.bounds.bottom <= a.bounds.bottom + tol
            }
            inside.isEmpty() || !isContainerOfRuns(a.text, inside)
        }
    }

    internal fun deduplicateAndOrderRaw(
        raw: List<RawNodeCapture>,
        density: Float,
    ): List<RawNodeCapture> {
        if (raw.isEmpty()) return emptyList()

        // Sort top-to-bottom (row quantized by ~18dp), then left-to-right
        val rowBandPx = (18f * density.coerceAtLeast(1f)).toInt().coerceAtLeast(16)
        val sorted = removeContainerRuns(raw).sortedWith(
            compareBy<RawNodeCapture> { it.bounds.top / rowBandPx }
                .thenBy { it.bounds.left }
                .thenByDescending { it.text.length }
        )

        val accepted = ArrayList<RawNodeCapture>()
        for (item in sorted) {
            val normalized = normalizeWhitespace(item.text)
            if (!isMeaningfulTranslatableText(normalized)) continue
            val rect = item.bounds
            val duplicate = accepted.any { existing ->
                val existingTxt = existing.text
                val existingRect = existing.bounds
                val sameText = existingTxt.equals(normalized, ignoreCase = true)
                val overlapVert = abs(existingRect.centerY - rect.centerY) < rowBandPx * 2
                val spatiallyInside = existingRect.contains(rect) || rect.contains(existingRect)
                (sameText && (overlapVert || spatiallyInside)) ||
                    (spatiallyInside && existingTxt.contains(normalized) && existingTxt.length <= normalized.length + 6)
            }
            if (!duplicate) {
                accepted.add(item.copy(text = normalized))
            }
            if (accepted.size >= MAX_CAPTURED_BLOCKS) break
        }

        return accepted
    }
}
