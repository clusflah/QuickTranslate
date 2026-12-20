package com.quicktranslate.app.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quicktranslate.app.data.AppStore
import com.quicktranslate.app.model.AiConfig
import com.quicktranslate.app.model.AiProviderSavedProfile
import com.quicktranslate.app.model.BUILTIN_AI_PRESETS
import com.quicktranslate.app.model.TranslateEngineType
import com.quicktranslate.app.privilege.SystemPrivilegeManager
import com.quicktranslate.app.privilege.SystemPrivilegeSnapshot
import com.quicktranslate.app.translate.AiLlmTranslator
import com.quicktranslate.app.ui.theme.HudGlassCard
import com.quicktranslate.app.ui.theme.HudPreferenceGroup
import com.quicktranslate.app.ui.theme.HudPreferenceRow
import com.quicktranslate.app.ui.theme.LocalHudColors
import com.quicktranslate.app.update.AppUpdater
import com.quicktranslate.app.update.appUpdater
import com.quicktranslate.app.ui.theme.bouncyClickable
import kotlinx.coroutines.launch

@Composable
fun PrivilegeHubTabScreen(
    privSnap: SystemPrivilegeSnapshot,
    onRefreshPriv: () -> Unit,
    onRequestNotificationPerm: () -> Unit,
) {
    val ctx = LocalContext.current
    val ext = LocalHudColors.current
    val scope = rememberCoroutineScope()
    var grantingShizuku by remember { mutableStateOf(false) }
    var showAdbDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Shizuku & ADB 1-Tap Permanent Privilege Card (modeled after cmfa-tv)
        item {
            HudGlassCard(
                cornerRadius = 16.dp,
                highlighted = true,
                elevated = true,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AdminPanelSettings,
                            contentDescription = null,
                            tint = ext.accentCyan,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Clash 同款 Shizuku / ADB 一键永久固化引擎",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = buildString {
                                    append("WRITE_SECURE_SETTINGS: ")
                                    append(if (privSnap.hasWriteSecureSettings) "已永久固化" else "未授权")
                                    append(" · Shizuku: ")
                                    append(
                                        when {
                                            privSnap.shizukuGranted -> "已授权就绪"
                                            privSnap.shizukuRunning -> "运行中(待授权)"
                                            privSnap.shizukuInstalled -> "已安装(未启动)"
                                            else -> "未安装"
                                        }
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Text(
                        text = "通过 Shizuku 或 ADB 一次性授予 WRITE_SECURE_SETTINGS、悬浮窗 AppOps、通知权限及 Doze 防杀白名单，并自动激活无障碍服务（重启手机不掉权限）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // 1-Tap Shizuku Grant All
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(ext.accentCyan)
                                .bouncyClickable(enabled = !grantingShizuku) {
                                    if (!privSnap.shizukuRunning) {
                                        val opened = SystemPrivilegeManager.openShizukuApp(ctx)
                                        if (!opened) {
                                            Toast.makeText(ctx, "未检测到运行中的 Shizuku，可使用右侧 ADB 命令授权", Toast.LENGTH_LONG).show()
                                        }
                                        return@bouncyClickable
                                    }
                                    grantingShizuku = true
                                    scope.launch {
                                        val res = SystemPrivilegeManager.requestShizukuAndGrantAll(ctx)
                                        grantingShizuku = false
                                        onRefreshPriv()
                                        res.onSuccess {
                                            Toast.makeText(ctx, "Shizuku 一键永久授权与无障碍激活成功！", Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(ctx, err.message ?: "授权失败", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                                .padding(vertical = 9.dp, horizontal = 8.dp)
                        ) {
                            if (grantingShizuku) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                text = if (privSnap.shizukuRunning) "⚡ Shizuku 一键全授权" else "打开 Shizuku",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }

                        // ADB Command Dialog
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(ext.recessedSurface)
                                .border(1.dp, ext.cardBorder, RoundedCornerShape(10.dp))
                                .bouncyClickable { showAdbDialog = true }
                                .padding(vertical = 9.dp, horizontal = 12.dp)
                        ) {
                            Icon(Icons.Rounded.Terminal, null, tint = ext.accentViolet, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("ADB 命令", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // 2. Core 4 Permissions Checklist
        item {
            HudPreferenceGroup(title = "核心运行权限状态 (${privSnap.coreReadyCount}/4 就绪)") {
                // (1) Accessibility Service
                HudPreferenceRow(
                    icon = Icons.Rounded.AccessibilityNew,
                    title = "无障碍服务（快捷键 + 捕获 + 免权限悬浮层）",
                    subtitle = when {
                        privSnap.accessibilityConnected -> "运行中 · 音量键快捷键、节点提取与静默截屏 OCR 全部可用"
                        privSnap.accessibilityEnabled -> "系统已勾选但服务未连接，可点此重新开启"
                        privSnap.canSelfEnableAccessibility -> "已具备高阶权限，点击右侧「一键直启」无需翻找系统设置"
                        else -> "未开启 · 点击跳转系统无障碍设置开启「极速译」"
                    },
                    iconTint = if (privSnap.accessibilityConnected) ext.success else ext.warning,
                    showDivider = true,
                    onClick = {
                        if (privSnap.canSelfEnableAccessibility && !privSnap.accessibilityConnected) {
                            scope.launch {
                                SystemPrivilegeManager.enableAccessibilityServiceDirectly(ctx)
                                    .onSuccess {
                                        onRefreshPriv()
                                        Toast.makeText(ctx, "已直接激活无障碍服务！", Toast.LENGTH_SHORT).show()
                                    }
                                    .onFailure {
                                        SystemPrivilegeManager.openAccessibilitySettings(ctx)
                                    }
                            }
                        } else {
                            SystemPrivilegeManager.openAccessibilitySettings(ctx)
                        }
                    },
                    trailing = {
                        StatusPill(
                            ok = privSnap.accessibilityConnected,
                            okLabel = "已连接",
                            actionLabel = if (privSnap.canSelfEnableAccessibility) "一键直启" else "去开启"
                        )
                    }
                )

                // (2) System Alert Window
                HudPreferenceRow(
                    icon = Icons.Rounded.Layers,
                    title = "系统悬浮窗权限 (SYSTEM_ALERT_WINDOW)",
                    subtitle = if (privSnap.overlayGranted) {
                        "已授予 · 即使关闭无障碍也能独立弹出悬浮窗"
                    } else if (privSnap.accessibilityConnected) {
                        "未单独授予（当前已通过无障碍原生悬浮层免权限运行，可选开启兜底）"
                    } else {
                        "未授予 · 建议开启以作为悬浮窗备用通道"
                    },
                    iconTint = if (privSnap.overlayGranted || privSnap.accessibilityConnected) ext.success else ext.warning,
                    showDivider = true,
                    onClick = { SystemPrivilegeManager.openOverlaySettings(ctx) },
                    trailing = {
                        StatusPill(
                            ok = privSnap.overlayGranted,
                            okLabel = "已授予",
                            actionLabel = if (privSnap.accessibilityConnected) "可选兜底" else "去授权"
                        )
                    }
                )

                // (3) Notification Permission
                HudPreferenceRow(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "通知栏权限 (POST_NOTIFICATIONS)",
                    subtitle = if (privSnap.notificationsEnabled) {
                        "已允许 · 支持常驻通知栏直接打字输入翻译"
                    } else {
                        "未允许 · 开启后可在通知栏内原地打字翻译"
                    },
                    iconTint = if (privSnap.notificationsEnabled) ext.success else ext.warning,
                    showDivider = true,
                    onClick = onRequestNotificationPerm,
                    trailing = {
                        StatusPill(
                            ok = privSnap.notificationsEnabled,
                            okLabel = "已允许",
                            actionLabel = "去允许"
                        )
                    }
                )

                // (4) Battery Optimization Whitelist
                HudPreferenceRow(
                    icon = Icons.Rounded.BatteryChargingFull,
                    title = "忽略电池优化 (防杀后台白名单)",
                    subtitle = if (privSnap.batteryWhitelisted) {
                        "已加入白名单 · 锁屏与后台长驻不易被国产 ROM 清理"
                    } else {
                        "未加入白名单 · 点击直接弹出系统白名单授权框"
                    },
                    iconTint = if (privSnap.batteryWhitelisted) ext.success else ext.warning,
                    onClick = { SystemPrivilegeManager.requestIgnoreBatteryOptimizations(ctx) },
                    trailing = {
                        StatusPill(
                            ok = privSnap.batteryWhitelisted,
                            okLabel = "已白名单",
                            actionLabel = "一键加入"
                        )
                    }
                )
            }
        }
    }

    if (showAdbDialog) {
        val fullCmd = remember { SystemPrivilegeManager.buildAdbGuideCommands(ctx) }
        val singleShell = remember { SystemPrivilegeManager.buildSingleShellGrantLine(ctx) }
        AlertDialog(
            onDismissRequest = {
                showAdbDialog = false
                onRefreshPriv()
            },
            title = { Text("ADB / 黑阈 / 甲壳虫一键永久授权") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = fullCmd,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ext.recessedSurface)
                            .padding(10.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    copyText(ctx, singleShell)
                }) {
                    Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("复制纯 Shell 命令")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAdbDialog = false }) {
                    Text("关闭")
                }
            }
        )
    }
}

@Composable
private fun StatusPill(
    ok: Boolean,
    okLabel: String,
    actionLabel: String,
) {
    val ext = LocalHudColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (ok) ext.success.copy(alpha = 0.15f) else ext.accentCyan.copy(alpha = 0.16f))
            .border(
                0.8.dp,
                if (ok) ext.success.copy(alpha = 0.5f) else ext.accentCyan.copy(alpha = 0.6f),
                RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            text = if (ok) okLabel else actionLabel,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (ok) ext.success else ext.accentCyan
        )
    }
}

@Composable
fun AiAndSettingsTabScreen() {
    val ctx = LocalContext.current
    val ext = LocalHudColors.current
    val store = remember(ctx) { AppStore.get(ctx) }
    val cfgVer by store.configVersion.collectAsState()
    val scope = rememberCoroutineScope()

    var engineType by remember(cfgVer) { mutableStateOf(store.engineType) }
    var darkMode by remember(cfgVer) { mutableStateOf(store.darkMode) }

    val savedProfiles = remember {
        mutableStateMapOf<String, AiProviderSavedProfile>().apply {
            putAll(store.loadProviderProfiles())
        }
    }
    val initialCfg = remember { store.loadAiConfig() }
    var baseUrl by remember { mutableStateOf(initialCfg.baseUrl) }
    var apiKey by remember { mutableStateOf(initialCfg.apiKey) }
    var modelName by remember { mutableStateOf(initialCfg.model) }
    var showApiKey by remember { mutableStateOf(false) }

    var testing by remember { mutableStateOf(false) }
    var fetchingModels by remember { mutableStateOf(false) }
    var fetchedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var showModelPicker by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    fun syncDraftToSlot() {
        val slot = AiConfig.resolveProviderKey(baseUrl)
        if (baseUrl.isNotBlank()) {
            savedProfiles[slot] = AiProviderSavedProfile(baseUrl.trim(), apiKey.trim(), modelName.trim())
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Primary Engine Choice
        item {
            HudPreferenceGroup(title = "当前启用翻译引擎") {
                for ((idx, eng) in TranslateEngineType.entries.withIndex()) {
                    val selected = engineType == eng
                    HudPreferenceRow(
                        icon = if (eng == TranslateEngineType.FREE_WEB) Icons.Rounded.Translate else Icons.Rounded.AutoAwesome,
                        title = eng.label,
                        subtitle = if (eng == TranslateEngineType.FREE_WEB) {
                            "无需任何 API Key，内置 Google GTX + 微软 Edge 批量直连 + 有道兜底，开箱即用"
                        } else {
                            "语义更自然精准，支持 DeepSeek / Gemini / 硅基流动 / 千问 / 智谱 / Ollama 多槽位独立保存"
                        },
                        showDivider = idx < TranslateEngineType.entries.lastIndex,
                        onClick = {
                            engineType = eng
                            store.engineType = eng
                        },
                        trailing = { RadioDot(selected = selected) }
                    )
                }
            }
        }

        // 2. Clash-Style Multi-Slot AI Provider Config Card
        item {
            HudGlassCard(cornerRadius = 16.dp, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "AI 大模型多服务商槽位 (切换预设自动记忆各自 Key)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = ext.accentCyan
                    )

                    // Preset Chips Row
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        val activeSlot = AiConfig.resolveProviderKey(baseUrl)
                        for (preset in BUILTIN_AI_PRESETS) {
                            val isCurrent = activeSlot == preset.slotKey
                            val hasSavedKey = savedProfiles[preset.slotKey]?.apiKey?.isNotBlank() == true
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (isCurrent) ext.accentCyan.copy(alpha = 0.2f) else ext.recessedSurface)
                                    .border(
                                        1.dp,
                                        if (isCurrent) ext.accentCyan else ext.cardBorder,
                                        RoundedCornerShape(9.dp)
                                    )
                                    .clickable {
                                        syncDraftToSlot()
                                        val remembered = savedProfiles[preset.slotKey]
                                        baseUrl = remembered?.baseUrl?.ifBlank { preset.baseUrl } ?: preset.baseUrl
                                        apiKey = remembered?.apiKey.orEmpty()
                                        modelName = remembered?.model?.ifBlank { preset.defaultModel } ?: preset.defaultModel
                                        statusBanner = null
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                if (hasSavedKey) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(ext.success)
                                    )
                                }
                                Text(
                                    text = preset.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isCurrent) ext.accentCyan else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = {
                            baseUrl = it
                            syncDraftToSlot()
                        },
                        label = { Text("API 地址 (Base URL)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ext.accentCyan,
                            unfocusedBorderColor = ext.cardBorder,
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = {
                            apiKey = it
                            syncDraftToSlot()
                        },
                        label = { Text("API Key (本地 Ollama 可留空)") },
                        singleLine = true,
                        visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showApiKey = !showApiKey }) {
                                Icon(
                                    imageVector = if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = null
                                )
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ext.accentCyan,
                            unfocusedBorderColor = ext.cardBorder,
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = modelName,
                            onValueChange = {
                                modelName = it
                                syncDraftToSlot()
                            },
                            label = { Text("模型名称 (Model)") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ext.accentCyan,
                                unfocusedBorderColor = ext.cardBorder,
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )

                        // Fetch Models Online Button
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(ext.recessedSurface)
                                .border(1.dp, ext.cardBorder, RoundedCornerShape(10.dp))
                                .bouncyClickable(enabled = !fetchingModels) {
                                    fetchingModels = true
                                    statusBanner = null
                                    scope.launch {
                                        val cfg = AiConfig(baseUrl, apiKey, modelName)
                                        val res = AiLlmTranslator.fetchModels(cfg)
                                        fetchingModels = false
                                        res.onSuccess { list ->
                                            fetchedModels = list
                                            if (list.isNotEmpty()) {
                                                showModelPicker = true
                                            } else {
                                                statusBanner = false to "接口未返回可用模型列表，可手动填写模型名"
                                            }
                                        }.onFailure { err ->
                                            statusBanner = false to "拉取模型失败: ${err.message}"
                                        }
                                    }
                                }
                                .padding(horizontal = 11.dp, vertical = 13.dp)
                        ) {
                            if (fetchingModels) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                            } else {
                                Icon(Icons.Rounded.CloudDownload, null, tint = ext.accentCyan, modifier = Modifier.size(16.dp))
                            }
                            Text("拉取模型", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    if (statusBanner != null) {
                        val (ok, msg) = statusBanner!!
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background((if (ok) ext.success else ext.danger).copy(alpha = 0.14f))
                                .padding(10.dp)
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ok) ext.success else ext.danger
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Test Latency
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(ext.recessedSurface)
                                .border(1.dp, ext.cardBorder, RoundedCornerShape(10.dp))
                                .bouncyClickable(enabled = !testing) {
                                    testing = true
                                    statusBanner = null
                                    scope.launch {
                                        val cfg = AiConfig(baseUrl, apiKey, modelName)
                                        val res = AiLlmTranslator.testConnection(cfg)
                                        testing = false
                                        res.onSuccess { okRes ->
                                            statusBanner = true to "连接成功 · 延迟 ${okRes.latencyMs}ms · 回复: ${okRes.replyPreview}"
                                        }.onFailure { err ->
                                            statusBanner = false to "连接失败: ${err.message}"
                                        }
                                    }
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            if (testing) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                            } else {
                                Icon(Icons.Rounded.Speed, null, tint = ext.accentViolet, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                            }
                            Text("测试连通", style = MaterialTheme.typography.labelLarge)
                        }

                        // Save & Enable AI Engine
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(ext.accentCyan)
                                .bouncyClickable {
                                    syncDraftToSlot()
                                    val cfg = AiConfig(baseUrl.trim(), apiKey.trim(), modelName.trim())
                                    store.saveProviderProfiles(savedProfiles)
                                    store.saveAiConfig(cfg)
                                    store.engineType = TranslateEngineType.AI_LLM
                                    engineType = TranslateEngineType.AI_LLM
                                    statusBanner = true to "已保存并切换为 AI 大模型翻译 (${cfg.model})"
                                    Toast.makeText(ctx, "AI 配置已保存", Toast.LENGTH_SHORT).show()
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            Icon(Icons.Rounded.Save, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "保存并启用 AI",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }
            }
        }

        // 3. Appearance Mode
        item {
            HudPreferenceGroup(title = "界面视觉风格 (Clash HUD 双主题)") {
                val modes = listOf(
                    "auto" to "跟随系统深浅色",
                    "dark" to "深空赛博玻璃 HUD (Cyber Cyan)",
                    "light" to "冷银精密工业亮色 HUD",
                )
                for ((idx, m) in modes.withIndex()) {
                    val selected = darkMode == m.first
                    HudPreferenceRow(
                        icon = Icons.Rounded.DarkMode,
                        title = m.second,
                        showDivider = idx < modes.lastIndex,
                        onClick = {
                            darkMode = m.first
                            store.darkMode = m.first
                        },
                        trailing = { RadioDot(selected = selected) }
                    )
                }
            }
        }

        // 4. App Version & In-App Update
        item {
            val currentVer = remember(ctx) { appUpdater.currentVersion(ctx) }
            HudPreferenceGroup(title = "应用版本与更新") {
                HudPreferenceRow(
                    icon = Icons.Rounded.SystemUpdate,
                    title = "检查更新",
                    subtitle = "当前版本 v$currentVer · 从 GitHub Releases 检查并下载新版",
                    showDivider = false,
                    onClick = {
                        AppUpdater.findActivity(ctx)?.let { appUpdater.checkNow(it) }
                    }
                )
            }
        }
    }

    if (showModelPicker) {
        AlertDialog(
            onDismissRequest = { showModelPicker = false },
            title = { Text("选择在线可用模型 (${fetchedModels.size})") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (m in fetchedModels) {
                        val active = m == modelName
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) ext.accentCyan.copy(alpha = 0.16f) else Color.Transparent)
                                .clickable {
                                    modelName = m
                                    syncDraftToSlot()
                                    showModelPicker = false
                                }
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = m,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                color = if (active) ext.accentCyan else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            if (active) {
                                Icon(Icons.Rounded.CheckCircle, null, tint = ext.accentCyan, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showModelPicker = false }) { Text("关闭") }
            }
        )
    }
}
