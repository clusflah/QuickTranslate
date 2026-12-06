package com.quicktranslate.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.KeyboardCommandKey
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.getSystemService
import com.quicktranslate.app.data.AppStore
import com.quicktranslate.app.model.CaptureMode
import com.quicktranslate.app.model.HotkeyAction
import com.quicktranslate.app.model.OverlayDisplayMode
import com.quicktranslate.app.model.SupportedLanguages
import com.quicktranslate.app.model.TranslateEngineType
import com.quicktranslate.app.model.TranslationResult
import com.quicktranslate.app.notification.NotificationTranslateService
import com.quicktranslate.app.overlay.TranslateOverlayService
import com.quicktranslate.app.privilege.SystemPrivilegeManager
import com.quicktranslate.app.privilege.SystemPrivilegeSnapshot
import com.quicktranslate.app.service.TranslateAccessibilityService
import com.quicktranslate.app.translate.TranslationRepository
import com.quicktranslate.app.ui.theme.HudGlassCard
import com.quicktranslate.app.ui.theme.HudPreferenceGroup
import com.quicktranslate.app.ui.theme.HudPreferenceRow
import com.quicktranslate.app.ui.theme.HudSwitch
import com.quicktranslate.app.ui.theme.LocalHudColors
import com.quicktranslate.app.ui.theme.bouncyClickable
import com.quicktranslate.app.util.TvCompat
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkbenchTabScreen(
    privSnap: SystemPrivilegeSnapshot,
    initialSeedText: String,
    onConsumeSeedText: () -> Unit,
    onJumpToPrivileges: () -> Unit,
    onRequestNotificationPerm: () -> Unit,
) {
    val ctx = LocalContext.current
    val ext = LocalHudColors.current
    val store = remember(ctx) { AppStore.get(ctx) }
    val cfgVer by store.configVersion.collectAsState()
    val history by store.historyFlow.collectAsState()
    val scope = rememberCoroutineScope()

    var sourceLang by remember(cfgVer) { mutableStateOf(store.sourceLang) }
    var targetLang by remember(cfgVer) { mutableStateOf(store.targetLang) }
    var engineType by remember(cfgVer) { mutableStateOf(store.engineType) }
    var smartSwap by remember(cfgVer) { mutableStateOf(store.smartChineseSwapEn) }

    var inputText by remember { mutableStateOf("") }
    var translating by remember { mutableStateOf(false) }
    var currentResult by remember { mutableStateOf<TranslationResult?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showLangDialogForSource by remember { mutableStateOf<Boolean?>(null) }

    if (initialSeedText.isNotBlank() && inputText != initialSeedText) {
        inputText = initialSeedText
        onConsumeSeedText()
    }

    fun runTranslate() {
        val trimmed = inputText.trim()
        if (trimmed.isEmpty()) {
            errorMsg = "请输入或粘贴要翻译的内容"
            return
        }
        translating = true
        errorMsg = null
        scope.launch {
            val res = TranslationRepository.translateInput(ctx, trimmed, recordToHistory = true)
            translating = false
            res.onSuccess { currentResult = it }
                .onFailure { errorMsg = it.message ?: "翻译失败" }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Live System Readiness & Quick Launch Card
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
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(if (privSnap.accessibilityConnected) ext.success else ext.warning)
                            )
                            Text(
                                text = if (privSnap.accessibilityConnected) {
                                    "无障碍快捷键与双模捕获引擎已就绪"
                                } else {
                                    "无障碍未激活 (${privSnap.coreReadyCount}/4 项权限就绪)"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        if (!privSnap.accessibilityConnected) {
                            Text(
                                text = "去一键授权 >",
                                style = MaterialTheme.typography.labelMedium,
                                color = ext.accentCyan,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { onJumpToPrivileges() }
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Launch Floating HUD Button
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(ext.accentCyan)
                                .bouncyClickable {
                                    if (SystemPrivilegeManager.canDrawTranslateOverlay(ctx)) {
                                        TranslateOverlayService.launchOrShow(ctx)
                                        Toast.makeText(ctx, "悬浮窗已弹出，可切到任意应用捕获页面", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(ctx, "请先开启无障碍或悬浮窗权限", Toast.LENGTH_SHORT).show()
                                        onJumpToPrivileges()
                                    }
                                }
                                .padding(vertical = 10.dp, horizontal = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PictureInPictureAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "弹出翻译悬浮窗",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }

                        // Enable / Refresh Notification Bar Quick Input Translate
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(ext.recessedSurface)
                                .border(1.dp, ext.cardBorder, RoundedCornerShape(11.dp))
                                .bouncyClickable {
                                    if (!privSnap.notificationsEnabled) {
                                        onRequestNotificationPerm()
                                    } else {
                                        store.notificationBarEnabled = true
                                        NotificationTranslateService.startOrUpdate(ctx)
                                        Toast.makeText(ctx, "通知栏输入翻译已开启，下拉通知栏即可打字秒译", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .padding(vertical = 10.dp, horizontal = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = ext.accentViolet,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (privSnap.notificationsEnabled) "刷新通知栏翻译" else "开启通知栏翻译",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        // 2. Main In-App Translator Card
        item {
            HudGlassCard(cornerRadius = 16.dp, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Language & Engine Selector Row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(ext.recessedSurface)
                                .border(1.dp, ext.cardBorder, RoundedCornerShape(9.dp))
                                .clickable { showLangDialogForSource = true }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = SupportedLanguages.shortOf(sourceLang),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = "交换语种",
                            tint = ext.accentCyan,
                            modifier = Modifier
                                .size(22.dp)
                                .clickable {
                                    if (sourceLang != "auto") {
                                        val tmp = sourceLang
                                        sourceLang = targetLang
                                        targetLang = tmp
                                        store.sourceLang = sourceLang
                                        store.targetLang = targetLang
                                    } else {
                                        targetLang = if (targetLang.startsWith("zh")) "en" else "zh-CN"
                                        store.targetLang = targetLang
                                    }
                                }
                        )

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(ext.accentCyan.copy(alpha = 0.16f))
                                .border(1.dp, ext.accentCyan.copy(alpha = 0.6f), RoundedCornerShape(9.dp))
                                .clickable { showLangDialogForSource = false }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = SupportedLanguages.shortOf(targetLang),
                                style = MaterialTheme.typography.labelMedium,
                                color = ext.accentCyan,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Spacer(Modifier.weight(1f))

                        // Engine Switch Chip
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(ext.recessedSurface)
                                .border(1.dp, ext.cardBorder, RoundedCornerShape(9.dp))
                                .bouncyClickable {
                                    val next = if (engineType == TranslateEngineType.FREE_WEB) {
                                        TranslateEngineType.AI_LLM
                                    } else {
                                        TranslateEngineType.FREE_WEB
                                    }
                                    engineType = next
                                    store.engineType = next
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (engineType == TranslateEngineType.AI_LLM) "⚡ AI 大模型" else "🌐 免配置极速",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (engineType == TranslateEngineType.AI_LLM) ext.accentViolet else ext.accentCyan,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = {
                            Text(
                                "输入或粘贴任意外语/中文段落（开启智能互译后输入中文自动译为英文）...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        minLines = 3,
                        maxLines = 7,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { runTranslate() }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ext.accentCyan,
                            unfocusedBorderColor = ext.cardBorder,
                            focusedContainerColor = ext.recessedSurface,
                            unfocusedContainerColor = ext.recessedSurface,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(ext.recessedSurface)
                                .border(1.dp, ext.cardBorder, RoundedCornerShape(9.dp))
                                .bouncyClickable {
                                    val clip = ctx.getSystemService<ClipboardManager>()
                                        ?.primaryClip
                                        ?.takeIf { it.itemCount > 0 }
                                        ?.getItemAt(0)
                                        ?.coerceToText(ctx)
                                        ?.toString()
                                        ?.trim()
                                        .orEmpty()
                                    if (clip.isNotBlank()) {
                                        inputText = clip
                                        runTranslate()
                                    } else {
                                        Toast.makeText(ctx, "剪贴板暂无文字", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .padding(horizontal = 11.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Rounded.ContentPaste, null, tint = ext.accentCyan, modifier = Modifier.size(15.dp))
                            Text("粘贴并译", style = MaterialTheme.typography.labelMedium)
                        }

                        if (inputText.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(ext.recessedSurface)
                                    .border(1.dp, ext.cardBorder, RoundedCornerShape(9.dp))
                                    .clickable {
                                        inputText = ""
                                        currentResult = null
                                        errorMsg = null
                                    }
                                    .padding(horizontal = 11.dp, vertical = 8.dp)
                            ) {
                                Text("清空", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        Spacer(Modifier.weight(1f))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(ext.accentCyan)
                                .bouncyClickable(enabled = !translating) { runTranslate() }
                                .padding(horizontal = 18.dp, vertical = 9.dp)
                        ) {
                            if (translating) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                            } else {
                                Icon(Icons.Rounded.Translate, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                            }
                            Text(
                                text = if (translating) "翻译中..." else "立即翻译",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }

                    // Smart Chinese<->English Toggle
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp)
                    ) {
                        Text(
                            text = "中文自动互译英文（源语言为“自动”且目标为中文时）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        HudSwitch(
                            checked = smartSwap,
                            onCheckedChange = {
                                smartSwap = it
                                store.smartChineseSwapEn = it
                            }
                        )
                    }

                    if (!errorMsg.isNullOrBlank()) {
                        Text(
                            text = errorMsg!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.danger
                        )
                    }

                    val res = currentResult
                    if (res != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(ext.recessedSurface)
                                .border(1.dp, ext.accentCyan.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                .clickable {
                                    copyText(ctx, res.translatedText)
                                }
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "${res.providerName} · 目标 ${SupportedLanguages.shortOf(res.targetLang)} · ${res.elapsedMs}ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, null, tint = ext.accentCyan, modifier = Modifier.size(14.dp))
                                    Text("点击复制", style = MaterialTheme.typography.labelSmall, color = ext.accentCyan)
                                }
                            }
                            Text(
                                text = res.translatedText,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

        // 3. Recent Translation History
        if (history.isNotEmpty()) {
            item {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                ) {
                    Text(
                        text = "最近翻译记录 (${history.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = ext.accentCyan,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.clickable { store.clearHistory() }
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                        Text("清空记录", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            items(history.take(15), key = { it.id }) { item ->
                HudGlassCard(
                    cornerRadius = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { copyText(ctx, item.translated) }
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = item.original,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = item.provider,
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.accentCyan
                            )
                        }
                        Text(
                            text = item.translated,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    if (showLangDialogForSource != null) {
        val isSource = showLangDialogForSource == true
        val options = if (isSource) SupportedLanguages.SOURCE_LIST else SupportedLanguages.TARGET_LIST
        AlertDialog(
            onDismissRequest = { showLangDialogForSource = null },
            title = { Text(if (isSource) "选择源语言" else "选择目标语言") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (opt in options) {
                        val selected = if (isSource) sourceLang == opt.code else targetLang == opt.code
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) ext.accentCyan.copy(alpha = 0.16f) else Color.Transparent)
                                .clickable {
                                    if (isSource) {
                                        sourceLang = opt.code
                                        store.sourceLang = opt.code
                                    } else {
                                        targetLang = opt.code
                                        store.targetLang = opt.code
                                        if (store.notificationBarEnabled) {
                                            NotificationTranslateService.refreshPostedNotification(ctx)
                                        }
                                    }
                                    showLangDialogForSource = null
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = opt.displayName,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) ext.accentCyan else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLangDialogForSource = null }) {
                    Text("关闭")
                }
            }
        )
    }
}

@Composable
fun ShortcutsAndCaptureTabScreen() {
    val ctx = LocalContext.current
    val ext = LocalHudColors.current
    val store = remember(ctx) { AppStore.get(ctx) }
    val cfgVer by store.configVersion.collectAsState()

    var phoneEnabled by remember(cfgVer) { mutableStateOf(store.phoneVolumeShortcutEnabled) }
    var phoneMode by remember(cfgVer) { mutableStateOf(store.phoneVolumeTriggerMode) }
    var hotkeyAction by remember(cfgVer) { mutableStateOf(store.hotkeyAction) }
    var captureMode by remember(cfgVer) { mutableStateOf(store.captureMode) }
    var displayMode by remember(cfgVer) { mutableStateOf(store.overlayDisplayMode) }
    var notifEnabled by remember(cfgVer) { mutableStateOf(store.notificationBarEnabled) }
    var notifBoot by remember(cfgVer) { mutableStateOf(store.startNotificationOnBoot) }
    var preferA11yOverlay by remember(cfgVer) { mutableStateOf(store.preferAccessibilityOverlay) }
    var closeToMini by remember(cfgVer) { mutableStateOf(store.closeToMiniBall) }

    var tvEnabled by remember(cfgVer) { mutableStateOf(store.tvShortcutEnabled) }
    var tvPreset by remember(cfgVer) { mutableStateOf(store.tvShortcutPreset) }
    var tvCustomKey by remember(cfgVer) { mutableIntStateOf(store.tvShortcutCustomKeyCode) }
    var showKeyRecorder by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Phone Volume Key Shortcut (Zero Volume Drift)
        item {
            HudPreferenceGroup(title = "手机物理快捷键（零音量漂移 · 需开启无障碍）") {
                HudPreferenceRow(
                    icon = Icons.AutoMirrored.Rounded.VolumeDown,
                    title = "启用手机音量键全局呼出",
                    subtitle = "拦截动作不会造成系统音量乱跳，单击与按住连调保持原厂手感",
                    showDivider = true,
                    trailing = {
                        HudSwitch(
                            checked = phoneEnabled,
                            onCheckedChange = {
                                phoneEnabled = it
                                store.phoneVolumeShortcutEnabled = it
                                TranslateAccessibilityService.refreshConfigCache(ctx)
                            }
                        )
                    }
                )

                val phoneModes = listOf(
                    "vol_up_long" to "长按「音量加」(推荐 · 不升音量，与 Clash 双击音量减不冲突)",
                    "vol_down_double" to "双击「音量减」(不降音量 · 若 Clash 已占用请改用上方)",
                    "vol_chord" to "同时按下「音量加 + 音量减」",
                )
                for ((idx, pair) in phoneModes.withIndex()) {
                    val selected = phoneMode == pair.first
                    HudPreferenceRow(
                        icon = Icons.Rounded.KeyboardCommandKey,
                        title = pair.second,
                        iconTint = if (selected) ext.accentCyan else MaterialTheme.colorScheme.outline,
                        showDivider = idx < phoneModes.lastIndex,
                        onClick = {
                            phoneMode = pair.first
                            store.phoneVolumeTriggerMode = pair.first
                            TranslateAccessibilityService.refreshConfigCache(ctx)
                        },
                        trailing = {
                            RadioDot(selected = selected)
                        }
                    )
                }
            }
        }

        // 2. Shortcut Action Behavior
        item {
            HudPreferenceGroup(title = "按下快捷键时的执行动作") {
                for ((idx, act) in HotkeyAction.entries.withIndex()) {
                    val selected = hotkeyAction == act
                    HudPreferenceRow(
                        icon = Icons.Rounded.Bolt,
                        title = act.label,
                        subtitle = if (act == HotkeyAction.TOGGLE_HUD) {
                            "先弹出悬浮窗，可自由选择捕获页面或打字输入翻译"
                        } else {
                            "按下快捷键瞬间直接提取当前屏幕并展示译文（再按一次关闭）"
                        },
                        showDivider = idx < HotkeyAction.entries.lastIndex,
                        onClick = {
                            hotkeyAction = act
                            store.hotkeyAction = act
                            TranslateAccessibilityService.refreshConfigCache(ctx)
                        },
                        trailing = { RadioDot(selected = selected) }
                    )
                }
            }
        }

        // 3. Dual-Mode Screen Capture & Display Mode
        item {
            HudPreferenceGroup(title = "页面捕获方式与结果展示形态") {
                for (mode in CaptureMode.entries) {
                    val selected = captureMode == mode
                    HudPreferenceRow(
                        icon = Icons.Rounded.DocumentScanner,
                        title = mode.label,
                        subtitle = mode.shortDesc,
                        showDivider = true,
                        onClick = {
                            captureMode = mode
                            store.captureMode = mode
                        },
                        trailing = { RadioDot(selected = selected) }
                    )
                }

                for ((idx, dm) in OverlayDisplayMode.entries.withIndex()) {
                    val selected = displayMode == dm
                    HudPreferenceRow(
                        icon = Icons.Rounded.Layers,
                        title = "默认展示：${dm.label}",
                        subtitle = if (dm == OverlayDisplayMode.HUD_PANEL) {
                            "在悬浮窗卡片列表内上下对照原文与译文，不遮挡原界面交互"
                        } else {
                            "捕获后直接将译文气泡精准贴在屏幕原文坐标上（适合漫画/游戏/外文界面）"
                        },
                        showDivider = idx < OverlayDisplayMode.entries.lastIndex,
                        onClick = {
                            displayMode = dm
                            store.overlayDisplayMode = dm
                        },
                        trailing = { RadioDot(selected = selected) }
                    )
                }
            }
        }

        // 4. Notification Bar Input Translate & Overlay Advanced Options
        item {
            HudPreferenceGroup(title = "通知栏直接输入翻译与悬浮层增强") {
                HudPreferenceRow(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "常驻通知栏输入翻译",
                    subtitle = "下拉通知栏点击「输入翻译」即可原地打字秒译，无需切出游戏或视频",
                    showDivider = true,
                    trailing = {
                        HudSwitch(
                            checked = notifEnabled,
                            onCheckedChange = {
                                notifEnabled = it
                                store.notificationBarEnabled = it
                                if (it) {
                                    NotificationTranslateService.startOrUpdate(ctx)
                                } else {
                                    NotificationTranslateService.stop(ctx)
                                }
                            }
                        )
                    }
                )

                HudPreferenceRow(
                    icon = Icons.Rounded.PowerSettingsNew,
                    title = "开机自动挂载通知栏翻译",
                    subtitle = "重启手机后自动恢复常驻通知栏快捷翻译入口",
                    showDivider = true,
                    trailing = {
                        HudSwitch(
                            checked = notifBoot,
                            onCheckedChange = {
                                notifBoot = it
                                store.startNotificationOnBoot = it
                            }
                        )
                    }
                )

                HudPreferenceRow(
                    icon = Icons.Rounded.Security,
                    title = "优先使用无障碍原生悬浮层 (Clash 同款)",
                    subtitle = "使用 TYPE_ACCESSIBILITY_OVERLAY，免悬浮窗权限且彻底规避国产系统后台服务拦截",
                    showDivider = true,
                    trailing = {
                        HudSwitch(
                            checked = preferA11yOverlay,
                            onCheckedChange = {
                                preferA11yOverlay = it
                                store.preferAccessibilityOverlay = it
                            }
                        )
                    }
                )

                HudPreferenceRow(
                    icon = Icons.Rounded.PictureInPictureAlt,
                    title = "按返回/快捷键关闭时缩小为悬浮球",
                    subtitle = "保留屏幕边缘迷你「捕获译」胶囊，随时一点即译",
                    trailing = {
                        HudSwitch(
                            checked = closeToMini,
                            onCheckedChange = {
                                closeToMini = it
                                store.closeToMiniBall = it
                            }
                        )
                    }
                )
            }
        }

        // 5. TV Remote / Gamepad Shortcut Compatibility
        item {
            HudPreferenceGroup(title = "Android TV 遥控器 / 外接键盘快捷键") {
                HudPreferenceRow(
                    icon = Icons.Rounded.SettingsRemote,
                    title = "启用遥控器一键呼出",
                    subtitle = "兼容电视盒子与外接蓝牙遥控器",
                    showDivider = true,
                    trailing = {
                        HudSwitch(
                            checked = tvEnabled,
                            onCheckedChange = {
                                tvEnabled = it
                                store.tvShortcutEnabled = it
                                TranslateAccessibilityService.refreshConfigCache(ctx)
                            }
                        )
                    }
                )

                val tvPresets = listOf(
                    "double_menu" to "双击「菜单键 MENU」",
                    "long_menu" to "长按「菜单键 MENU」",
                    "prog_red" to "遥控器「红键 PROG_RED」",
                    "prog_blue" to "遥控器「蓝键 PROG_BLUE」",
                    "info" to "遥控器「信息/指南键 INFO」",
                    "custom" to "自定义按键录制 (${TvCompat.keyCodeDisplayName(tvCustomKey)})",
                )
                for ((idx, p) in tvPresets.withIndex()) {
                    val selected = tvPreset == p.first
                    HudPreferenceRow(
                        icon = Icons.Rounded.SettingsRemote,
                        title = p.second,
                        showDivider = idx < tvPresets.lastIndex,
                        onClick = {
                            if (p.first == "custom") {
                                showKeyRecorder = true
                            } else {
                                tvPreset = p.first
                                store.tvShortcutPreset = p.first
                                TranslateAccessibilityService.refreshConfigCache(ctx)
                            }
                        },
                        trailing = { RadioDot(selected = selected) }
                    )
                }
            }
        }
    }

    if (showKeyRecorder) {
        RemoteKeyRecorderDialog(
            onCaptured = { code ->
                tvCustomKey = code
                tvPreset = "custom"
                store.tvShortcutCustomKeyCode = code
                store.tvShortcutPreset = "custom"
                TranslateAccessibilityService.refreshConfigCache(ctx)
                showKeyRecorder = false
            },
            onDismiss = { showKeyRecorder = false }
        )
    }
}

@Composable
private fun RemoteKeyRecorderDialog(
    onCaptured: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    DisposableEffect(Unit) {
        TranslateAccessibilityService.remoteKeyCaptureListener = { keyCode ->
            onCaptured(keyCode)
            true
        }
        onDispose {
            TranslateAccessibilityService.remoteKeyCaptureListener = null
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("录制自定义快捷键") },
        text = {
            Text(
                if (TranslateAccessibilityService.isConnected) {
                    "请现在按下遥控器或外接键盘上的目标功能键（方向键、确认键、返回键与电源键除外）..."
                } else {
                    "请先在「权限中心」开启无障碍服务后再录制按键。"
                }
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun RadioDot(selected: Boolean) {
    val ext = LocalHudColors.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(20.dp)
            .clip(CircleShape)
            .border(1.5.dp, if (selected) ext.accentCyan else ext.cardBorder, CircleShape)
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(ext.accentCyan)
            )
        }
    }
}

internal fun copyText(context: Context, text: String) {
    if (text.isBlank()) return
    context.getSystemService<ClipboardManager>()
        ?.setPrimaryClip(ClipData.newPlainText("QuickTranslate", text))
    Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
}
