#!/usr/bin/env python3
from pathlib import Path
import argparse
import re
p=argparse.ArgumentParser()
p.add_argument("project_dir",type=Path)
root=p.parse_args().project_dir/"app/src/main/java/com/hyperboost/engine"

def sub(rel, pairs):
    path=root/rel
    s=path.read_text(encoding="utf-8")
    for a,b in pairs.items():
        s=s.replace(a,b)
    path.write_text(s,encoding="utf-8")

sub("ui/DashboardScreen.kt",{
'Boost("Boost"':'Boost("性能"',
'Monitor("Monitor"':'Monitor("监控"',
'Tools("Tools"':'Tools("工具"',
'Games("Games"':'Games("游戏"',
'text = "PERFORMANCE"':'text = "游戏性能中心"',
'text = { Text("Send feedback") }':'text = { Text("意见反馈") }',
'text = { Text("Setup guide") }':'text = { Text("设置指南") }',
'"Rootless boost modules"':'"快捷性能模块"',
'trailing = "$activeCount/3 active"':'trailing = "已启用 $activeCount/3 项"',
'"Touch Prediction Boost"':'"触控响应优化（系统级）"',
'"Zero Window Animations (0.0x)"':'"关闭窗口动画（0 倍）"',
'"Wi-Fi Low-Latency Lock"':'"Wi-Fi 低延迟模式（系统级）"',
'"Video-safe graphics isolation"':'"视频播放兼容性保护"',
'"Fixed Performance Mode"':'"设备全局固定性能模式"',
'"Disable Battery Saver Limits"':'"关闭省电模式限制（系统级）"',
'"Game Do Not Disturb"':'"游戏勿扰模式"',
'"Clear Background"':'"清理后台应用"',
'"Storage Boost"':'"存储维护"',
'"Restore My Original Settings"':'"恢复原始设置"',
'"Shizuku connected"':'"Shizuku 已连接"',
'"Shizuku permission needed"':'"需要 Shizuku 授权"',
'"Shizuku is not running"':'"Shizuku 尚未运行"',
'"Grant permission"':'"授予权限"',
'"Live engine telemetry"':'"实时设备性能数据"',
'"no FPS data"':'"暂无帧率数据"',
'"power n/a"':'"功耗不可读取"',
'"Game profiles"':'"游戏档案"',
'"No games detected on this device"':'"此设备尚未识别到游戏。"',
'"AOT shaders ready"':'"应用代码预编译完成"',
'"Standard profile"':'"普通配置"',
'"Pre-compile AOT"':'"预编译应用代码"',
'"Launch"':'"启动游戏"',
'"Game mode"':'"游戏性能模式"',
'"Performance"':'"性能优先"',
'"Standard"':'"标准"',
'"Battery"':'"省电"',
'"Android 12+ only. Applied when this game comes to the front with Optimize on; support varies by device."':'"需要安卓 12 或更新版本。仅当该游戏加入白名单并进入前台时应用；实际支持情况取决于设备厂商。"',
'"Crosshair HUD Customizer"':'"准星悬浮窗设置"',
'"Reticle Color"':'"准星颜色"',
'"Save"':'"保存"',
'"Easy Shizuku Setup"':'"Shizuku 快速设置指南"',
'"Android 11 or newer. No computer needed."':'"需要安卓 11 或更新版本，无需电脑。"',
'"1. Install Shizuku from Google Play or from its GitHub page."':'"1. 从应用商店或 Shizuku 官方页面安装 Shizuku。"',
'"2. Open Settings > About phone and tap Build number 7 times to enable Developer options."':'"2. 打开系统设置中的“关于手机”，连续点击“版本号”以开启开发者选项。"',
'"3. Open Settings > Developer options and turn on Wireless debugging. Keep Wi-Fi on."':'"3. 进入开发者选项，开启无线调试，并保持 Wi-Fi 连接。"',
'"4. Open Shizuku and follow its Wireless debugging steps to pair with a pairing code."':'"4. 打开 Shizuku，按照无线调试页面的步骤使用配对码完成配对。"',
'"5. In Shizuku, start the service using Wireless debugging."':'"5. 在 Shizuku 中通过无线调试启动服务。"',
'"6. Come back here, tap the refresh icon at the top, then tap Grant Permission."':'"6. 返回本应用，点击顶部刷新按钮，再点击“授予权限”。"',
'"Shizuku may need to be started again after a reboot."':'"手机重启后，可能需要重新启动 Shizuku 服务。"',
'"Got It"':'"知道了"',
'"Your feedback"':'"你的反馈"',
'"What would you like us to know?"':'"请写下你遇到的问题或建议。"',
'"Send on GitHub instead"':'"改为在 GitHub 提交"',
'"Share device compatibility"':'"分享设备兼容性信息"',
'"Thanks for supporting HyperBoost!"':'"感谢你支持 HyperBoost！"',
'"Watch one short video to hide all ads"':'"观看一段短视频，可暂时隐藏广告。"',
'"Refresh status"':'"刷新授权状态"',
'"More gaming tuning"':'"更多游戏相关设置"',
'"Cached Apps Freezer"':'"缓存应用冻结"',
'"Adaptive Brightness Off"':'"关闭自动亮度"',
'"Show Refresh Rate"':'"显示屏幕刷新率"',
'"Advanced rootless tuning"':'"高级系统调节"',
'"Phantom Process Policy (Experimental)"':'"后台进程策略（实验性）"',
'"Trim Caches"':'"整理缓存"',
'"Cloudflare 1.1.1.1"':'"Cloudflare 1.1.1.1"',
'"Google DNS"':'"Google DNS"',
'"Default (Tap to Switch)"':'"系统默认（点击切换）"'
})
p=root/"ui/DashboardScreen.kt"
s=p.read_text(encoding="utf-8")
s=s.replace('"应用 XZ 设备兼容配置，并为前台游戏请求 Android Performance 模式。频率与温控仍由系统固件管理。"',
'"只为已加入白名单的前台游戏请求安卓游戏性能模式；不修改全局图形、刷新率或处理器频率。温控仍由设备固件管理。"')
s=s.replace('"当前设备未识别为 SM7550（骁龙 7 Gen 3），不会套用不匹配的芯片参数。"',
'"当前设备未识别为骁龙 7 Gen 3（SM7550），不会套用不匹配的芯片参数。"')
s=s.replace('val modeLabel = game.gameMode.replaceFirstChar { it.uppercase() }',
'''val modeLabel = when (game.gameMode) {
        "performance" -> "性能优先"
        "standard" -> "标准"
        "battery" -> "省电"
        else -> "系统默认"
    }''')
s=re.sub(r'Auto-boost \$\{game\.targetRefreshRate\}Hz',"已加入游戏白名单",s)
p.write_text(s,encoding="utf-8")

sub("ui/AdvancedTweaksSection.kt",{
'"Keep More Apps Cached"':'"保留更多后台缓存应用"',
'"Raises the cached-app limit from 32 to 64 so games and chats reload less (Android 12+)"':'"将缓存应用数量上限从 32 提高到 64，减少游戏和聊天应用重新加载（安卓 12 及以上）。"',
'"Stay Awake While Charging"':'"充电时保持屏幕常亮"',
'"Screen never sleeps while plugged in. Good for long sessions on a charger"':'"接入电源时不自动息屏，适合长时间充电使用。"',
'"Landscape Lock"':'"锁定横屏"',
'"Locks rotation to landscape. Your original auto-rotate setting is restored afterwards"':'"将屏幕方向锁定为横屏；退出后恢复原来的自动旋转设置。"',
'"Quiet Radios"':'"减少无线后台扫描"',
'"Stops background Bluetooth scans and the always-on cellular link beside Wi-Fi"':'"尝试减少蓝牙后台扫描和 Wi-Fi 并行的蜂窝网络活动；设备支持情况不同。"',
'"Touch Overlay"':'"触控位置显示"',
'"Shows touch dots and live X/Y coordinates. Use it to pick Auto Tap positions"':'"显示触点和实时 X/Y 坐标，可用于设置自动点击位置。"',
'"Screen Timeout"':'"屏幕休眠时间"',
'"Longer timeout for sessions where you don\'t touch the screen often"':'"延长长时间不触摸屏幕时的自动休眠时间。"',
'"Force Dark Theme"':'"强制深色主题"',
'"Switches the whole system to dark (saves power on OLED). Android 10+"':'"将整个系统切换为深色主题；部分 OLED 屏幕可能降低显示耗电（安卓 10 及以上）。"',
'"Night Light"':'"夜间护眼模式"',
'"Warm, low-blue-light screen for late-night sessions"':'"降低屏幕蓝光并使用偏暖色调。"',
'"Grayscale Display"':'"灰度显示"',
'"Monochrome screen: calmer on the eyes, less OLED draw"':'"将屏幕显示为灰度；可能降低部分 OLED 内容显示功耗。"',
'"Extra Dim"':'"额外调暗"',
'"Dims below the lowest brightness level (Android 12+)"':'"将屏幕亮度进一步降低（安卓 12 及以上）。"',
'"Font Size"':'"系统字体大小"',
'"System-wide text scale. Smaller fits more on screen, larger is easier to read"':'"调整整个系统的文字缩放比例；较小可显示更多内容，较大更易阅读。"',
'"Stability Guard"':'"稳定性保护"',
'"Copy Device Report"':'"复制设备报告"',
'"Device, display, RAM, temperatures and active tweaks, ready to paste into a bug report"':'"汇总设备、屏幕、内存、温度和当前设置，便于提交问题反馈。"'})
sub("ui/ExtraTweaksSection.kt",{
'"More rootless tools"':'"更多系统工具"',
'"5 tools"':'"5 项工具"',
'"Disable Window Blurs"':'"关闭窗口背景模糊"',
'"Skips the real-time background blur behind panels and dialogs (Android 12+)"':'"关闭面板和对话框后方的实时背景模糊（安卓 12 及以上）。"',
'"Thermal protection"':'"温控保护"',
'"Gyro Check"':'"陀螺仪检测"',
'"Battery Saver off, then measure gyro Hz"':'"关闭省电模式后测量陀螺仪采样频率。"',
'"Network Ping Test"':'"网络延迟测试"',
'"Measure 4-packet latency to Cloudflare using Shizuku"':'"通过 Shizuku 测量到 Cloudflare 的四次网络往返延迟。"',
'"Freeze Apps"':'"冻结应用"',
'"Disable apps you don\'t use. Their data is kept, and Restore undoes it"':'"停用暂时不用的应用；应用数据会保留，可通过恢复功能重新启用。"',
'"Auto Tap"':'"自动点击"',
'"Tap"':'"点击"',
'"Swipe"':'"滑动"',
'"X (px)"':'"X 坐标（像素）"',
'"Y (px)"':'"Y 坐标（像素）"',
'"Swipe ΔX"':'"滑动 X 距离"',
'"Swipe ΔY"':'"滑动 Y 距离"',
'"Swipe duration (ms)"':'"滑动时长（毫秒）"',
'"Start"':'"开始"',
'"Cancel"':'"取消"',
'"No user-installed apps found."':'"未找到用户安装的应用。"',
'"Freeze"':'"冻结"',
'"Limit"':'"限制后台"',
'"Done"':'"完成"'})
sub("MainActivity.kt",{
'"HYPERBOOST"':'"XZ 模式"',
'"ENGINE PRO  ·  XZ PERFORMANCE"':'"游戏性能与设备优化"',
'"You\'re up to date"':'"当前已是最新版本"',
'"Update required"':'"需要更新"',
'"Update available"':'"发现新版本"',
'"Download and install"':'"下载并安装"',
'"Later"':'"稍后"',
'"Permission required"':'"需要权限"',
'"Settings"':'"打开设置"',
'"Cancel"':'"取消"',
'"Update check unavailable"':'"暂时无法检查更新"',
'"Open download page"':'"打开下载页面"',
'"HyperBoost notice"':'"应用提示"',
'"Couldn\'t open the browser"':'"无法打开浏览器"',
'"Starting download..."':'"正在准备下载……"',
'"Update failed"':'"更新失败"',
'"Package Conflict Detected"':'"检测到安装包冲突"',
'"Uninstall current app"':'"卸载当前应用"',
'"Share APK"':'"分享安装包"',
'"Couldn\'t open installer"':'"无法打开安装程序"',
'"Download page"':'"下载页面"',
'"Update didn\'t finish"':'"更新未完成"',
'"Open APK"':'"打开安装包"',
'"Check again"':'"重新检查"',
'"Dismiss"':'"关闭"',
'"Could not share the APK"':'"无法分享安装包"'})

# Translate frequently visible engine feedback.
p=root/"ui/MainViewModel.kt"
s=p.read_text(encoding="utf-8")
for a,b in {
"Boost error: ":"性能操作失败：",
"DNS error: ":"DNS 设置失败：",
"Cache trim error: ":"缓存整理失败：",
"Overlay permission required. Tap 'Grant Overlay Permission'.":"需要悬浮窗权限，请前往系统设置授权。",
"Overlay permission required for crosshair.":"准星功能需要悬浮窗权限。",
"Refresh rate error: ":"刷新率设置失败：",
"Device report copied to the clipboard.":"设备报告已复制到剪贴板。",
"Stability Guard on.":"稳定性保护已开启。",
"Stability Guard off.":"稳定性保护已关闭。"
}.items():
    s=s.replace(a,b)
p.write_text(s,encoding="utf-8")

# Use Chinese chipset display name only; hardware matching remains exact.
p=root/"core/ChipsetProfileDetector.kt"
s=p.read_text(encoding="utf-8").replace('"Qualcomm Snapdragon 7 Gen 3"','"高通骁龙 7 Gen 3"').replace('"SoC 未知"','"芯片型号未知"')
p.write_text(s,encoding="utf-8")

# On the Snapdragon page, translate the requested Game Mode and only show FPS stats when the
# telemetry package is a whitelisted game; this prevents attributing app/video FPS to a game.
p=root/"ui/Snapdragon7Gen3PerformancePage.kt"
s=p.read_text(encoding="utf-8")
s=s.replace('val whitelisted = games.count { it.isOptimized }',
'''val measuredGameWhitelisted = games.any {
        it.packageName == telemetry.measuredPackage && it.isOptimized
    }
    val frameFps = telemetry.fps.takeIf { measuredGameWhitelisted }
    val frameTime = telemetry.frametimeMs.takeIf { measuredGameWhitelisted }
    val onePercentLow = telemetry.onePercentLowFps.takeIf { measuredGameWhitelisted }
    val jank = telemetry.jankPercentage.takeIf { measuredGameWhitelisted }
    val modeLabel = when (assessment.recommendedGameMode) {
        "performance" -> "性能优先"
        "standard" -> "标准模式"
        "battery" -> "省电模式"
        else -> "系统默认"
    }
    val whitelisted = games.count { it.isOptimized }''')
s=s.replace("assessment.recommendedGameMode","modeLabel")
# The previous replace also changes the newly introduced when selector. Restore its selector.
s=s.replace("when (modeLabel)","when (assessment.recommendedGameMode)")
s=s.replace("FPS：","帧率：").replace("1% Low：","1%低帧率：").replace("Jank：","卡顿率：")
s=s.replace("编译","预编译")
s=s.replace("SM7550 系列识别成功","芯片型号识别成功")
s=s.replace("当前设备：$chipsetName · 未匹配 SM7550","当前设备：$chipsetName · 未匹配支持的芯片型号")
s=s.replace("CPU：1×Prime 最高 2.63 GHz · 3×性能核最高 2.4 GHz · 4×能效核最高 1.8 GHz","中央处理器：1 个超大核最高 2.63 GHz · 3 个性能核最高 2.4 GHz · 4 个能效核最高 1.8 GHz")
s=s.replace("GPU：Qualcomm Adreno · Vulkan 1.3 / OpenCL 2.0 FP · 实际频率由设备固件动态调度","图形处理器：高通 Adreno · 支持 Vulkan 1.3 / OpenCL 2.0 FP · 实际频率由设备固件动态调度")
s=s.replace("注意：这里展示的是平台规格上限，不代表实时频率，也不会强制锁定最高频率。","注意：以上为平台规格，不是实时频率；本页面不会强制锁定最高频率。")
# Substitute variable references within the existing interpolation expressions without rewriting layout.
s=s.replace("telemetry.fps?.let", "frameFps?.let")
s=s.replace("telemetry.frametimeMs?.let", "frameTime?.let")
s=s.replace("telemetry.onePercentLowFps?.let", "onePercentLow?.let")
s=s.replace("telemetry.jankPercentage?.let", "jank?.let")
s=s.replace('"%.1f".format(it)', '"%.1f 帧/秒".format(it)')
s=s.replace('"%.2f ms".format(it)', '"%.2f 毫秒".format(it)')
p.write_text(s,encoding="utf-8")

print("Simplified Chinese localization and game-whitelist telemetry filtering applied.")
