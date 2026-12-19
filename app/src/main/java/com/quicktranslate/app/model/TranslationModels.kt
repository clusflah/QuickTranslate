package com.quicktranslate.app.model

import android.graphics.Rect
import org.json.JSONObject
import java.util.Locale

enum class TranslateEngineType(val id: String, val label: String) {
    FREE_WEB("free_web", "免配置极速翻译 (Google/微软)"),
    AI_LLM("ai_llm", "AI 大模型翻译 (DeepSeek/Gemini等)");

    companion object {
        fun fromId(id: String?): TranslateEngineType =
            entries.firstOrNull { it.id == id } ?: FREE_WEB
    }
}

enum class CaptureMode(val id: String, val label: String, val shortDesc: String) {
    AUTO_DUAL("auto", "智能双模捕获", "优先无障碍极速提取，无文字节点自动切换静默截屏 OCR"),
    NODE_ONLY("node_only", "仅无障碍节点提取", "10ms 极速读取控件文字，零截屏开销"),
    OCR_ONLY("ocr_only", "强制截屏 OCR 识别", "使用 Android 11+ 无障碍静默截屏识别图片/游戏/漫画文字");

    companion object {
        fun fromId(id: String?): CaptureMode =
            entries.firstOrNull { it.id == id } ?: AUTO_DUAL
    }
}

enum class OverlayDisplayMode(val id: String, val label: String) {
    HUD_PANEL("panel", "悬浮面板对照"),
    IN_PLACE("in_place", "屏幕原位贴字");

    companion object {
        fun fromId(id: String?): OverlayDisplayMode =
            entries.firstOrNull { it.id == id } ?: HUD_PANEL
    }
}

enum class HotkeyAction(val id: String, val label: String) {
    TOGGLE_HUD("toggle_hud", "呼出/收起悬浮窗"),
    INSTANT_CAPTURE("instant_capture", "一键直接捕获并翻译当前页");

    companion object {
        fun fromId(id: String?): HotkeyAction =
            entries.firstOrNull { it.id == id } ?: TOGGLE_HUD
    }
}

data class LangOption(
    val code: String,
    val displayName: String,
    val shortLabel: String,
)

object SupportedLanguages {
    val SOURCE_LIST = listOf(
        LangOption("auto", "自动检测", "自动"),
        LangOption("en", "英语 (English)", "英语"),
        LangOption("zh-CN", "简体中文", "简中"),
        LangOption("zh-TW", "繁體中文", "繁中"),
        LangOption("ja", "日语 (日本語)", "日语"),
        LangOption("ko", "韩语 (한국어)", "韩语"),
        LangOption("ru", "俄语 (Русский)", "俄语"),
        LangOption("fr", "法语 (Français)", "法语"),
        LangOption("de", "德语 (Deutsch)", "德语"),
        LangOption("es", "西班牙语 (Español)", "西语"),
    )

    val TARGET_LIST = SOURCE_LIST.filter { it.code != "auto" }

    fun nameOf(code: String): String =
        SOURCE_LIST.firstOrNull { it.code.equals(code, ignoreCase = true) }?.displayName ?: code

    fun shortOf(code: String): String =
        SOURCE_LIST.firstOrNull { it.code.equals(code, ignoreCase = true) }?.shortLabel ?: code

    /**
     * When source is "auto" and auto-swap Chinese<->English is enabled:
     * if text is predominantly Chinese Han characters and target is Chinese, translate into English instead.
     */
    fun resolveEffectiveTargetLang(
        text: String,
        sourceLang: String,
        targetLang: String,
        smartChineseSwapEn: Boolean,
    ): String {
        if (!smartChineseSwapEn || !sourceLang.equals("auto", ignoreCase = true)) {
            return targetLang
        }
        if (!targetLang.startsWith("zh", ignoreCase = true)) {
            return targetLang
        }
        val meaningful = text.filter { !it.isWhitespace() && !it.isDigit() }
        if (meaningful.isEmpty()) return targetLang
        var hanCount = 0
        var kanaCount = 0
        for (ch in meaningful) {
            val script = Character.UnicodeScript.of(ch.code)
            if (script == Character.UnicodeScript.HAN) hanCount++
            if (script == Character.UnicodeScript.HIRAGANA || script == Character.UnicodeScript.KATAKANA) {
                kanaCount++
            }
        }
        // Japanese sentences contain Hiragana/Katakana mixed with Kanji — don't mistake Japanese for Chinese!
        if (kanaCount > 0) return targetLang
        val hanRatio = hanCount.toFloat() / meaningful.length.toFloat()
        return if (hanRatio >= 0.55f) "en" else targetLang
    }
}

data class CapturedTextBlock(
    val id: Int,
    val text: String,
    val bounds: Rect,
    val fromOcr: Boolean = false,
    val originalTextSizePx: Float = 0f,
)

data class TranslatedBlock(
    val id: Int,
    val original: String,
    val translated: String,
    val bounds: Rect,
    val fromOcr: Boolean = false,
    val originalTextSizePx: Float = 0f,
)

data class TranslationResult(
    val originalText: String,
    val translatedText: String,
    val detectedSourceLang: String,
    val targetLang: String,
    val providerName: String,
    val elapsedMs: Long,
)

data class PageCaptureTranslationResult(
    val blocks: List<TranslatedBlock>,
    val usedOcr: Boolean,
    val providerName: String,
    val targetLang: String,
    val elapsedMs: Long,
    val sourcePackage: String = "",
) {
    val combinedOriginal: String
        get() = blocks.joinToString("\n") { it.original }

    val combinedTranslated: String
        get() = blocks.joinToString("\n") { it.translated }
}

data class TranslationHistoryItem(
    val id: Long,
    val original: String,
    val translated: String,
    val targetLang: String,
    val provider: String,
    val timestampMs: Long,
)

data class AiPreset(
    val slotKey: String,
    val title: String,
    val baseUrl: String,
    val defaultModel: String,
    val hint: String,
)

val BUILTIN_AI_PRESETS = listOf(
    AiPreset("deepseek", "DeepSeek", "https://api.deepseek.com", "deepseek-chat", "高性价比中文/多语种直连首选"),
    AiPreset("siliconflow", "硅基流动", "https://api.siliconflow.cn/v1", "Qwen/Qwen2.5-7B-Instruct", "含多款免费极速模型"),
    AiPreset("gemini", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash", "Gemini 官方 OpenAI 兼容接口"),
    AiPreset("qwen", "通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus", "阿里云百炼直连"),
    AiPreset("zhipu", "智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash", "GLM-4-Flash 免费高速翻译"),
    AiPreset("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini", "官方 OpenAI 接口"),
    AiPreset("ollama", "Ollama 局域网", "http://127.0.0.1:11434/v1", "qwen2.5:7b", "本地离线私有大模型"),
)

data class AiProviderSavedProfile(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
)

/**
 * Multi-slot AI provider config modeled directly after cmfa-tv's AiConfig.
 */
data class AiConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
) {
    val isConfigured: Boolean
        get() = baseUrl.trim().isNotBlank() && model.trim().isNotBlank()

    fun resolveChatCompletionsUrl(): String {
        val raw = baseUrl.trim().trimEnd('/')
        if (raw.isEmpty()) return ""
        val withScheme = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) {
            raw
        } else {
            "https://$raw"
        }
        val lower = withScheme.lowercase(Locale.ROOT)
        if (lower.contains("generativelanguage.googleapis.com")) {
            return when {
                lower.endsWith("/chat/completions") -> withScheme
                lower.endsWith("/v1beta/openai") || lower.endsWith("/openai") -> "$withScheme/chat/completions"
                lower.endsWith("/v1beta") -> "$withScheme/openai/chat/completions"
                else -> "$withScheme/v1beta/openai/chat/completions"
            }
        }
        return when {
            lower.endsWith("/chat/completions") -> withScheme
            lower.endsWith("/v1") ||
                lower.endsWith("/v1beta") ||
                lower.endsWith("/v3") ||
                lower.endsWith("/v4") ||
                lower.endsWith("/openai") -> "$withScheme/chat/completions"
            else -> "$withScheme/v1/chat/completions"
        }
    }

    fun resolveModelsUrl(): String {
        val chatUrl = resolveChatCompletionsUrl()
        if (chatUrl.isEmpty()) return ""
        return if (chatUrl.endsWith("/chat/completions", ignoreCase = true)) {
            chatUrl.dropLast("/chat/completions".length) + "/models"
        } else {
            "${chatUrl.trimEnd('/')}/models"
        }
    }

    companion object {
        fun resolveProviderKey(baseUrl: String): String {
            val raw = baseUrl.trim()
            if (raw.isEmpty()) return "custom"
            val withScheme = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) raw else "https://$raw"
            val parsed = runCatching {
                val u = java.net.URI(withScheme)
                val h = u.host?.trim()?.lowercase(Locale.ROOT)?.trim('[', ']')?.takeIf { it.isNotEmpty() } ?: return@runCatching null
                val port = if (u.port > 0) u.port else if (u.scheme.equals("http", true)) 80 else 443
                h to port
            }.getOrNull() ?: return "custom"
            val (host, port) = parsed
            return when {
                host == "generativelanguage.googleapis.com" -> "gemini"
                host == "api.deepseek.com" -> "deepseek"
                host == "api.siliconflow.cn" -> "siliconflow"
                host == "dashscope.aliyuncs.com" -> "qwen"
                host == "open.bigmodel.cn" -> "zhipu"
                host == "api.openai.com" -> "openai"
                port == 11434 -> "ollama"
                else -> "custom:$host"
            }
        }

        fun decodeProfilesJson(jsonStr: String): MutableMap<String, AiProviderSavedProfile> {
            val map = LinkedHashMap<String, AiProviderSavedProfile>()
            runCatching {
                val root = JSONObject(jsonStr.ifBlank { "{}" })
                val keys = root.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val obj = root.optJSONObject(k) ?: continue
                    val u = obj.optString("baseUrl", "").trim()
                    if (u.isBlank()) continue
                    map[k] = AiProviderSavedProfile(
                        baseUrl = u,
                        apiKey = obj.optString("apiKey", "").trim(),
                        model = obj.optString("model", "").trim(),
                    )
                }
            }
            return map
        }

        fun encodeProfilesJson(map: Map<String, AiProviderSavedProfile>): String {
            val root = JSONObject()
            for ((k, v) in map) {
                if (v.baseUrl.isBlank() && v.apiKey.isBlank() && v.model.isBlank()) continue
                root.put(
                    k,
                    JSONObject()
                        .put("baseUrl", v.baseUrl.trim())
                        .put("apiKey", v.apiKey.trim())
                        .put("model", v.model.trim())
                )
            }
            return root.toString()
        }
    }
}
