#!/usr/bin/env python3
from pathlib import Path
import argparse

p=argparse.ArgumentParser()
p.add_argument("project_dir",type=Path)
ui=p.parse_args().project_dir/"app/src/main/java/com/hyperboost/engine/ui"

def replace(path,pairs):
    s=path.read_text(encoding="utf-8")
    n=0
    for old,new in pairs:
        count=s.count(old)
        if count:
            s=s.replace(old,new)
            n+=count
    path.write_text(s,encoding="utf-8")
    print(path.name, n)

replace(ui/"DashboardScreen.kt",[
('"HyperBoost icon"','"XZ 模式图标"'),
('"Ads are off for now"','"暂时已隐藏广告"'),
('"Go ad-free for 1 hour"','"观看视频暂时隐藏广告 1 小时"'),
('"Thanks, your feedback was sent."','"感谢反馈，内容已成功发送。"'),
('"Feedback was not sent. You can still send it from GitHub."','"反馈发送失败，你仍可通过 GitHub 提交。"'),
('"Couldn\'t open the browser. The repository is github.com/A-124/hyperboost-engine-pro."','"无法打开浏览器。项目地址为 github.com/A-124/hyperboost-engine-pro。"'),
('"Send feedback"','"提交反馈"'),
('"Tell us what you think. Your message includes the app version, Android version, and device model, but no account or contact details."','"欢迎告诉我们你的意见。反馈会包含应用版本、安卓版本和设备型号，不会包含账号或联系方式。"'),
('"Anonymous. Records which settings your device accepts or rejects — never values, app names or messages."','"匿名记录设备接受或拒绝了哪些设置，不记录设置值、应用名称或消息内容。"'),
('"Feedback could not be sent."','"反馈发送失败。"'),
('"Verified on this device"','"此设备已验证"'),
('"Enables the supported Android touch-prediction setting; unverified debounce and long-press overrides are intentionally left untouched."','"启用设备支持的安卓触控预测设置；不会修改未经验证的触控防抖和长按参数。"'),
('"Eliminates UI transition latency for instantaneous app & game response"','"关闭窗口动画，减少界面切换动画带来的等待感。"'),
('"Reduces power-save Wi-Fi stalls where the device supports it"','"在设备支持时减少 Wi-Fi 省电策略造成的网络延迟。"'),
('"Global Vulkan and SurfaceFlinger overrides are disabled because they affect the whole display pipeline, including video players. Automatic game profiles use per-app Android Game Mode and Doze allowlisting; XZ\'s general touch, animation, Wi-Fi and power controls remain system-wide."','"全局 Vulkan 和 SurfaceFlinger 覆写已停用，因为它们会影响整个显示合成链路，包括视频播放器。自动游戏档案只请求按应用生效的 Android 游戏模式；XZ 的常规触控、动画、Wi-Fi 和电源控制仍属于系统级设置。"'),
('"Refresh rate lock"','"刷新率锁定"'),
('"Global high refresh owns this setting; disable it to choose manually"','"当前由全局高刷新率功能控制；关闭该功能后才能手动选择。"'),
('"Choose a rate reported as supported by this device"','"请选择设备系统报告支持的刷新率。"'),
('"Gaming DNS"','"游戏 DNS 设置"'),
('"Trim app caches (up to 5 GB)"','"整理应用缓存（最多 5 GB）"'),
('"Freezes cached apps more aggressively (Android 11+)"','"更积极地冻结缓存应用（需要安卓 11 或更高版本）。"'),
('"Keeps the screen brightness fixed during a session"','"在使用期间保持屏幕亮度固定。"'),
('"Adds Android\'s refresh-rate overlay"','"显示安卓系统提供的屏幕刷新率信息。"'),
('"Requests the device-selected fixed CPU/GPU operating point. It is not a max-clock lock and may still heat up; firmware thermal protection stays active (Android 11+)"','"请求设备选择固定的 CPU/GPU 工作档位。这不是最高频率锁定，设备仍可能升温；固件温控保护始终保持启用（需要安卓 11 或更高版本）。"'),
('"Advanced only; may allow more background processes and increase memory pressure. Not included in XZ mode."','"仅供高级用户使用；可能允许更多后台进程并增加内存压力，不包含在 XZ 一键模式中。"'),
('"Disables Battery Saver and Adaptive Battery policies only; does not set CPU clocks or thermal limits"','"只调整省电模式和自适应电池策略，不设置 CPU 频率，也不修改温控上限。"'),
('"Priority-only DND: no popups or heads-up banners mid-match"','"仅启用优先级勿扰，游戏期间减少通知弹窗和横幅打扰。"'),
('"Kill cached apps"','"清理缓存后台应用"'),
('"TRIM + dexopt"','"存储整理与应用代码优化"'),
('"Undo every tweak back to the exact values you had before"','"将所有已修改设置恢复到操作前保存的原始值。"'),
('"LIVE FPS"','"实时帧率"'),
('"FRAMETIME"','"帧时间"'),
('"No data"','"暂无数据"'),
('"Jank: $it%"','"卡顿率：$it%"'),
('"Jank: --"','"卡顿率：--"'),
('"not measuring"','"暂无采样"'),
('"-- load"','"负载 --"'),
('"CPU $cpuT · GPU $gpuT"','"处理器 $cpuT · 图形处理器 $gpuT"'),
('"READ-ONLY CLK $it"','"只读频率 $it"'),
('"CPU clock: unavailable"','"处理器频率：无法读取"'),
('"charging +$pw mW"','"充电输入 +$pw mW"'),
('"drawing $pw mW"','"当前功耗 $pw mW"'),
('"Floating overlay & services"','"悬浮窗与系统服务"'),
('"Floating Telemetry HUD"','"实时性能悬浮窗"'),
('"Live draggable FPS, frametime curve, and temp"','"可拖动查看帧率、帧时间曲线和设备温度。"'),
('"Screen Center Crosshair"','"屏幕中心准星"'),
('"Hardware crosshair overlay for shooter games"','"为射击类游戏显示屏幕准星悬浮层。"'),
('"Crosshair Settings"','"准星设置"'),
('"Overlay Perms"','"悬浮窗权限"'),
('label = "Modules"','label = "模块"'),
('label = "Status"','label = "状态"'),
('StatChip(label = "ACTIVE", color = NeonGreen)','StatChip(label = "已启用", color = NeonGreen)'),
('label = if (isAuthorized) "ACTIVE" else "ACTION"','label = if (isAuthorized) "已授权" else "需操作"'),
('label = if (shizukuAuthorized) "SHIZUKU" else "NO ADB"','label = if (shizukuAuthorized) "已连接" else "未连接 ADB"'),
('value = statusLabel,','value = when (statusLabel) { "ENGAGED" -> "已启动"; "WORKING" -> "执行中"; "PARTIAL" -> "部分启用"; else -> "未启用" },'),
('"Interval (ms, min ','"点击间隔（毫秒，最小 '),
('"Find exact coordinates with Developer options → Pointer location. "','"请通过开发者选项中的“指针位置”查看精确坐标。 "'),
('"Automated input can get accounts banned in some games. "','"部分游戏可能将自动化操作判定为违规，并对账号采取限制措施。 "'),
('"It stops by itself after ','"功能会在 '),
    (' minutes."',' 分钟后自动停止。'),
(' minutes."',' 分钟后自动停止。"'),
('"Freeze apps"','"冻结应用"'),
('"Freeze stops an app until you unfreeze it. Background limit can delay its notifications and sync. "','"冻结会让应用停止运行，直到你手动解冻。限制后台活动可能延迟通知和数据同步。 "'),
('"Only user-installed apps are listed; Restore returns changed policies."','"这里只列出用户安装的应用；恢复操作会还原已修改的后台策略。"'),
])
replace(ui/"DashboardScreen.kt",[
('isBusy -> "WORKING"','isBusy -> "执行中"'),
('shownCount >= safeTotal -> "ACTIVE"','shownCount >= safeTotal -> "已启用"'),
('else -> "PARTIAL"','else -> "部分启用"'),
('"DISPLAY"','"显示"'),
('"RAM"','"内存"'),
('"POWER"','"功耗"'),
('1% low ','1% 低帧率 '),
('Hz panel','Hz 屏幕'),
])
replace(ui/"DashboardScreen.kt",[
    ('"Reticle Size: ${selectedSize}dp"', '"准星大小：${selectedSize} dp"'),
    ('"Stroke Thickness: ${selectedStroke}dp"', '"线条粗细：${selectedStroke} dp"'),
])
replace(ui/"ExtraTweaksSection.kt",[
('"Managed by device firmware. XZ mode never overrides temperature limits."','"温度管理由设备固件负责。XZ 模式不会覆写温控上限。"'),
('"Stop Auto Tap"','"停止自动点击"'),
('"Running. Tap ■ to stop"','"正在运行，点击 ■ 停止"'),
('"Floating tap or swipe"','"悬浮点击或滑动操作"'),
('"Interval (ms, min ','"点击间隔（毫秒，最小 '),
('"Find exact coordinates with Developer options → Pointer location. "','"请通过开发者选项中的“指针位置”查看精确坐标。 "'),
('"Automated input can get accounts banned in some games. "','"部分游戏可能将自动化操作判定为违规，并对账号采取限制措施。 "'),
('"It stops by itself after ','"功能会在 '),
(' minutes."',' 分钟后自动停止。"'),
('"Freeze apps"','"冻结应用"'),
('"Freeze stops an app until you unfreeze it. Background limit can delay its notifications and sync. "','"冻结会让应用停止运行，直到你手动解冻。限制后台活动可能延迟通知和数据同步。 "'),
('"Only user-installed apps are listed; Restore returns changed policies."','"这里只列出用户安装的应用；恢复操作会还原已修改的后台策略。"'),
])
replace(ui/"AdvancedTweaksSection.kt",[
('"STABILITY & AUTOMATION"','"稳定性与自动化"'),
('"Caps to 60 Hz when hot (CPU 55°C / GPU 58°C / battery 42°C) or under 15% battery, "','"温度偏高（处理器 55°C / 图形处理器 58°C / 电池 42°C）或电量低于 15% 时，将刷新率限制为 60Hz，状态恢复后自动解除；游戏期间可用内存低于 10% 时会清理缓存后台应用。 "'),
('"then restores it. Clears background apps mid-game if free RAM drops below 10%"','""'),
('listOf("Default", "0.85×", "1.15×", "1.3×")','listOf("系统默认", "0.85×", "1.15×", "1.3×")'),
('"Do Not Disturb"','"勿扰模式"'),
('"Clean RAM"','"清理运行内存"'),
('"Stay awake"','"保持屏幕常亮"'),
('"Landscape lock"','"横屏锁定"'),
('"Game Session Automation"','"游戏会话自动化"'),
('"Runs when a game with Optimize on comes to the front, and undoes only what it switched on when you leave"','"已启用优化的游戏进入前台时执行；离开游戏时，只恢复本次会话自行开启的设置。"'),
])
print("Chinese visible UI sweep completed.")
