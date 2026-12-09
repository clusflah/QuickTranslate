# 极速译 HUD (QuickTranslate)

轻量、无广告、支持 **快捷键全局呼出悬浮窗**、**双模一键屏幕捕获翻译（无障碍节点 + 静默截屏离线 OCR）**、**原位气泡贴字 / 面板对照切换** 以及 **常驻通知栏原地打字翻译** 的 Android 翻译工具。权限架构与 HUD 视觉体系对齐 `cmfa-tv`。

## 核心特性

1. **零副作用物理快捷键呼出（对齐 `cmfa-tv`）**
   - **手机端**：支持 `长按音量加`（默认，不升音量、短按正常+1格）、`长按音量减`（不降音量、短按正常-1格）、`音量加+音量减齐按`。
   - **Android TV / 遥控器**：支持双击/长按菜单键、红绿黄蓝彩键、信息键或自定义录制按键。
   - **双触发动作可选**：快捷键可设为「呼出悬浮窗」或「一键直接捕获并翻译当前屏幕」。
2. **双模屏幕内容捕获（无需每次 MediaProjection 弹窗确认）**
   - **无障碍节点极速提取**：~10ms 提取当前前台应用文字与坐标。
   - **Android 11+ 无障碍静默截屏离线 OCR**：遇到游戏、漫画、图片或自绘界面无文字节点时，自动调用 `AccessibilityService.takeScreenshot()` + 内置离线 ML Kit 中/英/日 OCR 模型识别（无需 Google Play 服务）。
3. **悬浮面板对照 & 屏幕原位气泡贴字一键切换**
   - **悬浮窗面板**：支持拖拽、折叠为边缘迷你胶囊、面板内直接打字/粘贴翻译、段落列表对照与复制。
   - **屏幕原位贴字**：将译文气泡像素级对齐覆盖在屏幕原文坐标上，支持「按住看原文」、点击查看段落详情与一键重新捕获。
4. **常驻通知栏直接输入翻译 + 快捷设置磁贴 + 系统划词菜单**
   - 下拉通知栏点击「输入翻译」即可通过 Android `RemoteInput` **直接在通知栏内打字秒译**，原地刷新译文并支持一键复制，全程不打断当前游戏或视频。
   - 支持下拉控制中心「快捷翻译」磁贴，以及任意应用选中文字后的系统菜单「快捷翻译」(`PROCESS_TEXT`)。
5. **双翻译引擎（免配置开箱即用 + AI 大模型多槽位）**
   - **免配置引擎**：内置 Google GTX + 微软 Edge 批量直连（国内无代理亦可高速使用）+ 有道兜底。
   - **AI 大模型引擎**：预设 DeepSeek、硅基流动、Google Gemini、通义千问、智谱 GLM、OpenAI、Ollama 局域网，多服务商独立记忆 API Key，支持在线拉取模型列表与连通性测速。
6. **Clash 同款权限中心（Shizuku / ADB 一键永久固化）**
   - 支持通过 Shizuku 一键授予 `WRITE_SECURE_SETTINGS`、`SYSTEM_ALERT_WINDOW` AppOps、`POST_NOTIFICATIONS`、Doze 电池白名单并**免跳转直接激活无障碍服务**。
   - 开启无障碍后默认优先采用 `TYPE_ACCESSIBILITY_OVERLAY` 原生无障碍悬浮层，免悬浮窗权限且规避国产 ROM 后台服务限制。

## 编译构建

```powershell
$env:JAVA_HOME = "C:\Users\crusf\.jdks\jbr-21.0.11"
.\gradlew.bat assembleRelease
```

生成的安装包路径：`app\build\outputs\apk\release\app-release.apk`

## 自动发布与签名

仓库已配置 `.github/workflows/release.yml` 自动发版工作流：
- 修改 `app/build.gradle.kts` 中的 `versionCode` 与 `versionName`（并在 `.github/release-notes/vX.Y.Z.md` 可选编写更新说明）后推送到 `main`，GitHub Actions 会自动执行单元测试、使用 `SIGN_KEY_BASE64` / `SIGN_KEY_ALIAS` / `SIGN_KEY_PWD` 编译正式签名包、校验签名并创建对应 GitHub Release。
- 本机签名参数保存在用户目录 `~/.gradle/gradle.properties`（`qtSignKeyFile` / `qtSignKeyAlias` / `qtSignKeyPwd`），与云端 Actions 共用同一把密钥，本机包与 Release 包可无缝覆盖安装。
