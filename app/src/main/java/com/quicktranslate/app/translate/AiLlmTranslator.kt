package com.quicktranslate.app.translate

import com.quicktranslate.app.model.AiConfig
import com.quicktranslate.app.model.SupportedLanguages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * OpenAI-compatible + Gemini + DeepSeek + SiliconFlow + Ollama LLM translation & model discovery client,
 * modeled directly after cmfa-tv's AiApiClient.
 */
object AiLlmTranslator {

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    data class TestConnectionResult(
        val latencyMs: Long,
        val replyPreview: String,
    )

    suspend fun testConnection(config: AiConfig): Result<TestConnectionResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val endpoint = config.resolveChatCompletionsUrl()
                require(endpoint.isNotBlank() && config.model.isNotBlank()) {
                    "请先填写 API 地址与模型名称"
                }
                val body = JSONObject().apply {
                    put("model", config.model.trim())
                    put("temperature", 0.1)
                    put("max_tokens", 64)
                    put(
                        "messages",
                        JSONArray().put(
                            JSONObject()
                                .put("role", "user")
                                .put("content", "Reply with OK only.")
                        )
                    )
                }.toString()

                val t0 = System.currentTimeMillis()
                val raw = postJson(endpoint, config.apiKey, body)
                val elapsed = System.currentTimeMillis() - t0
                val reply = extractAssistantContent(raw)
                    .let(::stripThinkingAndFences)
                    .lineSequence()
                    .firstOrNull { it.isNotBlank() }
                    ?.trim()
                    ?.take(60)
                    .orEmpty()
                    .ifBlank { "OK" }
                TestConnectionResult(elapsed, reply)
            }
        }

    suspend fun fetchModels(config: AiConfig): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val modelsUrl = config.resolveModelsUrl()
                require(modelsUrl.isNotBlank()) { "请先填写 API 地址" }
                val isGemini = modelsUrl.contains("generativelanguage.googleapis.com", ignoreCase = true)
                val isOllama = modelsUrl.contains(":11434")

                runCatching {
                    val raw = getJson(modelsUrl, config.apiKey)
                    parseModelListJson(raw, stripModelsPrefix = isGemini)
                }.getOrElse { primaryErr ->
                    when {
                        isGemini && config.apiKey.isNotBlank() -> {
                            val nativeUrl =
                                "https://generativelanguage.googleapis.com/v1beta/models?key=${config.apiKey.trim()}"
                            val raw = getJson(nativeUrl, "")
                            parseModelListJson(raw, stripModelsPrefix = true)
                        }
                        isOllama -> {
                            val baseOrigin = modelsUrl.substringBefore("/v1/models").trimEnd('/')
                            val raw = getJson("$baseOrigin/api/tags", config.apiKey)
                            parseModelListJson(raw, stripModelsPrefix = false)
                        }
                        else -> throw primaryErr
                    }
                }
            }
        }

    suspend fun translateSingle(
        config: AiConfig,
        text: String,
        sourceLang: String,
        targetLang: String,
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        val endpoint = config.resolveChatCompletionsUrl()
        require(endpoint.isNotBlank() && config.model.isNotBlank()) {
            "AI 大模型未配置完整，请前往「AI 设置」填写 API Key 或切换为免配置翻译"
        }
        val targetName = SupportedLanguages.nameOf(targetLang)
        val sourceHint = if (sourceLang.equals("auto", ignoreCase = true)) {
            "auto-detected source language"
        } else {
            SupportedLanguages.nameOf(sourceLang)
        }

        val systemPrompt =
            "You are a fast, accurate UI and document translator. Translate the user's text from $sourceHint into $targetName ($targetLang). " +
                "Output ONLY the translated text without explanations, quotes, or markdown code blocks. Preserve line breaks and formatting."

        val body = JSONObject().apply {
            put("model", config.model.trim())
            put("temperature", 0.15)
            put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", systemPrompt))
                    .put(JSONObject().put("role", "user").put("content", text))
            )
        }.toString()

        val raw = postJson(endpoint, config.apiKey, body)
        val content = stripThinkingAndFences(extractAssistantContent(raw)).trim()
        if (content.isBlank()) throw IOException("AI 模型返回为空")
        content to "AI · ${config.model.substringAfterLast('/')}"
    }

    suspend fun translateBatch(
        config: AiConfig,
        texts: List<String>,
        sourceLang: String,
        targetLang: String,
    ): Pair<List<String>, String> = withContext(Dispatchers.IO) {
        if (texts.isEmpty()) return@withContext emptyList<String>() to "AI"
        if (texts.size == 1) {
            val (one, label) = translateSingle(config, texts.first(), sourceLang, targetLang)
            return@withContext listOf(one) to label
        }

        val endpoint = config.resolveChatCompletionsUrl()
        require(endpoint.isNotBlank() && config.model.isNotBlank()) {
            "AI 大模型未配置完整，请前往「AI 设置」配置"
        }

        val targetName = SupportedLanguages.nameOf(targetLang)
        val outAll = ArrayList<String>(texts.size)

        for (chunk in FreeWebTranslator.chunkByCountAndChars(texts, maxItems = 20, maxChars = 2500)) {
            val numberedInput = chunk.mapIndexed { i, t -> "[$i] ${t.replace('\n', ' ')}" }.joinToString("\n")
            val systemPrompt =
                "You are translating Android app screen UI elements into $targetName ($targetLang). " +
                    "Each input line starts with [index]. Translate EVERY line accurately and concisely for UI display, " +
                    "keeping the exact [index] prefix on each output line. Output ONLY the [index] lines, no extra commentary."

            val body = JSONObject().apply {
                put("model", config.model.trim())
                put("temperature", 0.1)
                put(
                    "messages",
                    JSONArray()
                        .put(JSONObject().put("role", "system").put("content", systemPrompt))
                        .put(JSONObject().put("role", "user").put("content", numberedInput))
                )
            }.toString()

            val raw = postJson(endpoint, config.apiKey, body)
            val cleaned = stripThinkingAndFences(extractAssistantContent(raw))
            outAll.addAll(FreeWebTranslator.unpackIndexedBatchLines(cleaned, chunk))
        }

        outAll to "AI · ${config.model.substringAfterLast('/')}"
    }

    private fun postJson(url: String, apiKey: String, jsonBody: String): String {
        val builder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
        if (apiKey.isNotBlank()) {
            builder.header("Authorization", "Bearer ${apiKey.trim()}")
        }
        client.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val errMsg = runCatching {
                    JSONObject(raw).optJSONObject("error")?.optString("message", "")
                }.getOrNull().orEmpty().ifBlank { raw.take(180) }
                throw IOException("HTTP ${resp.code}: $errMsg")
            }
            return raw
        }
    }

    private fun getJson(url: String, apiKey: String): String {
        val builder = Request.Builder().url(url).get()
        if (apiKey.isNotBlank()) {
            builder.header("Authorization", "Bearer ${apiKey.trim()}")
        }
        client.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}: ${raw.take(160)}")
            }
            return raw
        }
    }

    private fun extractAssistantContent(rawJson: String): String {
        val root = JSONObject(rawJson)
        val choices = root.optJSONArray("choices")
        if (choices != null && choices.length() > 0) {
            val msg = choices.optJSONObject(0)?.optJSONObject("message")
            if (msg != null) {
                return msg.optString("content", "")
            }
        }
        // Native Gemini generateContent fallback structure if user pasted non-openai endpoint
        val candidates = root.optJSONArray("candidates")
        if (candidates != null && candidates.length() > 0) {
            val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            if (parts != null && parts.length() > 0) {
                return parts.optJSONObject(0)?.optString("text", "").orEmpty()
            }
        }
        return ""
    }

    internal fun stripThinkingAndFences(text: String): String {
        var cleaned = text.replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "").trim()
        if (cleaned.startsWith("```")) {
            cleaned = cleaned
                .replace(Regex("^```[a-zA-Z0-9_-]*\\s*"), "")
                .replace(Regex("\\s*```$"), "")
                .trim()
        }
        return cleaned
    }

    internal fun parseModelListJson(rawBody: String, stripModelsPrefix: Boolean): List<String> {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return emptyList()

        val rawIds = LinkedHashSet<String>()
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i)
                val id = item?.optString("id", "")?.ifBlank { item.optString("name", "") }
                    ?: arr.optString(i, "")
                if (id.isNotBlank()) rawIds.add(id.trim())
            }
        } else {
            val root = JSONObject(trimmed)
            val dataArr = root.optJSONArray("data") ?: root.optJSONArray("models")
            if (dataArr != null) {
                for (i in 0 until dataArr.length()) {
                    val item = dataArr.optJSONObject(i) ?: continue
                    val methods = item.optJSONArray("supportedGenerationMethods")
                    if (methods != null) {
                        var ok = false
                        for (m in 0 until methods.length()) {
                            if (methods.optString(m) == "generateContent") {
                                ok = true
                                break
                            }
                        }
                        if (!ok) continue
                    }
                    val id = item.optString("id", "").ifBlank { item.optString("name", "") }.trim()
                    if (id.isNotBlank()) rawIds.add(id)
                }
            }
        }

        val normalized = rawIds.map { id ->
            if (stripModelsPrefix && id.startsWith("models/")) id.removePrefix("models/") else id
        }.distinct()

        val nonChatKeywords = listOf(
            "embedding", "rerank", "bge-", "whisper", "tts", "dall-e",
            "imagen", "veo", "moderation", "aqa", "asr", "omni-moderation"
        )
        return normalized.sortedWith(
            compareBy<String> { m ->
                val low = m.lowercase(Locale.ROOT)
                if (nonChatKeywords.any { low.contains(it) }) 1 else 0
            }.thenBy { it.lowercase(Locale.ROOT) }
        )
    }
}
