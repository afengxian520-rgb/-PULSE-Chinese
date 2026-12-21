#!/usr/bin/env python3
"""Complete Simplified Chinese localization for active Android resources and visible feedback."""
from pathlib import Path
import argparse
import re

parser = argparse.ArgumentParser()
parser.add_argument("project_dir", type=Path)
project = parser.parse_args().project_dir
root = project / "app/src/main/java/com/hyperboost/engine"

strings_path = project / "app/src/main/res/values/strings.xml"
xml = strings_path.read_text(encoding="utf-8")

def set_resource(xml_text: str, key: str, value: str) -> str:
    pattern = rf'(<string\s+name="{re.escape(key)}"[^>]*>).*?(</string>)'
    updated, count = re.subn(pattern, lambda m: m.group(1) + value + m.group(2),
                             xml_text, count=1, flags=re.S)
    if count != 1:
        raise SystemExit("Missing Android string resource: " + key)
    return updated

resources = [
    ("app_name", "XZ 模式"),
    ("app_full_title", "XZ 模式"),
    ("quick_settings_tile_label", "XZ 模式"),
    ("accessibility_service_name", "XZ 模式游戏检测服务"),
    ("accessibility_service_description", "可选的辅助功能服务，用于识别当前前台游戏并应用已保存的游戏档案。自动点击功能使用 Shizuku，不依赖此服务。"),
    ("status_shizuku_authorized", "Shizuku 服务已授权并运行"),
    ("status_shizuku_unauthorized", "需要授予 Shizuku 权限"),
    ("status_shizuku_dead", "Shizuku 服务尚未运行"),
    ("shizuku_instruction_title", "Shizuku 无线调试授权指南"),
    ("shizuku_instruction_desc", "XZ 模式通过 Shizuku 执行受授权的系统设置操作。功能是否可用取决于安卓版本、系统厂商和授权状态；不会强制全局 Vulkan 渲染或绕过设备温控。"),
    ("btn_request_shizuku", "授予 Shizuku 权限"),
    ("btn_refresh_shizuku", "重新检查连接"),
    ("opt_fps_boost", "游戏性能优化"),
    ("opt_fps_boost_desc", "仅在系统支持时，为指定白名单游戏请求应用级游戏模式；不会锁定全局刷新率或处理器频率。"),
    ("opt_downscale", "旧版分辨率缩放（已停用）"),
    ("opt_downscale_desc", "旧版分辨率缩放选项已停用；可使用恢复功能清除旧版留下的分辨率覆写。"),
    ("opt_reset_display", "恢复原生显示设置"),
    ("opt_reset_display_desc", "将显示分辨率和显示密度恢复为系统原始值。"),
    ("opt_clear_cache", "整理应用缓存"),
    ("opt_clear_cache_desc", "请求系统执行缓存维护；实际释放空间和运行内存的效果取决于系统策略。"),
    ("opt_vulkan", "全局 Vulkan 渲染切换（已隔离停用）"),
    ("opt_vulkan_desc", "全局渲染器无法只作用于单个应用，可能影响视频播放，因此此项不再允许启用。"),
    ("opt_dns_cloudflare", "Cloudflare DNS"),
    ("opt_dns_google", "Google DNS"),
    ("opt_dns_off", "系统默认 DNS"),
    ("hud_toggle_title", "实时设备性能悬浮窗"),
    ("hud_toggle_desc", "显示系统可读取的帧率、帧时间、电池温度和内存数据；无法读取的指标不会伪造。"),
    ("hud_crosshair_title", "游戏准星悬浮窗"),
    ("hud_crosshair_desc", "在屏幕上显示可自定义的准星；需要系统悬浮窗权限。"),
    ("btn_enable_overlay", "授予悬浮窗权限"),
    ("btn_enable_accessibility", "启用游戏识别服务"),
    ("overlay_notification_title", "XZ 模式性能监测已运行"),
    ("overlay_notification_text", "正在读取系统性能数据并显示悬浮窗。"),
]
for key, value in resources:
    xml = set_resource(xml, key, value)
strings_path.write_text(xml, encoding="utf-8")

activity_path = project / "app/src/main/java/com/hyperboost/engine/MainActivity.kt"
activity = activity_path.read_text(encoding="utf-8")
activity_pairs = [
    ("Your installed version is no longer supported. Update to continue.", "当前安装的版本已停止支持，请更新后继续使用。"),
    ("We couldn't check for an update right now. Check your internet connection and try again later. ", "暂时无法检查更新，请检查网络连接后重试。"),
    ("Your installed version has not been changed.", "当前安装的版本未发生变化。"),
    ("HyperBoost Engine Pro ", "XZ 模式 "),
    ("Install the current version to continue.", "请安装当前版本后继续使用。"),
    ("If the in-app update does not work, open the download page and install the APK manually.", "若应用内更新失败，请打开下载页面并手动安装 APK。"),
    ("Open this address manually:", "请手动打开以下地址："),
    ("Downloading HyperBoost ", "正在下载 XZ 模式 "),
    ("You can download the APK from the release page and install it manually.", "你可以从版本发布页面下载 APK 并手动安装。"),
    ("The update cannot overwrite the current app directly because it was signed with a different certificate ", "由于更新包使用了不同的签名证书，无法直接覆盖当前应用。"),
    ("(common when updating between local/debug builds and official release builds).", "（本地调试版本与正式发布版本之间更新时可能出现此情况。）"),
    ("The update was saved to:", "更新文件已保存到："),
    ("To install:", "安装步骤："),
    ("Uninstall the current HyperBoost app.", "卸载当前 XZ 模式应用。"),
    ("Open Downloads and tap the APK.", "打开下载目录并点击 APK 文件。"),
    ("The update is ready in app storage.", "更新文件已保存在应用存储空间。"),
    ("Tap Share APK and save it somewhere you can open.", "点击“分享安装包”，并将 APK 保存到可访问的位置。"),
    ("You can share the APK and install it manually.", "你可以分享 APK 文件并手动完成安装。"),
    ("Android's installer did not complete the update to ", "安卓安装程序未能完成更新至 "),
    ("You can open the saved APK again, share it, or check for updates again.", "你可以重新打开已保存的 APK、分享安装包，或再次检查更新。"),
    ("Share the APK and install it manually.", "分享 APK 文件并手动安装。"),
    ("Share HyperBoost ", "分享 XZ 模式 "),
    ('contentDescription = "HyperBoost"', 'contentDescription = "XZ 模式"'),
]
for old, new in activity_pairs:
    activity = activity.replace(old, new)
activity = activity.replace('setPositiveButton("OK", null)', 'setPositiveButton("确定", null)')
activity = activity.replace('setPositiveButton("OK")', 'setPositiveButton("确定")')
activity_path.write_text(activity, encoding="utf-8")

vm_path = root / "ui/MainViewModel.kt"
vm = vm_path.read_text(encoding="utf-8")
vm_pairs = [
    ("Old graphics overrides could not be fully restored: ", "旧版全局图形设置未能完全恢复："),
    ("Removed a display override left by the earlier render-scale build.", "已清除旧版显示缩放功能留下的分辨率设置。"),
    ("Legacy thermal override cleared; device firmware thermal protection remains active.", "已清除旧版温控覆写；设备固件温控保护仍保持启用。"),
    ("System restored to your original settings.", "已恢复到操作前保存的原始设置。"),
    ("Restored with ", "已执行恢复，但仍有 "),
    ("Global high refresh reapply: ", "重新应用全局高刷新率失败："),
    ("Could not start auto tap: ", "无法启动自动点击："),
    ("Battery Saver off. ", "省电模式已关闭。"),
    ("Could not turn Battery Saver off. ", "无法关闭省电模式。"),
    ("Gyro runs at about ", "陀螺仪采样频率约为 "),
    ("HyperBoost Engine Pro report", "XZ 模式设备报告"),
    ("HyperBoost report", "XZ 模式设备报告"),
    ("Device: ", "设备："),
    ("Display: ", "显示："),
    ("RAM: ", "内存："),
    ("Temps: CPU ", "温度：处理器 "),
    ("Shizuku: ", "Shizuku："),
    ("Core boosters active: ", "核心优化模块："),
    ("global high refresh=", "全局高刷新率="),
    ("Stability Guard: device is hot, refresh capped at 60 Hz.", "设备温度偏高，稳定性保护已将屏幕刷新率限制为 60 Hz。"),
    ("Stability Guard: battery is low, refresh capped at 60 Hz.", "电量偏低，稳定性保护已将屏幕刷新率限制为 60 Hz。"),
]
for old, new in vm_pairs:
    vm = vm.replace(old, new)
vm = vm.replace('" (Scaled)"', '"（缩放）"').replace('" (Native)"', '"（原生）"')
vm = vm.replace('ifBlank { "none" }', 'ifBlank { "无" }')
vm = vm.replace(
    'emitMessage("当前设备未识别为骁龙 7 Gen 3（检测到：$chipsetName），未应用芯片专属策略。")',
    '''val localizedChipsetName = when (chipsetName) {
                "Qualcomm Snapdragon 7 Gen 3" -> "高通骁龙 7 Gen 3"
                "SoC 未知" -> "芯片型号未知"
                else -> chipsetName
            }
            emitMessage("当前设备未识别为骁龙 7 Gen 3（检测到：$localizedChipsetName），未应用芯片专属策略。")'''
)
vm_path.write_text(vm, encoding="utf-8")

engine_path = root / "core/PerformanceEngine.kt"
engine = engine_path.read_text(encoding="utf-8")
engine_pairs = [
    ("Display resolution reset to native.", "显示分辨率已恢复为原生值。"),
    ("Failed to reset resolution", "恢复显示分辨率失败"),
    ("Display density reset to default.", "显示密度已恢复为系统默认值。"),
    ("Failed to reset density", "恢复显示密度失败"),
    ("Variable refresh rate restored.", "已恢复系统自适应刷新率。"),
    ("Global Vulkan forcing is disabled because it cannot be isolated to one app.", "全局 Vulkan 强制已停用，因为无法将其限制到单个应用。"),
    ("Default renderer restored (restart apps to apply).", "默认图形渲染器已恢复；重新打开应用后生效。"),
    ("Global SurfaceFlinger buffer-latching override is disabled to protect video composition.", "全局 SurfaceFlinger 缓冲区覆写已停用，以保护视频合成兼容性。"),
    ("SurfaceFlinger standard sync restored.", "SurfaceFlinger 标准同步设置已恢复。"),
    ("Previous global graphics overrides restored.", "旧版全局图形设置已恢复。"),
    ("Zero animation speed enabled (Instant response).", "窗口动画已关闭。"),
    ("Animation speed restored.", "窗口动画已恢复为系统原始设置。"),
    ("Touch prediction enabled and verified. Unverified global debounce tweaks were left untouched.", "触控预测设置已写入并验证；未修改未经验证的全局触控参数。"),
    ("Touch options restored.", "触控相关设置已恢复。"),
    ("Wi-Fi low-latency mode enabled and verified.", "Wi-Fi 低延迟模式已启用并确认。"),
    ("Wi-Fi standard power saving restored.", "Wi-Fi 标准省电策略已恢复。"),
    ("Private DNS restored (system default).", "私人 DNS 已恢复为系统默认设置。"),
    ("Do Not Disturb ON — no popups mid-game.", "游戏勿扰模式已开启。"),
    ("Do Not Disturb restored.", "游戏勿扰模式已恢复。"),
    ("Phantom-process protection setting and process limit applied.", "后台进程保护设置已应用。"),
    ("Phantom-process settings restored to their original values.", "后台进程保护设置已恢复为原始值。"),
    ("Battery Saver and Adaptive Battery restrictions disabled and verified.", "省电模式与自适应电池限制已关闭并验证。"),
    ("Battery throttling settings restored.", "电池管理设置已恢复。"),
    ("Cached background processes cleared.", "系统已请求清理缓存后台进程。"),
    ("Failed to clear background apps", "清理后台应用失败"),
    ("System app caches trimmed successfully.", "系统应用缓存整理命令已完成。"),
    ("Failed to trim caches", "整理系统缓存失败"),
    ("Storage TRIM & background dexopt triggered.", "已请求存储维护与后台应用代码优化。"),
    ("Window blurs disabled (less GPU work per frame).", "窗口背景模糊已关闭，可减少部分界面绘制负担。"),
    ("Window blurs restored.", "窗口背景模糊已恢复。"),
    ("Cached apps freezer enabled.", "后台缓存应用冻结功能已启用。"),
    ("Cached apps freezer restored.", "后台缓存应用冻结设置已恢复。"),
    ("Adaptive brightness off.", "自动亮度已关闭。"),
    ("Adaptive brightness restored.", "自动亮度设置已恢复。"),
    ("Refresh-rate overlay on.", "屏幕刷新率显示已开启。"),
    ("Refresh-rate overlay restored.", "屏幕刷新率显示设置已恢复。"),
    ("Thermal override is disabled. Honor firmware thermal protection to prevent overheating.", "温控覆写功能已停用；设备温控必须由固件管理，以避免过热。"),
    ("Device thermal protection restored to firmware control.", "设备温控已恢复为固件管理。"),
    ("Cached-app limit restored.", "后台缓存应用数量限制已恢复。"),
    ("Screen stays on while charging.", "设备充电时将保持屏幕常亮。"),
    ("Screen behaviour while charging restored.", "充电时的屏幕行为已恢复。"),
    ("Screen timeout restored.", "屏幕休眠时间已恢复。"),
    ("Rotation locked to landscape.", "屏幕方向已锁定为横屏。"),
    ("Auto-rotate restored.", "自动旋转设置已恢复。"),
    ("Radio behaviour restored.", "无线网络后台行为已恢复。"),
    ("Touch overlay on. Use the coordinates for Auto Tap.", "触控位置显示已开启，可查看自动点击坐标。"),
    ("Touch overlay off.", "触控位置显示已关闭。"),
    ("Night Light on.", "夜间护眼模式已开启。"),
    ("Night Light restored.", "夜间护眼模式已恢复。"),
    ("Grayscale display on.", "灰度显示已开启。"),
    ("Colors restored.", "屏幕颜色设置已恢复。"),
    ("Extra Dim off.", "额外调暗已关闭。"),
    ("Font size restored.", "系统字体大小已恢复。"),
    ("Dark theme forced on (saves power on OLED).", "系统深色主题已开启。"),
    ("Original theme restored.", "系统原有主题设置已恢复。"),
]
for old, new in engine_pairs:
    engine = engine.replace(old, new)
engine_path.write_text(engine, encoding="utf-8")

print("Completed active Android resource and common feedback localization.")
