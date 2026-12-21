package com.quicktranslate.app.translate

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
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
 * Zero-configuration free translation engine:
 * 1. Microsoft Edge Translator API (native JSON batching, works directly in Mainland China & globally without VPN)
 * 2. Google Translate GTX endpoint (ultra-fast when Clash/global network is available)
 * 3. Youdao / MyMemory public fallback
 */
object FreeWebTranslator {

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36 EdgA/131.0.0.0"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    @Volatile
    private var cachedEdgeToken: String = ""

    @Volatile
    private var cachedEdgeTokenExpireMs: Long = 0L

    data class FreeBatchOutput(
        val translations: List<String>,
        val detectedLang: String,
        val providerLabel: String,
    )

    suspend fun translateSingle(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): FreeBatchOutput = withContext(Dispatchers.IO) {
        val batch = translateBatch(listOf(text), sourceLang, targetLang)
        batch
    }

    suspend fun translateBatch(
        texts: List<String>,
        sourceLang: String,
        targetLang: String,
    ): FreeBatchOutput = withContext(Dispatchers.IO) {
        if (texts.isEmpty()) {
            return@withContext FreeBatchOutput(emptyList(), sourceLang, "Free")
        }

        // 1. Try Microsoft Edge batch API first for multi-block captures (supports native JSON array up to 50 items & works with or without VPN)
        if (texts.size > 1) {
            val edgeRes = runCatching { translateViaEdgeBatch(texts, sourceLang, targetLang) }
            if (edgeRes.isSuccess) return@withContext edgeRes.getOrThrow()

            val gtxRes = runCatching { translateViaGoogleBatch(texts, sourceLang, targetLang) }
            if (gtxRes.isSuccess) return@withContext gtxRes.getOrThrow()

            throw edgeRes.exceptionOrNull() ?: gtxRes.exceptionOrNull() ?: IOException("免费翻译网络请求失败")
        }

        // For single text: try Google GTX first (fastest 1-RTT without auth token), instantly fall back to Edge -> Youdao
        val gtxSingle = runCatching { translateViaGoogleSingle(texts.first(), sourceLang, targetLang) }
        if (gtxSingle.isSuccess) return@withContext gtxSingle.getOrThrow()

        val edgeSingle = runCatching { translateViaEdgeBatch(texts, sourceLang, targetLang) }
        if (edgeSingle.isSuccess) return@withContext edgeSingle.getOrThrow()

        val ydSingle = runCatching { translateViaYoudaoFallback(texts.first()) }
        if (ydSingle.isSuccess) return@withContext ydSingle.getOrThrow()

        throw edgeSingle.exceptionOrNull()
            ?: gtxSingle.exceptionOrNull()
            ?: IOException("无法连接翻译服务，请检查网络或配置 AI 接口")
    }

    private fun fetchEdgeToken(): String {
        val now = System.currentTimeMillis()
        if (cachedEdgeToken.isNotBlank() && now < cachedEdgeTokenExpireMs) {
            return cachedEdgeToken
        }
        synchronized(this) {
            val nowInner = System.currentTimeMillis()
            if (cachedEdgeToken.isNotBlank() && nowInner < cachedEdgeTokenExpireMs) {
                return cachedEdgeToken
            }
            val req = Request.Builder()
                .url("https://edge.microsoft.com/translate/auth")
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("Edge Auth HTTP ${resp.code}")
                }
                val token = resp.body?.string()?.trim().orEmpty()
                if (token.isBlank()) throw IOException("Empty Edge auth token")
                cachedEdgeToken = token
                // Edge JWT lasts 10 minutes; cache for 7.5 minutes
                cachedEdgeTokenExpireMs = nowInner + 450_000L
                return token
            }
        }
    }

    private fun normalizeEdgeLang(code: String, isSource: Boolean): String {
        val c = code.trim()
        if (isSource && c.equals("auto", ignoreCase = true)) return ""
        return when (c.lowercase(Locale.ROOT)) {
            "zh-cn", "zh", "zh-hans" -> "zh-Hans"
            "zh-tw", "zh-hk", "zh-hant" -> "zh-Hant"
            else -> c
        }
    }

    private fun translateViaEdgeBatch(
        texts: List<String>,
        sourceLang: String,
        targetLang: String,
    ): FreeBatchOutput {
        val fromParam = normalizeEdgeLang(sourceLang, isSource = true)
        val toParam = normalizeEdgeLang(targetLang, isSource = false)

        val results = ArrayList<String>(texts.size)
        var detected = sourceLang

        // Chunk by both item count and total characters to stay well below Edge payload limits
        for (chunk in chunkByCountAndChars(texts, maxItems = 35, maxChars = 4500)) {
            val (chunkTrans, chunkDetected) = executeEdgeChunkWithAuthRetry(chunk, fromParam, toParam)
            results.addAll(chunkTrans)
            if (chunkDetected.isNotBlank()) {
                detected = chunkDetected
            }
        }

        return FreeBatchOutput(
            translations = results,
            detectedLang = detected,
            providerLabel = "Microsoft Edge",
        )
    }

    private fun executeEdgeChunkWithAuthRetry(
        chunk: List<String>,
        fromParam: String,
        toParam: String,
    ): Pair<List<String>, String> {
        val urlBuilder = "https://api-edge.cognitive.microsofttranslator.com/translate"
            .toHttpUrl()
            .newBuilder()
            .addQueryParameter("api-version", "3.0")
            .addQueryParameter("to", toParam)
        if (fromParam.isNotBlank()) {
            urlBuilder.addQueryParameter("from", fromParam)
        }
        val url = urlBuilder.build()

        val payloadArr = JSONArray()
        for (t in chunk) {
            payloadArr.put(JSONObject().put("Text", t))
        }
        val bodyStr = payloadArr.toString()

        var attempt = 0
        while (true) {
            val token = fetchEdgeToken()
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("User-Agent", USER_AGENT)
                .post(bodyStr.toRequestBody(JSON_MEDIA))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 401 && attempt == 0) {
                    cachedEdgeToken = ""
                    cachedEdgeTokenExpireMs = 0L
                    attempt++
                    return@use
                }
                if (resp.code == 401) {
                    cachedEdgeToken = ""
                    cachedEdgeTokenExpireMs = 0L
                }
                if (!resp.isSuccessful) {
                    throw IOException("Edge Translate HTTP ${resp.code}")
                }
                val raw = resp.body?.string().orEmpty()
                return parseEdgeResponseJson(raw, chunk.size)
            }
        }
    }

    internal fun parseEdgeResponseJson(raw: String, expectedCount: Int): Pair<List<String>, String> {
        val rootArr = JSONArray(raw)
        val out = ArrayList<String>(expectedCount)
        var detected = ""
        for (i in 0 until rootArr.length()) {
            val item = rootArr.optJSONObject(i)
            if (detected.isBlank()) {
                detected = item?.optJSONObject("detectedLanguage")?.optString("language", "").orEmpty()
            }
            val transArr = item?.optJSONArray("translations")
            val firstTrans = transArr?.optJSONObject(0)?.optString("text", "").orEmpty()
            out.add(firstTrans)
        }
        while (out.size < expectedCount) {
            out.add("")
        }
        return out to detected
    }

    private fun translateViaGoogleSingle(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): FreeBatchOutput {
        val sl = if (sourceLang.isBlank()) "auto" else sourceLang
        val url = "https://translate.googleapis.com/translate_a/single"
            .toHttpUrl()
            .newBuilder()
            .addQueryParameter("client", "gtx")
            .addQueryParameter("sl", sl)
            .addQueryParameter("tl", targetLang)
            .addQueryParameter("dt", "t")
            .addQueryParameter("q", text)
            .build()

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Google GTX HTTP ${resp.code}")
            }
            val raw = resp.body?.string().orEmpty()
            val (translated, detected) = parseGoogleGtxJson(raw)
            if (translated.isBlank()) throw IOException("Empty Google GTX translation")
            return FreeBatchOutput(
                translations = listOf(translated),
                detectedLang = detected.ifBlank { sl },
                providerLabel = "Google 翻译",
            )
        }
    }

    private fun translateViaGoogleBatch(
        texts: List<String>,
        sourceLang: String,
        targetLang: String,
    ): FreeBatchOutput {
        // Join with an unmistakable numeric anchor marker that Google GTX preserves across lines;
        // cap both item count and total chars so GET query length never overflows (HTTP 414).
        val results = ArrayList<String>(texts.size)
        var detected = sourceLang
        for (chunk in chunkByCountAndChars(texts, maxItems = 15, maxChars = 1200)) {
            val joined = chunk.mapIndexed { idx, s -> "[$idx] ${s.replace('\n', ' ')}" }.joinToString("\n")
            val single = translateViaGoogleSingle(joined, sourceLang, targetLang)
            detected = single.detectedLang
            val unpacked = unpackIndexedBatchLines(single.translations.firstOrNull().orEmpty(), chunk)
            results.addAll(unpacked)
        }
        return FreeBatchOutput(
            translations = results,
            detectedLang = detected,
            providerLabel = "Google 翻译",
        )
    }

    internal fun chunkByCountAndChars(
        texts: List<String>,
        maxItems: Int,
        maxChars: Int,
    ): List<List<String>> {
        if (texts.isEmpty()) return emptyList()
        val safeMaxItems = maxItems.coerceAtLeast(1)
        val safeMaxChars = maxChars.coerceAtLeast(100)
        val chunks = ArrayList<List<String>>()
        var current = ArrayList<String>()
        var currentChars = 0

        for (item in texts) {
            val itemCost = item.length + 8
            if (current.isNotEmpty() && (current.size >= safeMaxItems || currentChars + itemCost > safeMaxChars)) {
                chunks.add(current)
                current = ArrayList()
                currentChars = 0
            }
            current.add(item)
            currentChars += itemCost
        }
        if (current.isNotEmpty()) {
            chunks.add(current)
        }
        return chunks
    }

    internal fun parseGoogleGtxJson(raw: String): Pair<String, String> {
        val root = JSONArray(raw)
        val sentences = root.optJSONArray(0) ?: return "" to ""
        val sb = StringBuilder()
        for (i in 0 until sentences.length()) {
            val seg = sentences.optJSONArray(i) ?: continue
            val piece = seg.optString(0, "")
            if (piece != "null") sb.append(piece)
        }
        val detected = root.optString(2, "")
        return sb.toString().trim() to detected
    }

    internal fun unpackIndexedBatchLines(joinedTranslated: String, originals: List<String>): List<String> {
        if (originals.size == 1) {
            return listOf(joinedTranslated.replace(Regex("^\\s*[\\[【]0[\\]】]\\s*"), "").trim())
        }
        val map = HashMap<Int, StringBuilder>()
        var currentIdx = -1
        val lineRegex = Regex("^\\s*[\\[【](\\d+)[\\]】]\\s*(.*)$")
        for (line in joinedTranslated.lines()) {
            val m = lineRegex.matchEntire(line)
            if (m != null) {
                val parsedIdx = m.groupValues[1].toIntOrNull() ?: -1
                if (parsedIdx in originals.indices) {
                    currentIdx = parsedIdx
                    map.getOrPut(currentIdx) { StringBuilder() }.append(m.groupValues[2].trim())
                } else {
                    currentIdx = -1
                }
            } else if (currentIdx >= 0 && line.isNotBlank()) {
                val sb = map.getOrPut(currentIdx) { StringBuilder() }
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(line.trim())
            }
        }

        // If some indices got merged onto the same line (e.g. "[0] foo [1] bar"), recover them via marker scanning
        if (map.size < originals.size) {
            val inlineMarker = Regex("[\\[【](\\d+)[\\]】]\\s*")
            val matches = inlineMarker.findAll(joinedTranslated).filter {
                (it.groupValues[1].toIntOrNull() ?: -1) in originals.indices
            }.toList()
            if (matches.size > map.size) {
                map.clear()
                for (i in matches.indices) {
                    val idx = matches[i].groupValues[1].toInt()
                    val start = matches[i].range.last + 1
                    val end = if (i + 1 < matches.size) matches[i + 1].range.first else joinedTranslated.length
                    val segment = joinedTranslated.substring(start, end).trim()
                    if (segment.isNotEmpty()) {
                        map.getOrPut(idx) { StringBuilder() }.append(segment)
                    }
                }
            }
        }

        // Keep every matched index aligned without shifting subsequent entries if one index was omitted
        if (map.isNotEmpty()) {
            return originals.indices.map { idx ->
                map[idx]?.toString()?.trim().orEmpty()
            }
        }

        // Fallback only when no indexed markers exist at all: plain line split
        val plainLines = joinedTranslated.lines().map {
            it.replace(Regex("^\\s*[\\[【]\\d+[\\]】]\\s*"), "").trim()
        }.filter { it.isNotEmpty() }
        return originals.indices.map { idx ->
            plainLines.getOrNull(idx).orEmpty()
        }
    }

    private fun translateViaYoudaoFallback(text: String): FreeBatchOutput {
        val url = "https://fanyi.youdao.com/translate"
            .toHttpUrl()
            .newBuilder()
            .addQueryParameter("doctype", "json")
            .addQueryParameter("type", "AUTO")
            .addQueryParameter("i", text)
            .build()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Youdao HTTP ${resp.code}")
            val root = JSONObject(resp.body?.string().orEmpty())
            val outer = root.optJSONArray("translateResult") ?: throw IOException("Empty Youdao result")
            val sb = StringBuilder()
            for (i in 0 until outer.length()) {
                val row = outer.optJSONArray(i) ?: continue
                if (i > 0) sb.append('\n')
                for (j in 0 until row.length()) {
                    sb.append(row.optJSONObject(j)?.optString("tgt", "").orEmpty())
                }
            }
            val out = sb.toString().trim()
            if (out.isBlank()) throw IOException("Blank Youdao translation")
            return FreeBatchOutput(
                translations = listOf(out),
                detectedLang = "auto",
                providerLabel = "有道极速兜底",
            )
        }
    }
}
