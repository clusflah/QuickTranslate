package com.quicktranslate.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.KeyboardCommandKey
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quicktranslate.app.data.AppStore
import com.quicktranslate.app.notification.NotificationTranslateService
import com.quicktranslate.app.privilege.SystemPrivilegeManager
import com.quicktranslate.app.privilege.SystemPrivilegeSnapshot
import com.quicktranslate.app.ui.AiAndSettingsTabScreen
import com.quicktranslate.app.ui.PrivilegeHubTabScreen
import com.quicktranslate.app.ui.ShortcutsAndCaptureTabScreen
import com.quicktranslate.app.ui.WorkbenchTabScreen
import com.quicktranslate.app.ui.theme.HudBackground
import com.quicktranslate.app.ui.theme.LocalHudColors
import com.quicktranslate.app.ui.theme.QuickTranslateTheme
import com.quicktranslate.app.ui.theme.bouncyClickable
import com.quicktranslate.app.update.appUpdater
import com.quicktranslate.app.util.TvCompat

enum class MainNavTab(val label: String, val icon: ImageVector) {
    WORKBENCH("翻译台", Icons.Rounded.Translate),
    SHORTCUTS("快捷键与捕获", Icons.Rounded.KeyboardCommandKey),
    PRIVILEGES("权限中心", Icons.Rounded.AdminPanelSettings),
    AI_SETTINGS("引擎与AI", Icons.Rounded.AutoAwesome),
}

class MainActivity : ComponentActivity() {

    private var activeTab by mutableStateOf(MainNavTab.WORKBENCH)
    private var privSnap by mutableStateOf(SystemPrivilegeSnapshot())
    private var seedText by mutableStateOf("")
    private var unregisterShizuku: (() -> Unit)? = null

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        privSnap = SystemPrivilegeManager.inspect(this)
        if (granted) {
            AppStore.get(this).notificationBarEnabled = true
            NotificationTranslateService.startOrUpdate(this)
            Toast.makeText(this, "通知栏输入翻译已启动！", Toast.LENGTH_SHORT).show()
        } else {
            SystemPrivilegeManager.openNotificationSettings(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        seedText = intent?.getStringExtra(EXTRA_SEED_TEXT).orEmpty()
        privSnap = SystemPrivilegeManager.inspect(this)
        unregisterShizuku = SystemPrivilegeManager.registerBinderListeners {
            runOnUiThread {
                privSnap = SystemPrivilegeManager.inspect(this)
            }
        }

        // Auto-request POST_NOTIFICATIONS on first launch on Android 13+ so notification bar input works out-of-the-box
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !privSnap.notificationsEnabled) {
            runCatching {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else if (privSnap.notificationsEnabled && AppStore.get(this).notificationBarEnabled) {
            NotificationTranslateService.startOrUpdate(this)
        }

        setContent {
            QuickTranslateTheme {
                HudBackground {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        // Top App Header
                        TopHeaderBar(
                            activeTab = activeTab,
                            privSnap = privSnap,
                        )

                        // Main Screen Content
                        Box(modifier = Modifier.weight(1f)) {
                            when (activeTab) {
                                MainNavTab.WORKBENCH -> WorkbenchTabScreen(
                                    privSnap = privSnap,
                                    initialSeedText = seedText,
                                    onConsumeSeedText = { seedText = "" },
                                    onJumpToPrivileges = { activeTab = MainNavTab.PRIVILEGES },
                                    onRequestNotificationPerm = ::requestNotificationPermissionSmart,
                                )

                                MainNavTab.SHORTCUTS -> ShortcutsAndCaptureTabScreen()

                                MainNavTab.PRIVILEGES -> PrivilegeHubTabScreen(
                                    privSnap = privSnap,
                                    onRefreshPriv = { privSnap = SystemPrivilegeManager.inspect(this@MainActivity) },
                                    onRequestNotificationPerm = ::requestNotificationPermissionSmart,
                                )

                                MainNavTab.AI_SETTINGS -> AiAndSettingsTabScreen()
                            }
                        }

                        // Bottom HUD Navigation Bar
                        BottomHudNavBar(
                            activeTab = activeTab,
                            privBadgeWarn = !privSnap.accessibilityConnected,
                            onSelectTab = { activeTab = it },
                        )
                    }
                }
            }
        }
        // 有新版本时提示（每 20 小时最多自动检查一次）
        appUpdater.autoCheck(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val incoming = intent.getStringExtra(EXTRA_SEED_TEXT).orEmpty()
        if (incoming.isNotBlank()) {
            seedText = incoming
            activeTab = MainNavTab.WORKBENCH
        }
    }

    override fun onResume() {
        super.onResume()
        privSnap = SystemPrivilegeManager.inspect(this)
    }

    override fun onDestroy() {
        unregisterShizuku?.invoke()
        unregisterShizuku = null
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (TvCompat.isDpadNavigationEvent(event)) {
            TvCompat.dpadSessionActive = true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun requestNotificationPermissionSmart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            SystemPrivilegeManager.openNotificationSettings(this)
        }
    }

    companion object {
        const val EXTRA_SEED_TEXT = "extra_seed_text"
    }
}

@Composable
private fun TopHeaderBar(
    activeTab: MainNavTab,
    privSnap: SystemPrivilegeSnapshot,
) {
    val ext = LocalHudColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        Column {
            Text(
                text = "极速译 HUD",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                text = activeTab.label,
                style = MaterialTheme.typography.labelSmall,
                color = ext.accentCyan,
            )
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(ext.cardSurface)
                .border(1.dp, ext.cardBorder, RoundedCornerShape(20.dp))
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Text(
                text = if (privSnap.accessibilityConnected) "● 快捷键已激活" else "○ 待开启无障碍",
                style = MaterialTheme.typography.labelSmall,
                color = if (privSnap.accessibilityConnected) ext.success else ext.warning,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun BottomHudNavBar(
    activeTab: MainNavTab,
    privBadgeWarn: Boolean,
    onSelectTab: (MainNavTab) -> Unit,
) {
    val ext = LocalHudColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(ext.cardSurfaceElevated)
            .border(1.dp, ext.cardBorder, RoundedCornerShape(18.dp))
            .padding(vertical = 6.dp, horizontal = 4.dp)
    ) {
        for (tab in MainNavTab.entries) {
            val selected = activeTab == tab
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) ext.accentCyan.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
                    .bouncyClickable { onSelectTab(tab) }
                    .padding(vertical = 6.dp)
            ) {
                Box {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = if (selected) ext.accentCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    if (tab == MainNavTab.PRIVILEGES && privBadgeWarn) {
                        Spacer(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(7.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(ext.warning)
                        )
                    }
                }
                Text(
                    text = tab.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) ext.accentCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
