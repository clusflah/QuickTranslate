package com.quicktranslate.app.translate

import android.content.Context
import android.util.LruCache
import com.quicktranslate.app.data.AppStore
import com.quicktranslate.app.model.CapturedTextBlock
import com.quicktranslate.app.model.PageCaptureTranslationResult
import com.quicktranslate.app.model.SupportedLanguages
import com.quicktranslate.app.model.TranslateEngineType
import com.quicktranslate.app.model.TranslatedBlock
import com.quicktranslate.app.model.TranslationResult

/**
 * Unified translation coordinator with in-memory segment caching, smart Chinese<->English auto-swap,
 * and automatic Free Web fallback if AI LLM is selected without an API key configured yet.
 */
object TranslationRepository {

    private val segmentCache = LruCache<String, String>(400)

    private fun cacheKey(engineKey: String, targetLang: String, text: String): String =
        "$engineKey|$targetLang|${text.trim()}"

    suspend fun translateInput(
        context: Context,
        rawText: String,
        recordToHistory: Boolean = true,
    ): Result<TranslationResult> = runCatching {
        val cleaned = rawText.trim()
        require(cleaned.isNotEmpty()) { "请输入需要翻译的内容" }

        val store = AppStore.get(context)
        val srcLang = store.sourceLang
        val effectiveTarget = SupportedLanguages.resolveEffectiveTargetLang(
            text = cleaned,
            sourceLang = srcLang,
            targetLang = store.targetLang,
            smartChineseSwapEn = store.smartChineseSwapEn,
        )

        val aiCfg = store.loadAiConfig()
        val useAi = store.engineType == TranslateEngineType.AI_LLM &&
            aiCfg.isConfigured &&
            (aiCfg.apiKey.isNotBlank() || aiCfg.baseUrl.contains(":11434"))

        val engineTag = if (useAi) "ai:${aiCfg.model}" else "free"
        val key = cacheKey(engineTag, effectiveTarget, cleaned)
        val t0 = System.currentTimeMillis()

        val cached = segmentCache.get(key)
        if (!cached.isNullOrBlank()) {
            return@runCatching TranslationResult(
                originalText = cleaned,
                translatedText = cached,
                detectedSourceLang = srcLang,
                targetLang = effectiveTarget,
                providerName = if (useAi) "AI 缓存" else "极速缓存",
                elapsedMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
            )
        }

        val (translated, providerLabel, detected) = if (useAi) {
            val (out, label) = AiLlmTranslator.translateSingle(aiCfg, cleaned, srcLang, effectiveTarget)
            Triple(out, label, srcLang)
        } else {
            val res = FreeWebTranslator.translateSingle(cleaned, srcLang, effectiveTarget)
            val fallbackNote = if (store.engineType == TranslateEngineType.AI_LLM) {
                "${res.providerLabel} (AI未填Key自动兜底)"
            } else {
                res.providerLabel
            }
            Triple(res.translations.firstOrNull().orEmpty(), fallbackNote, res.detectedLang)
        }

        segmentCache.put(key, translated)
        val elapsed = System.currentTimeMillis() - t0
        if (recordToHistory) {
            store.recordHistory(cleaned, translated, effectiveTarget, providerLabel)
        }

        TranslationResult(
            originalText = cleaned,
            translatedText = translated,
            detectedSourceLang = detected,
            targetLang = effectiveTarget,
            providerName = providerLabel,
            elapsedMs = elapsed,
        )
    }

    suspend fun translateCapturedBlocks(
        context: Context,
        blocks: List<CapturedTextBlock>,
        usedOcr: Boolean,
        sourcePackage: String = "",
    ): Result<PageCaptureTranslationResult> = runCatching {
        require(blocks.isNotEmpty()) { "未在当前屏幕识别到可翻译的文字" }

        val store = AppStore.get(context)
        val srcLang = store.sourceLang
        val combinedSample = blocks
            .sortedByDescending { it.text.length }
            .joinToString(" ") { it.text }
            .take(800)
        val effectiveTarget = SupportedLanguages.resolveEffectiveTargetLang(
            text = combinedSample,
            sourceLang = srcLang,
            targetLang = store.targetLang,
            smartChineseSwapEn = store.smartChineseSwapEn,
        )

        val aiCfg = store.loadAiConfig()
        val useAi = store.engineType == TranslateEngineType.AI_LLM &&
            aiCfg.isConfigured &&
            (aiCfg.apiKey.isNotBlank() || aiCfg.baseUrl.contains(":11434"))
        val engineTag = if (useAi) "ai:${aiCfg.model}" else "free"

        val t0 = System.currentTimeMillis()
        val translatedMap = HashMap<Int, String>(blocks.size)
        val uncachedBlocks = ArrayList<CapturedTextBlock>()

        for (b in blocks) {
            val hit = segmentCache.get(cacheKey(engineTag, effectiveTarget, b.text))
            if (!hit.isNullOrBlank()) {
                translatedMap[b.id] = hit
            } else {
                uncachedBlocks.add(b)
            }
        }

        var providerLabel = if (useAi) "AI 缓存" else "极速缓存"
        if (uncachedBlocks.isNotEmpty()) {
            val rawTexts = uncachedBlocks.map { it.text }
            val (freshList, freshProvider) = if (useAi) {
                AiLlmTranslator.translateBatch(aiCfg, rawTexts, srcLang, effectiveTarget)
            } else {
                val res = FreeWebTranslator.translateBatch(rawTexts, srcLang, effectiveTarget)
                res.translations to res.providerLabel
            }
            providerLabel = freshProvider
            for (i in uncachedBlocks.indices) {
                val blk = uncachedBlocks[i]
                val rawTr = freshList.getOrNull(i)?.trim().orEmpty()
                if (rawTr.isNotBlank()) {
                    translatedMap[blk.id] = rawTr
                    segmentCache.put(cacheKey(engineTag, effectiveTarget, blk.text), rawTr)
                } else {
                    translatedMap[blk.id] = blk.text
                }
            }
        }

        val finalBlocks = blocks.map { b ->
            TranslatedBlock(
                id = b.id,
                original = b.text,
                translated = translatedMap[b.id] ?: b.text,
                bounds = b.bounds,
                fromOcr = b.fromOcr,
                originalTextSizePx = b.originalTextSizePx,
            )
        }

        val elapsed = System.currentTimeMillis() - t0
        PageCaptureTranslationResult(
            blocks = finalBlocks,
            usedOcr = usedOcr,
            providerName = providerLabel,
            targetLang = effectiveTarget,
            elapsedMs = elapsed,
            sourcePackage = sourcePackage,
        )
    }
}
