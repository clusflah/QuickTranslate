package com.quicktranslate.app.data

import android.content.Context
import android.content.SharedPreferences
import com.quicktranslate.app.model.AiConfig
import com.quicktranslate.app.model.AiProviderSavedProfile
import com.quicktranslate.app.model.CaptureMode
import com.quicktranslate.app.model.HotkeyAction
import com.quicktranslate.app.model.OverlayDisplayMode
import com.quicktranslate.app.model.TranslateEngineType
import com.quicktranslate.app.model.TranslationHistoryItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class AppStore private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("quick_translate_prefs", Context.MODE_PRIVATE)

    private val _configVersion = MutableStateFlow(0L)
    val configVersion: StateFlow<Long> = _configVersion.asStateFlow()

    private val _historyFlow = MutableStateFlow(loadHistoryInternal())
    val historyFlow: StateFlow<List<TranslationHistoryItem>> = _historyFlow.asStateFlow()

    private fun bump() {
        _configVersion.value = _configVersion.value + 1L
    }

    // --- Translation Engine & Languages ---
    var engineType: TranslateEngineType
        get() = TranslateEngineType.fromId(prefs.getString("engine_type", TranslateEngineType.FREE_WEB.id))
        set(value) {
            prefs.edit().putString("engine_type", value.id).apply()
            bump()
        }

    var sourceLang: String
        get() = prefs.getString("source_lang", "auto") ?: "auto"
        set(value) {
            prefs.edit().putString("source_lang", value).apply()
            bump()
        }

    var targetLang: String
        get() = prefs.getString("target_lang", "zh-CN") ?: "zh-CN"
        set(value) {
            prefs.edit().putString("target_lang", value).apply()
            bump()
        }

    var smartChineseSwapEn: Boolean
        get() = prefs.getBoolean("smart_zh_swap_en", true)
        set(value) {
            prefs.edit().putBoolean("smart_zh_swap_en", value).apply()
            bump()
        }

    // --- Screen Capture & Overlay Display ---
    var captureMode: CaptureMode
        get() = CaptureMode.fromId(prefs.getString("capture_mode", CaptureMode.AUTO_DUAL.id))
        set(value) {
            prefs.edit().putString("capture_mode", value.id).apply()
            bump()
        }

    var overlayDisplayMode: OverlayDisplayMode
        get() = OverlayDisplayMode.fromId(prefs.getString("overlay_display_mode", OverlayDisplayMode.HUD_PANEL.id))
        set(value) {
            prefs.edit().putString("overlay_display_mode", value.id).apply()
            bump()
        }

    var preferAccessibilityOverlay: Boolean
        get() = prefs.getBoolean("prefer_a11y_overlay", true)
        set(value) {
            prefs.edit().putBoolean("prefer_a11y_overlay", value).apply()
            bump()
        }

    var overlayCorner: String
        get() = prefs.getString("overlay_corner", "top_end") ?: "top_end"
        set(value) {
            prefs.edit().putString("overlay_corner", value).apply()
            bump()
        }

    var overlayAlpha: Float
        get() = prefs.getFloat("overlay_alpha", 0.95f).coerceIn(0.45f, 1.0f)
        set(value) {
            prefs.edit().putFloat("overlay_alpha", value.coerceIn(0.45f, 1.0f)).apply()
            bump()
        }

    var closeToMiniBall: Boolean
        get() = prefs.getBoolean("close_to_mini_ball", false)
        set(value) {
            prefs.edit().putBoolean("close_to_mini_ball", value).apply()
            bump()
        }

    // --- Phone Volume Key & TV Remote Shortcuts (aligned with cmfa-tv) ---
    var phoneVolumeShortcutEnabled: Boolean
        get() = prefs.getBoolean("phone_vol_shortcut_enabled", true)
        set(value) {
            prefs.edit().putBoolean("phone_vol_shortcut_enabled", value).apply()
            bump()
        }

    /** "vol_up_long" (default, no conflict with Clash vol_down_double) | "vol_down_long" | "vol_chord" */
    var phoneVolumeTriggerMode: String
        get() {
            val raw = prefs.getString("phone_vol_trigger_mode", "vol_up_long") ?: "vol_up_long"
            return if (raw == "vol_down_double") "vol_down_long" else raw
        }
        set(value) {
            prefs.edit().putString("phone_vol_trigger_mode", value).apply()
            bump()
        }

    var hotkeyAction: HotkeyAction
        get() = HotkeyAction.fromId(prefs.getString("hotkey_action", HotkeyAction.TOGGLE_HUD.id))
        set(value) {
            prefs.edit().putString("hotkey_action", value.id).apply()
            bump()
        }

    var tvShortcutEnabled: Boolean
        get() = prefs.getBoolean("tv_shortcut_enabled", true)
        set(value) {
            prefs.edit().putBoolean("tv_shortcut_enabled", value).apply()
            bump()
        }

    /** "double_menu" | "long_menu" | "prog_red" | "prog_green" | "prog_yellow" | "prog_blue" | "info" | "custom" */
    var tvShortcutPreset: String
        get() = prefs.getString("tv_shortcut_preset", "double_menu") ?: "double_menu"
        set(value) {
            prefs.edit().putString("tv_shortcut_preset", value).apply()
            bump()
        }

    var tvShortcutCustomKeyCode: Int
        get() = prefs.getInt("tv_shortcut_custom_key", 0)
        set(value) {
            prefs.edit().putInt("tv_shortcut_custom_key", value).apply()
            bump()
        }

    var tvShortcutCustomDoubleTap: Boolean
        get() = prefs.getBoolean("tv_shortcut_custom_double", false)
        set(value) {
            prefs.edit().putBoolean("tv_shortcut_custom_double", value).apply()
            bump()
        }

    // --- Notification Bar Quick Input Translate ---
    var notificationBarEnabled: Boolean
        get() = prefs.getBoolean("notif_bar_enabled", true)
        set(value) {
            prefs.edit().putBoolean("notif_bar_enabled", value).apply()
            bump()
        }

    var startNotificationOnBoot: Boolean
        get() = prefs.getBoolean("notif_boot_enabled", true)
        set(value) {
            prefs.edit().putBoolean("notif_boot_enabled", value).apply()
            bump()
        }

    var lastNotificationOriginal: String
        get() = prefs.getString("last_notif_orig", "") ?: ""
        set(value) = prefs.edit().putString("last_notif_orig", value).apply()

    var lastNotificationTranslated: String
        get() = prefs.getString("last_notif_trans", "") ?: ""
        set(value) = prefs.edit().putString("last_notif_trans", value).apply()

    // --- Dark Mode ("auto" | "dark" | "light") ---
    var darkMode: String
        get() = prefs.getString("dark_mode", "auto") ?: "auto"
        set(value) {
            prefs.edit().putString("dark_mode", value).apply()
            bump()
        }

    // --- AI LLM Multi-Slot Configuration (aligned with cmfa-tv, encrypted via Android Keystore) ---
    fun loadAiConfig(): AiConfig = AiConfig(
        baseUrl = prefs.getString("ai_base_url", "https://api.deepseek.com")?.trim().orEmpty(),
        apiKey = decryptSecret(prefs.getString("ai_api_key", "")).trim(),
        model = prefs.getString("ai_model", "deepseek-chat")?.trim().orEmpty(),
    )

    fun saveAiConfig(config: AiConfig) {
        val cleanUrl = config.baseUrl.trim()
        val cleanKey = config.apiKey.trim()
        val cleanModel = config.model.trim()
        prefs.edit()
            .putString("ai_base_url", cleanUrl)
            .putString("ai_api_key", if (cleanKey.isEmpty()) "" else encryptSecret(cleanKey))
            .putString("ai_model", cleanModel)
            .apply()

        if (cleanUrl.isNotBlank()) {
            val map = loadProviderProfiles()
            val slot = AiConfig.resolveProviderKey(cleanUrl)
            map[slot] = AiProviderSavedProfile(cleanUrl, cleanKey, cleanModel)
            saveProviderProfiles(map)
        }
        bump()
    }

    fun loadProviderProfiles(): MutableMap<String, AiProviderSavedProfile> {
        val raw = decryptSecret(prefs.getString("ai_provider_profiles_json", "{}")).ifBlank { "{}" }
        val map = AiConfig.decodeProfilesJson(raw)
        val active = loadAiConfig()
        if (active.baseUrl.isNotBlank() && active.apiKey.isNotBlank()) {
            val slot = AiConfig.resolveProviderKey(active.baseUrl)
            if (!map.containsKey(slot)) {
                map[slot] = AiProviderSavedProfile(active.baseUrl, active.apiKey, active.model)
            }
        }
        return map
    }

    fun saveProviderProfiles(map: Map<String, AiProviderSavedProfile>) {
        val encoded = AiConfig.encodeProfilesJson(map)
        prefs.edit()
            .putString("ai_provider_profiles_json", if (encoded == "{}") "{}" else encryptSecret(encoded))
            .apply()
        bump()
    }

    // --- Translation History ---
    fun recordHistory(original: String, translated: String, targetLang: String, provider: String) {
        val origTrim = original.trim()
        val transTrim = translated.trim()
        if (origTrim.isBlank() || transTrim.isBlank()) return
        val current = loadHistoryInternal().toMutableList()
        current.removeAll { it.original == origTrim && it.targetLang == targetLang }
        current.add(
            0,
            TranslationHistoryItem(
                id = System.currentTimeMillis(),
                original = origTrim.take(1500),
                translated = transTrim.take(2000),
                targetLang = targetLang,
                provider = provider,
                timestampMs = System.currentTimeMillis(),
            )
        )
        val capped = current.take(40)
        saveHistoryInternal(capped)
        _historyFlow.value = capped
    }

    fun clearHistory() {
        prefs.edit().remove("translation_history_json").apply()
        _historyFlow.value = emptyList()
    }

    private fun loadHistoryInternal(): List<TranslationHistoryItem> {
        val raw = prefs.getString("translation_history_json", "[]") ?: "[]"
        val out = ArrayList<TranslationHistoryItem>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val orig = o.optString("original", "")
                val trans = o.optString("translated", "")
                if (orig.isBlank() || trans.isBlank()) continue
                out.add(
                    TranslationHistoryItem(
                        id = o.optLong("id", i.toLong()),
                        original = orig,
                        translated = trans,
                        targetLang = o.optString("targetLang", "zh-CN"),
                        provider = o.optString("provider", ""),
                        timestampMs = o.optLong("timestampMs", 0L),
                    )
                )
            }
        }
        return out
    }

    private fun saveHistoryInternal(list: List<TranslationHistoryItem>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("original", item.original)
                    .put("translated", item.translated)
                    .put("targetLang", item.targetLang)
                    .put("provider", item.provider)
                    .put("timestampMs", item.timestampMs)
            )
        }
        prefs.edit().putString("translation_history_json", arr.toString()).apply()
    }

    companion object {
        private const val KS_PROVIDER = "AndroidKeyStore"
        private const val KS_ALIAS = "quick_translate_secret_v1"
        private const val ENC_PREFIX = "enc:v1:"

        @Synchronized
        private fun getOrCreateKey(): javax.crypto.SecretKey {
            val ks = java.security.KeyStore.getInstance(KS_PROVIDER).apply { load(null) }
            (ks.getKey(KS_ALIAS, null) as? javax.crypto.SecretKey)?.let { return it }
            val gen = javax.crypto.KeyGenerator.getInstance(
                android.security.keystore.KeyProperties.KEY_ALGORITHM_AES,
                KS_PROVIDER
            )
            gen.init(
                android.security.keystore.KeyGenParameterSpec.Builder(
                    KS_ALIAS,
                    android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
                        android.security.keystore.KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            return gen.generateKey()
        }

        private fun encryptSecret(plain: String): String {
            if (plain.isEmpty() || plain.startsWith(ENC_PREFIX)) return plain
            return runCatching {
                val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, getOrCreateKey())
                val iv = cipher.iv
                val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
                val out = ByteArray(1 + iv.size + ct.size)
                out[0] = iv.size.toByte()
                System.arraycopy(iv, 0, out, 1, iv.size)
                System.arraycopy(ct, 0, out, 1 + iv.size, ct.size)
                ENC_PREFIX + android.util.Base64.encodeToString(out, android.util.Base64.NO_WRAP)
            }.getOrDefault(plain)
        }

        private fun decryptSecret(stored: String?): String {
            if (stored.isNullOrEmpty()) return ""
            if (!stored.startsWith(ENC_PREFIX)) return stored
            return runCatching {
                val raw = android.util.Base64.decode(stored.removePrefix(ENC_PREFIX), android.util.Base64.NO_WRAP)
                if (raw.size < 2) return ""
                val ivLen = raw[0].toInt() and 0xFF
                if (ivLen <= 0 || raw.size <= 1 + ivLen) return ""
                val iv = raw.copyOfRange(1, 1 + ivLen)
                val ct = raw.copyOfRange(1 + ivLen, raw.size)
                val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(javax.crypto.Cipher.DECRYPT_MODE, getOrCreateKey(), javax.crypto.spec.GCMParameterSpec(128, iv))
                String(cipher.doFinal(ct), Charsets.UTF_8)
            }.getOrDefault("")
        }

        @Volatile
        private var INSTANCE: AppStore? = null

        fun get(context: Context): AppStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AppStore(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
