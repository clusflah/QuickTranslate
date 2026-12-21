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

    @Test
    fun nodeExtractor_mergesWebViewInlineLinksIntoCoherentParagraphsWithoutMergingNavBars() {
        val density = 3.0f
        // Case 1: Bullet item with inline <a> link and wrapped continuation overlapping line 1
        val bulletRuns = listOf(
            AccessibilityNodeExtractor.RawNodeCapture(
                text = "Here are some",
                bounds = AccessibilityNodeExtractor.BoxRect(170, 1170, 470, 1230),
                textSizePx = 42f,
                isClickable = false,
            ),
            AccessibilityNodeExtractor.RawNodeCapture(
                text = "examples",
                bounds = AccessibilityNodeExtractor.BoxRect(480, 1170, 700, 1230),
                textSizePx = 42f,
                isClickable = true,
            ),
            AccessibilityNodeExtractor.RawNodeCapture(
                text = "of common actions you can perform with Workers.",
                bounds = AccessibilityNodeExtractor.BoxRect(170, 1170, 910, 1420),
                textSizePx = 42f,
                isClickable = false,
            ),
        )
        val mergedBullet = AccessibilityNodeExtractor.mergeInlineSiblingRuns(bulletRuns, density)
        assertEquals(1, mergedBullet.size)
        assertEquals(
            "Here are some examples of common actions you can perform with Workers.",
            mergedBullet[0].text
        )
        assertEquals(AccessibilityNodeExtractor.BoxRect(170, 1170, 910, 1420), mergedBullet[0].bounds)
        assertTrue(mergedBullet[0].isBlock)

        // Case 2: Paragraph with link at end of line 1 and continuation on line 2
        val paraRuns = listOf(
            AccessibilityNodeExtractor.RawNodeCapture(
                text = "We invite you to join the",
                bounds = AccessibilityNodeExtractor.BoxRect(80, 1690, 620, 1750),
                textSizePx = 42f,
                isClickable = false,
            ),
            AccessibilityNodeExtractor.RawNodeCapture(
                text = "Discord",
                bounds = AccessibilityNodeExtractor.BoxRect(630, 1690, 800, 1750),
                textSizePx = 42f,
                isClickable = true,
            ),
            AccessibilityNodeExtractor.RawNodeCapture(
                text = "community. This is a great place to get help.",
                bounds = AccessibilityNodeExtractor.BoxRect(80, 1765, 920, 1940),
                textSizePx = 42f,
                isClickable = false,
            ),
        )
        val mergedPara = AccessibilityNodeExtractor.mergeInlineSiblingRuns(paraRuns, density)
        assertEquals(1, mergedPara.size)
        assertEquals(
            "We invite you to join the Discord community. This is a great place to get help.",
            mergedPara[0].text
        )

        // Case 3: Pure clickable nav bar MUST NOT merge
        val navRuns = listOf(
            AccessibilityNodeExtractor.RawNodeCapture(
                text = "Home",
                bounds = AccessibilityNodeExtractor.BoxRect(40, 100, 160, 150),
                textSizePx = 36f,
                isClickable = true,
            ),
            AccessibilityNodeExtractor.RawNodeCapture(
                text = "Docs",
                bounds = AccessibilityNodeExtractor.BoxRect(190, 100, 310, 150),
                textSizePx = 36f,
                isClickable = true,
            ),
            AccessibilityNodeExtractor.RawNodeCapture(
                text = "Pricing",
                bounds = AccessibilityNodeExtractor.BoxRect(340, 100, 480, 150),
                textSizePx = 36f,
                isClickable = true,
            ),
        )
        val mergedNav = AccessibilityNodeExtractor.mergeInlineSiblingRuns(navRuns, density)
        assertEquals(3, mergedNav.size)

        // Case 4: Separate paragraphs with paragraph vertical margin MUST NOT merge
        val separateParas = listOf(
            AccessibilityNodeExtractor.RawNodeCapture(
                text = "Hi,",
                bounds = AccessibilityNodeExtractor.BoxRect(80, 350, 180, 410),
                textSizePx = 42f,
                isClickable = false,
            ),
            AccessibilityNodeExtractor.RawNodeCapture(
                text = "Congratulations on deploying your first Workers script.",
                bounds = AccessibilityNodeExtractor.BoxRect(80, 500, 960, 680),
                textSizePx = 42f,
                isClickable = false,
            ),
        )
        val mergedSeparate = AccessibilityNodeExtractor.mergeInlineSiblingRuns(separateParas, density)
        assertEquals(2, mergedSeparate.size)
    }

    @Test
    fun nodeExtractor_keepsMoreThan42BlocksAndJoinsInlinePunctuationCleanly() {
        assertEquals("Click here.", AccessibilityNodeExtractor.joinInlineText("Click here", "."))
        assertEquals("点击这里", AccessibilityNodeExtractor.joinInlineText("点击", "这里"))

        val many = (0 until 60).map { idx ->
            AccessibilityNodeExtractor.RawNodeCapture(
                text = "Paragraph item $idx",
                bounds = AccessibilityNodeExtractor.BoxRect(40, idx * 80, 900, idx * 80 + 50),
                textSizePx = 36f,
            )
        }
        val accepted = AccessibilityNodeExtractor.deduplicateAndOrderRaw(many, density = 3.0f)
        assertEquals(60, accepted.size)
    }

    @Test
    fun nodeExtractor_dropsAggregateContainerRepeatingChildParagraphs() {
        fun run(text: String, l: Int, t: Int, r: Int, b: Int) = AccessibilityNodeExtractor.RawNodeCapture(
            text = text,
            bounds = AccessibilityNodeExtractor.BoxRect(l, t, r, b),
            textSizePx = 42f,
        )
        // Mail body container exposes full text (incl. offscreen paragraphs) with a huge rect
        val container = run(
            "December 15, 2026 Oracle Critical Security Patch Update for December 2026 Dear Oracle Customer, " +
                "Oracle Critical Security Patch Update (CSPU) for December 2026 was released on December 15, 2026. " +
                "Customers using Oracle-managed cloud services will continue to receive security updates.",
            60, 330, 1180, 2500,
        )
        val title = run("December 15, 2026 Oracle Critical Security Patch Update for December 2026", 140, 370, 1100, 590)
        val dear = run("Dear Oracle Customer,", 140, 700, 720, 770)
        val para = run("Oracle Critical Security Patch Update (CSPU) for December 2026 was released on December 15, 2026.", 140, 860, 1100, 1080)
        val kept = AccessibilityNodeExtractor.removeContainerRuns(listOf(container, title, dear, para))
        assertEquals(listOf(title, dear, para), kept)

        // A paragraph containing a single short link child must be kept
        val paragraph = run("Read our privacy policy before continuing with the setup", 40, 100, 1000, 220)
        val link = run("privacy policy", 300, 100, 560, 160)
        assertTrue(
            AccessibilityNodeExtractor.removeContainerRuns(listOf(paragraph, link)).contains(paragraph)
        )

        // Identical texts are left to the regular dedupe (never both dropped)
        val a = run("Settings", 0, 0, 300, 80)
        val b = run("Settings", 0, 0, 300, 80)
        assertEquals(2, AccessibilityNodeExtractor.removeContainerRuns(listOf(a, b)).size)
    }

    @Test
    fun freeWebTranslator_chunksByCharsAndPreservesIndexAlignmentWhenLineMissing() {
        val chunks = FreeWebTranslator.chunkByCountAndChars(
            texts = listOf("a".repeat(600), "b".repeat(600), "c".repeat(600)),
            maxItems = 15,
            maxChars = 1200,
        )
        assertEquals(3, chunks.size)

        // Missing [1] must NOT shift [2] into slot 1
        val partial = "[0] 第一段\n[2] 第三段"
        val unpackedPartial = FreeWebTranslator.unpackIndexedBatchLines(
            partial,
            listOf("First", "Second", "Third")
        )
        assertEquals(listOf("第一段", "", "第三段"), unpackedPartial)

        // Inline merged markers recover all items
        val inline = "[0] 你好 [1] 世界 [2] 测试"
        val unpackedInline = FreeWebTranslator.unpackIndexedBatchLines(
            inline,
            listOf("Hello", "World", "Test")
        )
        assertEquals(listOf("你好", "世界", "测试"), unpackedInline)
    }
}
