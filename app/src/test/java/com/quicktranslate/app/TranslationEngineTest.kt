package com.quicktranslate.app

import com.quicktranslate.app.capture.AccessibilityNodeExtractor
import com.quicktranslate.app.model.AiConfig
import com.quicktranslate.app.model.AiProviderSavedProfile
import com.quicktranslate.app.model.SupportedLanguages
import com.quicktranslate.app.translate.AiLlmTranslator
import com.quicktranslate.app.translate.FreeWebTranslator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationEngineTest {

    @Test
    fun smartChineseSwapEnglish_detectsChineseWithoutMisclassifyingJapanese() {
        // Pure Chinese when target is zh-CN -> auto swaps to English
        assertEquals(
            "en",
            SupportedLanguages.resolveEffectiveTargetLang(
                text = "你好，请问今天天气怎么样？",
                sourceLang = "auto",
                targetLang = "zh-CN",
                smartChineseSwapEn = true,
            )
        )

        // English text when target is zh-CN -> stays zh-CN
        assertEquals(
            "zh-CN",
            SupportedLanguages.resolveEffectiveTargetLang(
                text = "Settings and Network Diagnostics",
                sourceLang = "auto",
                targetLang = "zh-CN",
                smartChineseSwapEn = true,
            )
        )

        // Japanese sentence containing Kanji + Hiragana -> MUST NOT swap to English!
        assertEquals(
            "zh-CN",
            SupportedLanguages.resolveEffectiveTargetLang(
                text = "設定画面を開いてネットワークを確認してください",
                sourceLang = "auto",
                targetLang = "zh-CN",
                smartChineseSwapEn = true,
            )
        )
    }

    @Test
    fun aiConfig_resolvesEndpointsAndSlotsCorrectly() {
        val deepseek = AiConfig("https://api.deepseek.com", "sk-1", "deepseek-chat")
        assertEquals("https://api.deepseek.com/v1/chat/completions", deepseek.resolveChatCompletionsUrl())
        assertEquals("https://api.deepseek.com/v1/models", deepseek.resolveModelsUrl())
        assertEquals("deepseek", AiConfig.resolveProviderKey(deepseek.baseUrl))

        val gemini = AiConfig("https://generativelanguage.googleapis.com", "gk-1", "gemini-2.5-flash")
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            gemini.resolveChatCompletionsUrl()
        )
        assertEquals("gemini", AiConfig.resolveProviderKey(gemini.baseUrl))

        val encoded = AiConfig.encodeProfilesJson(
            mapOf("deepseek" to AiProviderSavedProfile("https://api.deepseek.com", "sk-test", "deepseek-chat"))
        )
        val decoded = AiConfig.decodeProfilesJson(encoded)
        assertEquals("sk-test", decoded["deepseek"]?.apiKey)
    }

    @Test
    fun freeWebTranslator_parsesGoogleAndEdgeAndUnpacksBatchLines() {
        val gtxRaw = """[[["你好世界","Hello world",null,null,10],["！","!",null,null,1]],null,"en"]"""
        val (gtxTrans, gtxLang) = FreeWebTranslator.parseGoogleGtxJson(gtxRaw)
        assertEquals("你好世界！", gtxTrans)
        assertEquals("en", gtxLang)

        val edgeRaw = """[{"detectedLanguage":{"language":"en","score":1.0},"translations":[{"text":"设置","to":"zh-Hans"}]},{"translations":[{"text":"网络","to":"zh-Hans"}]}]"""
        val (edgeList, edgeLang) = FreeWebTranslator.parseEdgeResponseJson(edgeRaw, 2)
        assertEquals(listOf("设置", "网络"), edgeList)
        assertEquals("en", edgeLang)

        val indexedJoined = "[0] 账户设置\n【1】 隐私与安全\n[2] 退出登录"
        val unpacked = FreeWebTranslator.unpackIndexedBatchLines(
            indexedJoined,
            listOf("Account Settings", "Privacy & Security", "Sign Out")
        )
        assertEquals(listOf("账户设置", "隐私与安全", "退出登录"), unpacked)
    }

    @Test
    fun aiTranslator_stripsThinkTagsAndCodeFences() {
        val raw = "<think>\nLet's translate carefully.\n</think>\n```text\n欢迎使用极速翻译\n```"
        assertEquals("欢迎使用极速翻译", AiLlmTranslator.stripThinkingAndFences(raw))
    }

    @Test
    fun nodeExtractor_filtersNoiseAndKeepsRealWords() {
        assertFalse(AccessibilityNodeExtractor.isMeaningfulTranslatableText("12:45"))
        assertFalse(AccessibilityNodeExtractor.isMeaningfulTranslatableText("99%"))
        assertFalse(AccessibilityNodeExtractor.isMeaningfulTranslatableText("X"))
        assertFalse(AccessibilityNodeExtractor.isMeaningfulTranslatableText("https://example.com/test"))
        assertTrue(AccessibilityNodeExtractor.isMeaningfulTranslatableText("Download Update"))
        assertTrue(AccessibilityNodeExtractor.isMeaningfulTranslatableText("設定"))
    }

    @Test
    fun nodeExtractor_estimatesLargerFontForHeadingsThanSubtitles() {
        val headingPx = AccessibilityNodeExtractor.estimateTextSizePx("设置", boxWidthPx = 220, boxHeightPx = 120)
        val itemPx = AccessibilityNodeExtractor.estimateTextSizePx("飞行模式", boxWidthPx = 300, boxHeightPx = 64)
        val multiLinePx = AccessibilityNodeExtractor.estimateTextSizePx(
            "这是一段包含多行文字的长说明段落，用来测试多行框体的单行字号估算是否合理",
            boxWidthPx = 420,
            boxHeightPx = 160,
        )
        assertTrue("Heading ($headingPx) should be larger than list item ($itemPx)", headingPx > itemPx)
        assertTrue("Multi-line paragraph ($multiLinePx) should not inflate to full box height", multiLinePx < 70f)
    }
}
