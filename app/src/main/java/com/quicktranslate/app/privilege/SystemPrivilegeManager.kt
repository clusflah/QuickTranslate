package com.quicktranslate.app.privilege

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import com.quicktranslate.app.data.AppStore
import com.quicktranslate.app.service.TranslateAccessibilityService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class SystemPrivilegeSnapshot(
    val accessibilityEnabled: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val overlayGranted: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val batteryWhitelisted: Boolean = false,
    val hasWriteSecureSettings: Boolean = false,
    val hasReadLogs: Boolean = false,
    val hasDump: Boolean = false,
    val shizukuInstalled: Boolean = false,
    val shizukuRunning: Boolean = false,
    val shizukuGranted: Boolean = false,
) {
    /**
     * Floating HUD can draw if EITHER Accessibility Service is live (TYPE_ACCESSIBILITY_OVERLAY)
     * OR SYSTEM_ALERT_WINDOW is granted!
     */
    val canShowFloatingWindow: Boolean
        get() = accessibilityConnected || overlayGranted

    val canSelfEnableAccessibility: Boolean
        get() = hasWriteSecureSettings || shizukuGranted

    val coreReadyCount: Int
        get() = listOf(
            accessibilityEnabled || accessibilityConnected,
            canShowFloatingWindow,
            notificationsEnabled,
            batteryWhitelisted,
        ).count { it }
}

/**
 * Privilege inspection & 1-tap Shizuku / ADB permanent grant engine modeled directly after cmfa-tv.
 */
object SystemPrivilegeManager {

    private const val SHIZUKU_PKG = "moe.shizuku.privileged.api"
    private const val SHIZUKU_REQ_CODE = 19209

    fun canDrawTranslateOverlay(context: Context): Boolean {
        val store = AppStore.get(context)
        if (TranslateAccessibilityService.isConnected &&
            (store.preferAccessibilityOverlay || !Settings.canDrawOverlays(context))
        ) {
            return true
        }
        return Settings.canDrawOverlays(context)
    }

    fun inspect(context: Context): SystemPrivilegeSnapshot {
        val cr = context.contentResolver
        val expectedComponent = ComponentName(context, TranslateAccessibilityService::class.java).flattenToString()
        val expectedShort = ComponentName(context, TranslateAccessibilityService::class.java).flattenToShortString()
        val enabledA11y = runCatching {
            Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        }.getOrDefault("")
        val a11yOn = enabledA11y.split(':').any {
            it.equals(expectedComponent, ignoreCase = true) || it.equals(expectedShort, ignoreCase = true)
        }
        val a11yLive = TranslateAccessibilityService.isConnected

        val overlayOk = Settings.canDrawOverlays(context)

        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED &&
                NotificationManagerCompat.from(context).areNotificationsEnabled()
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }

        val pm = context.getSystemService<PowerManager>()
        val batteryOk = runCatching {
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        }.getOrDefault(false)

        val hasWrite = ContextCompat.checkSelfPermission(
            context, Manifest.permission.WRITE_SECURE_SETTINGS
        ) == PackageManager.PERMISSION_GRANTED
        val hasLogs = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_LOGS
        ) == PackageManager.PERMISSION_GRANTED
        val hasDump = ContextCompat.checkSelfPermission(
            context, Manifest.permission.DUMP
        ) == PackageManager.PERMISSION_GRANTED

        val szInstalled = runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_PKG, 0) != null
        }.getOrDefault(false)
        val szRunning = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val szGranted = szRunning && runCatching {
            !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

        return SystemPrivilegeSnapshot(
            accessibilityEnabled = a11yOn,
            accessibilityConnected = a11yLive,
            overlayGranted = overlayOk,
            notificationsEnabled = notifOk,
            batteryWhitelisted = batteryOk,
            hasWriteSecureSettings = hasWrite,
            hasReadLogs = hasLogs,
            hasDump = hasDump,
            shizukuInstalled = szInstalled,
            shizukuRunning = szRunning,
            shizukuGranted = szGranted,
        )
    }

    fun registerBinderListeners(onChanged: () -> Unit): () -> Unit {
        val received = Shizuku.OnBinderReceivedListener { onChanged() }
        val dead = Shizuku.OnBinderDeadListener { onChanged() }
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(received)
            Shizuku.addBinderDeadListener(dead)
        }
        return {
            runCatching {
                Shizuku.removeBinderReceivedListener(received)
                Shizuku.removeBinderDeadListener(dead)
            }
        }
    }

    fun openShizukuApp(context: Context): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PKG)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return false
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    fun openAccessibilitySettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun openOverlaySettings(context: Context) {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun requestIgnoreBatteryOptimizations(context: Context) {
        runCatching {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun openNotificationSettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    /**
     * 1-tap Shizuku authorization + permanent grant of WRITE_SECURE_SETTINGS, overlay appops,
     * POST_NOTIFICATIONS, battery optimization whitelist, AND auto-enabling Accessibility Service!
     */
    suspend fun requestShizukuAndGrantAll(context: Context): Result<SystemPrivilegeSnapshot> =
        withContext(Dispatchers.IO) {
            runCatching {
                check(runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
                    "Shizuku 服务未运行，请先启动 Shizuku"
                }
                check(!Shizuku.isPreV11()) {
                    "Shizuku 版本过旧 (< v11)"
                }

                if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                    val granted = withTimeoutOrNull(45_000L) {
                        awaitShizukuPermission()
                    } ?: false
                    check(granted) { "Shizuku 授权已取消或被拒绝" }
                }

                val pkg = context.packageName
                val perms = buildList {
                    add(Manifest.permission.WRITE_SECURE_SETTINGS)
                    add(Manifest.permission.READ_LOGS)
                    add(Manifest.permission.DUMP)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                for (perm in perms) {
                    runCatching {
                        execShizukuProcess(arrayOf("pm", "grant", pkg, perm), timeoutSec = 5L)
                    }
                }
                runCatching {
                    execShizukuProcess(arrayOf("appops", "set", pkg, "SYSTEM_ALERT_WINDOW", "allow"), timeoutSec = 5L)
                }
                runCatching {
                    execShizukuProcess(arrayOf("dumpsys", "deviceidle", "whitelist", "+$pkg"), timeoutSec = 5L)
                }

                // Also directly activate our Accessibility Service!
                runCatching {
                    enableAccessibilityServiceDirectly(context).getOrThrow()
                }

                inspect(context)
            }
        }

    /**
     * Enables TranslateAccessibilityService directly via WRITE_SECURE_SETTINGS or Shizuku
     * (exact mechanism from cmfa-tv so TV boxes & OEM phones that hide Accessibility settings work in 1 tap).
     */
    suspend fun enableAccessibilityServiceDirectly(context: Context): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val comp = ComponentName(context, TranslateAccessibilityService::class.java).flattenToString()
                val cr = context.contentResolver
                val current = runCatching {
                    Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
                }.getOrDefault("")
                val items = current.split(':').filter { it.isNotBlank() }.toMutableList()
                if (items.none { it.equals(comp, ignoreCase = true) }) {
                    items.add(comp)
                }
                val joined = items.joinToString(":")

                if (ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.WRITE_SECURE_SETTINGS
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, joined)
                    Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                } else if (isShizukuReady()) {
                    execShizukuProcess(arrayOf("settings", "put", "secure", "enabled_accessibility_services", joined), 5L)
                    execShizukuProcess(arrayOf("settings", "put", "secure", "accessibility_enabled", "1"), 5L)
                } else {
                    error("缺少 WRITE_SECURE_SETTINGS 权限，请先通过 Shizuku 或 ADB 授权")
                }
                Unit
            }
        }

    fun buildSingleShellGrantLine(context: Context): String {
        val pkg = context.packageName
        val comp = ComponentName(context, TranslateAccessibilityService::class.java).flattenToString()
        return "pm grant $pkg android.permission.WRITE_SECURE_SETTINGS; " +
            "pm grant $pkg android.permission.POST_NOTIFICATIONS 2>/dev/null; " +
            "appops set $pkg SYSTEM_ALERT_WINDOW allow; " +
            "dumpsys deviceidle whitelist +$pkg; " +
            "CUR=\$(settings get secure enabled_accessibility_services); " +
            "case \":\$CUR:\" in *\":$comp:\"* ) ;; * ) " +
            "if [ -z \"\$CUR\" ] || [ \"\$CUR\" = \"null\" ]; then settings put secure enabled_accessibility_services \"$comp\"; " +
            "else settings put secure enabled_accessibility_services \"\$CUR:$comp\"; fi;; esac; " +
            "settings put secure accessibility_enabled 1"
    }

    fun buildAdbGuideCommands(context: Context): String {
        val lanIp = findLanIpv4() ?: "<设备局域网IP>"
        val shellCmd = buildSingleShellGrantLine(context)
        return buildString {
            appendLine("# 方式 A：电脑 USB / 无线 ADB 一键永久固化全部权限（重启不掉）")
            appendLine("adb connect $lanIp:5555")
            appendLine("adb shell \"$shellCmd\"")
            appendLine()
            appendLine("# 方式 B：手机黑阈 / Shizuku 终端 / 甲壳虫 ADB 直接执行 Shell：")
            append(shellCmd)
        }
    }

    private fun findLanIpv4(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val name = nif.name.lowercase()
                if (name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("dummy")) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        return addr.hostAddress
                    }
                }
            }
            null
        }.getOrNull()
    }

    private fun isShizukuReady(): Boolean {
        return runCatching {
            Shizuku.pingBinder() && !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    private suspend fun awaitShizukuPermission(): Boolean = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val listener = object : Shizuku.OnRequestPermissionResultListener {
                override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                    if (requestCode == SHIZUKU_REQ_CODE) {
                        Shizuku.removeRequestPermissionResultListener(this)
                        if (cont.isActive) {
                            cont.resume(grantResult == PackageManager.PERMISSION_GRANTED)
                        }
                    }
                }
            }
            Shizuku.addRequestPermissionResultListener(listener)
            cont.invokeOnCancellation {
                runCatching { Shizuku.removeRequestPermissionResultListener(listener) }
            }
            runCatching {
                Shizuku.requestPermission(SHIZUKU_REQ_CODE)
            }.onFailure {
                Shizuku.removeRequestPermissionResultListener(listener)
                if (cont.isActive) cont.resume(false)
            }
        }
    }

    private fun execShizukuProcess(cmd: Array<String>, timeoutSec: Long): String {
        val newProcMethod = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java,
        ).apply { isAccessible = true }

        val proc = newProcMethod.invoke(null, cmd, null, null) as Process
        return try {
            val errThread = Thread {
                runCatching { proc.errorStream.bufferedReader().use { it.readText() } }
            }.apply { isDaemon = true; start() }
            val out = proc.inputStream.bufferedReader().use { it.readText() }
            proc.waitFor(timeoutSec, TimeUnit.SECONDS)
            runCatching { errThread.join(300L) }
            out
        } finally {
            runCatching { proc.destroy() }
        }
    }
}
