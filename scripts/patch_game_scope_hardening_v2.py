#!/usr/bin/env python3
"""Final 7.3 hardening: only package-scoped game performance writes may be enabled."""
from pathlib import Path
import argparse
import subprocess
import sys

p=argparse.ArgumentParser()
p.add_argument("project_dir",type=Path)
project=p.parse_args().project_dir
core=project/"app/src/main/java/com/hyperboost/engine/core/PerformanceEngine.kt"
vm_path=project/"app/src/main/java/com/hyperboost/engine/ui/MainViewModel.kt"
dashboard=project/"app/src/main/java/com/hyperboost/engine/ui/DashboardScreen.kt"
page_path=project/"app/src/main/java/com/hyperboost/engine/ui/Snapdragon7Gen3PerformancePage.kt"

def region(s,start,end,new,label):
    a=s.find(start)
    if a<0: raise SystemExit(label+": start marker missing")
    b=s.find(end,a+len(start))
    if b<0: raise SystemExit(label+": end marker missing")
    return s[:a]+new+s[b:]

# ViewModel: delete the obsolete no-argument global XZ preset. The new overload
# accepts a GameProfile and performs only a per-package Game Mode request.
vm=vm_path.read_text(encoding="utf-8")
legacy_start="    /** Applies the five-module video-safe XZ preset and verifies what the device exposes. */"
legacy_end="    /** Compatibility alias for the original action name. New UI code calls [toggleXzMode]. */"
if legacy_start in vm:
    vm=region(vm,legacy_start,legacy_end,"","remove obsolete global XZ bundle")
elif "private suspend fun applyXzModeBundle()" in vm:
    raise SystemExit("Obsolete global XZ bundle exists but its unique marker is missing")

# Manual refresh picker becomes restore-only. No UI entry can write peak/min refresh.
vm=region(
    vm,
    "    fun setRefreshRate(hz: Int) {",
    "    /**\n     * Holds Android's global peak/min refresh-rate requests",
    '''    fun setRefreshRate(hz: Int) {
        emitMessage("全局刷新率设置已锁定为系统自适应；游戏加速不会修改其他应用的显示设置。")
    }

''',
    "disable manual global refresh writes"
)

# Drop the previous XZ restore path's optional global refresh re-application.
reapply_start=vm.find("        // Turning XZ off must not silently turn off the separate global high-refresh preference.")
if reapply_start>=0:
    reapply_end=vm.find("        // Show the REAL state after restoring",reapply_start)
    if reapply_end<0: raise SystemExit("Global refresh reapply block end marker missing")
    vm=vm[:reapply_start]+vm[reapply_end:]

# Refresh cleanup only restores the original snapshot. It never writes a new rate.
vm=region(
    vm,
    "    private suspend fun releaseRefreshCap() {",
    "    // ------------------------------------------------------------------------------------------\n    // Game Session Automation",
    '''    private suspend fun releaseRefreshCap() {
        val result = performanceEngine.resetRefreshRate()
        if (result.isSuccess) {
            guardRestoreHz = null
            _selectedRefreshRate.value = telemetryHub.telemetry.value.refreshRateHz
            _userFeedbackMessage.emit("已恢复系统原有的自适应刷新率设置。")
        } else {
            _userFeedbackMessage.emit("恢复系统原有刷新率设置失败：" + result.exceptionOrNull()?.message)
        }
    }

''',
    "make refresh cleanup restore-only"
)

if "performanceEngine.lockRefreshRate(" in vm:
    raise SystemExit("MainViewModel still contains a global refresh-rate write call")
if "private suspend fun applyXzModeBundle()" in vm:
    raise SystemExit("Legacy no-argument global XZ helper remains")
if "private suspend fun applyXzModeBundle(game: GameProfile)" not in vm:
    raise SystemExit("Package-scoped XZ apply method missing")

# Make gyro diagnostics read-only: never change Battery Saver to gather a measurement.
gyroStart = "    fun runGyroCheck() = runAction(\"Gyro check\") {"
gyroEnd = "    /** Loads the user-installed apps and which of them are frozen."
gyroBody = '''    /** Read-only sensor diagnostic; it uses the current power policy unchanged. */
    fun runGyroCheck() = runAction("Gyro check") {
        val reading = GyroProbe.measure(context)
        val hz = reading.hz
        if (hz == null) Result.failure<String>(RuntimeException("陀螺仪暂时无法读取：" + reading.note))
        else Result.success("当前电源策略下，陀螺仪采样频率约为 " + hz.roundToInt() + " Hz。 " + reading.note)
    }

'''
if gyroStart in vm:
    vm = region(vm, gyroStart, gyroEnd, gyroBody, "replace read-only gyro diagnostic")
elif "当前电源策略下，陀螺仪采样频率" not in vm:
    raise SystemExit("Gyro diagnostic anchor missing")

helper = '''    private fun isForegroundWhitelistedGame(): Boolean {
        val packageName = telemetryHub.foregroundPackage.value ?: return false
        return packageName == activeProfilePackage &&
            _installedGames.value.any { it.packageName == packageName && it.isOptimized }
    }

    private fun stopGameOnlyTools() {
        if (AutoTapService.isRunning.value) stopAutoTap()
        if (OverlayHudService.isHudRunning.value) {
            context.startService(Intent(context, OverlayHudService::class.java).apply {
                action = OverlayHudService.ACTION_STOP_HUD
            })
        }
        if (OverlayHudService.isCrosshairActive.value) {
            context.startService(Intent(context, OverlayHudService::class.java).apply {
                action = OverlayHudService.ACTION_TOGGLE_CROSSHAIR
            })
        }
    }

'''
helperAnchor = "    private suspend fun onForegroundChanged(pkg: String) {"
if helperAnchor in vm and "private fun isForegroundWhitelistedGame()" not in vm:
    vm = vm.replace(helperAnchor, helper + helperAnchor, 1)

vm = vm.replace(
    "                endGameSession(previousGamePackage)",
    "                stopGameOnlyTools()\n                endGameSession(previousGamePackage)"
)

oldTap = '''    fun startAutoTap(config: AutoTapService.Config) {
        when {'''
newTap = '''    fun startAutoTap(config: AutoTapService.Config) {
        if (!isForegroundWhitelistedGame()) {
            emitMessage("自动点击只允许在当前前台白名单游戏中启动；普通应用和视频播放器不会启用。")
            return
        }
        when {'''
if oldTap in vm:
    vm = vm.replace(oldTap, newTap, 1)
elif "自动点击只允许在当前前台白名单游戏中启动" not in vm:
    raise SystemExit("Auto Tap insertion point missing")

vm = vm.replace(
    "    fun toggleHudOverlay() {\n        if (!Settings.canDrawOverlays(context)) {",
    '''    fun toggleHudOverlay() {
        if (!OverlayHudService.isHudRunning.value && !isForegroundWhitelistedGame()) {
            emitMessage("实时性能悬浮窗只允许在当前前台白名单游戏中启动。")
            return
        }
        if (!Settings.canDrawOverlays(context)) {''',
    1
)
vm = vm.replace(
    "    fun toggleCrosshair() {\n        if (!Settings.canDrawOverlays(context)) {",
    '''    fun toggleCrosshair() {
        if (!OverlayHudService.isCrosshairActive.value && !isForegroundWhitelistedGame()) {
            emitMessage("游戏准星只允许在当前前台白名单游戏中显示。")
            return
        }
        if (!Settings.canDrawOverlays(context)) {''',
    1
)

vm_path.write_text(vm,encoding="utf-8")

# PerformanceEngine: global-performance setters fail closed; restore paths remain callable.
s=core.read_text(encoding="utf-8")

s=region(
    s,
    "    /** Lock screen refresh rate (e.g. 60 / 90 / 120 / 144 Hz). */",
    "    /** Restore the user's original (usually dynamic) refresh-rate behaviour. */",
    '''    /** Global refresh-rate writes are disabled in strict game-only isolation mode. */
    suspend fun lockRefreshRate(hz: Float): Result<String> =
        Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：禁止修改全局刷新率；请由 Android 与设备固件自行管理。"
        ))

''',
    "block global refresh setter"
)

s=region(
    s,
    "    /** Window / transition / animator scales (0.0 = instant, 1.0 = default). */",
    "    /** Restore the user's own animation scales. */",
    '''    /** Global animation scaling is locked in game-only mode; the restore path remains available. */
    suspend fun setWindowAnimationScale(scale: Float): Result<String> =
        Result.failure(UnsupportedOperationException(
            "为避免影响视频播放器和其他应用，已锁定全局窗口动画设置。"
        ))

''',
    "block global animation setter"
)

touch_start="    suspend fun setTouchLatencyBoost(enable: Boolean): Result<String> {"
if touch_start in s and "不再写入系统级触控设置" not in s:
    s=s.replace(touch_start,touch_start+'''
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不再写入系统级触控设置。"
            ))
        }''',1)

wifi_start="    suspend fun setWifiGamingOptimization(enable: Boolean): Result<String> {"
if wifi_start in s and "不再修改全局 Wi-Fi" not in s:
    s=s.replace(wifi_start,wifi_start+'''
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不再修改全局 Wi-Fi 省电或低延迟设置。"
            ))
        }''',1)

fixed_start="    suspend fun setFixedPerformanceMode(enable: Boolean): Result<String> {"
if fixed_start in s and "不允许开启系统级固定性能模式" not in s:
    s=s.replace(fixed_start,fixed_start+'''
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不允许开启系统级固定性能模式；设备调度与温控由固件管理。"
            ))
        }''',1)

battery_start="    suspend fun setBatteryThrottlingOff(enable: Boolean): Result<String> ="
battery_new='''    suspend fun setBatteryThrottlingOff(enable: Boolean): Result<String> {
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不再修改系统级省电策略。"
            ))
        }
        return runAll(
            "电池管理设置已恢复。",
            { restoreSetting("global", "low_power") },
            { restoreSetting("global", "adaptive_battery_management_enabled") }
        ).onSuccess { markApplied("battery", false) }
    }

'''
if battery_start in s:
    end=s.find("    /** Kill all cached background processes",s.find(battery_start))
    if end<0: raise SystemExit("Battery policy end marker missing")
    s=s[:s.find(battery_start)]+battery_new+s[end:]

dns_start="    suspend fun setPrivateDns(hostname: String?): Result<String> {"
if dns_start in s and "不允许修改影响所有应用的私人 DNS" not in s:
    s=s.replace(dns_start,dns_start+'''
        if (!hostname.isNullOrBlank()) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不允许修改影响所有应用的私人 DNS。"
            ))
        }''',1)

dnd_start="    suspend fun setGameDnd(enable: Boolean): Result<String> {"
if dnd_start in s and "不会修改系统级通知勿扰状态" not in s:
    s=s.replace(dnd_start,dnd_start+'''
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：游戏优化不会修改系统级通知勿扰状态。"
            ))
        }''',1)

phantom_start="    suspend fun setPhantomProcessProtection(enable: Boolean): Result<String> {"
if phantom_start in s and "不修改影响所有应用的后台进程限制" not in s:
    s=s.replace(phantom_start,phantom_start+'''
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不修改影响所有应用的后台进程限制。"
            ))
        }''',1)

kill_old='''    suspend fun killBackgroundApps(): Result<String> =
        exec("am kill-all", "系统已请求清理缓存后台进程。", "清理后台应用失败")'''
kill_new='''    suspend fun killBackgroundApps(): Result<String> =
        Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不会结束或清理其他应用的后台进程。"
        ))'''
s=s.replace(kill_old,kill_new)

trim_old='''    suspend fun trimSystemCaches(): Result<String> =
        exec("pm trim-caches 5000000000", "系统应用缓存整理命令已完成。", "整理系统缓存失败", 120_000L)'''
trim_new='''    suspend fun trimSystemCaches(): Result<String> =
        Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不会对所有应用执行全局缓存整理。"
        ))'''
s=s.replace(trim_old,trim_new)

freeze_anchor="    suspend fun setPackageFrozen(packageName: String, frozen: Boolean): Result<String> = runCatching {"
if freeze_anchor in s and "不允许冻结普通应用" not in s:
    s=s.replace(freeze_anchor,freeze_anchor+'''
        if (frozen) {
            throw UnsupportedOperationException(
                "已启用游戏隔离保护：不允许冻结普通应用；可使用恢复功能解冻旧记录。"
            )
        }''',1)

restrict_anchor="    suspend fun restrictBackgroundApp(packageName: String): Result<String> = runCatching {"
if restrict_anchor in s and "不限制其他应用的后台运行策略" not in s:
    s=s.replace(restrict_anchor,restrict_anchor+'''
        throw UnsupportedOperationException(
            "已启用游戏隔离保护：不限制其他应用的后台运行策略。"
        )''',1)

freezer_start="    suspend fun setCachedAppsFreezer(enable: Boolean): Result<String> {"
if freezer_start in s and "不再启用系统级缓存应用冻结" not in s:
    s=s.replace(freezer_start,freezer_start+'''
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不再启用系统级缓存应用冻结。"
            ))
        }''',1)

cached_limit="    suspend fun setCachedProcessLimit(enable: Boolean): Result<String> {"
if cached_limit in s and "不再修改全局后台进程上限" not in s:
    s=s.replace(cached_limit,cached_limit+'''
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不再修改全局后台进程上限。"
            ))
        }''',1)


# Utility commands that could change global power state or other apps are restore/read-only only.
s = s.replace(
    'suspend fun turnOffBatterySaver(): Result<Unit> = putSetting("global", "low_power", "0")',
    '''suspend fun turnOffBatterySaver(): Result<Unit> =
        Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：检测工具不会更改系统级省电模式。"
        ))'''
)

storageStart = "    suspend fun runStorageMaintenance(): Result<String> = runAll("
storageEnd = "    // ------------------------------------------------------------------------------------------\n    // Per-app tuning"
if storageStart in s:
    s = region(
        s,
        storageStart,
        storageEnd,
        '''    suspend fun runStorageMaintenance(): Result<String> =
        Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不触发全系统存储维护或其他应用的后台代码优化。"
        ))

''',
        "disable global storage maintenance"
    )
elif "不触发全系统存储维护" not in s:
    raise SystemExit("Storage maintenance method anchor missing")

# Global display-composition and UI settings are restore-only.
blurSig = "    suspend fun setWindowBlurDisabled(enable: Boolean): Result<String> {"
if blurSig in s and "不再修改全局窗口合成设置" not in s:
    s = s.replace(blurSig, blurSig + '''
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不再修改全局窗口合成设置。"
            ))
        }''', 1)


# Recheck the foreground/whitelist predicate immediately before each shell write,
# because foreground state can change while game-mode capability information is read.
before_mode_command = '''        val command = shell.execute("cmd game mode $mode $packageName")'''
guarded_mode_command = '''        if (!shouldApply()) {
            if (!alreadyTracked) prefs.edit().remove(originalKey).apply()
            return@withLock Result.failure(IllegalStateException(
                "游戏前台或白名单状态已变化；已在写入前取消过期请求。"
            ))
        }
        val command = shell.execute("cmd game mode $mode $packageName")'''
if before_mode_command in s:
    s = s.replace(before_mode_command, guarded_mode_command, 1)
elif "已在写入前取消过期请求" not in s:
    raise SystemExit("Game Mode pre-write guard insertion point missing")

before_restore_command = '''        val command = shell.execute("cmd game mode $originalMode $packageName")'''
guarded_restore_command = '''        if (!shouldReset()) {
            return@withLock Result.success("游戏会话已变化；已在恢复写入前取消过期请求。")
        }
        val command = shell.execute("cmd game mode $originalMode $packageName")'''
if before_restore_command in s:
    s = s.replace(before_restore_command, guarded_restore_command, 1)
elif "已在恢复写入前取消过期请求" not in s:
    raise SystemExit("Game Mode restore pre-write guard insertion point missing")


# Block the remaining legacy system-wide settings. Their restore paths remain available.
s = region(
    s,
    "    /** Screen stays on while plugged in (AC + USB + wireless). */",
    "    /** Custom screen-off timeout; null restores the user's own value. */",
    '''    /** Global screen-awake changes are disabled; restoring the original value remains supported. */
    suspend fun setStayAwakeWhileCharging(enable: Boolean): Result<String> =
        if (enable) Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不修改系统级屏幕常亮设置。"
        )) else flagged("stayawake", false) {
            runAll("充电时的屏幕行为已恢复。", { restoreSetting("global", "stay_on_while_plugged_in") })
        }

''',
    "lock global stay-awake"
)

s = region(
    s,
    "    /** Custom screen-off timeout; null restores the user's own value. */",
    "    /** Locks rotation to landscape (games that don't rotate cleanly on their own). */",
    '''    /** System screen timeout is restore-only in strict game isolation mode. */
    suspend fun setScreenTimeout(ms: Int?): Result<String> =
        if (ms != null) Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不修改系统级屏幕休眠时间。"
        )) else flagged("timeout", false) {
            runAll("屏幕休眠时间已恢复。", { restoreSetting("system", "screen_off_timeout") })
        }

''',
    "lock global screen timeout"
)

s = region(
    s,
    "    /** Locks rotation to landscape (games that don't rotate cleanly on their own). */",
    "    /** Stops background Bluetooth scans and the always-on cellular link while on Wi-Fi. */",
    '''    /** System rotation is restore-only; the game app controls its own supported orientation. */
    suspend fun setLandscapeLock(enable: Boolean): Result<String> =
        if (enable) Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不强制改变系统屏幕方向。"
        )) else flagged("landscape", false) {
            runAll(
                "自动旋转设置已恢复。",
                { restoreSetting("system", "accelerometer_rotation") },
                { restoreSetting("system", "user_rotation") }
            )
        }

''',
    "lock global landscape"
)

s = region(
    s,
    "    /** Stops background Bluetooth scans and the always-on cellular link while on Wi-Fi. */",
    "    /** Touch dots + coordinate bar. Handy for finding Auto Tap X/Y. */",
    '''    /** Global radio policy is restore-only; no Bluetooth or mobile-data setting is changed. */
    suspend fun setRadioQuiet(enable: Boolean): Result<String> =
        if (enable) Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不修改全局蓝牙扫描或移动网络策略。"
        )) else flagged("radio", false) {
            runAll(
                "无线网络后台行为已恢复。",
                { restoreSetting("global", "ble_scan_always_enabled") },
                { restoreSetting("global", "mobile_data_always_on") }
            )
        }

''',
    "lock global radio"
)

s = region(
    s,
    "    /** Touch dots + coordinate bar. Handy for finding Auto Tap X/Y. */",
    "    // ---- Visuals ----",
    '''    /** System touch-coordinate overlays are restore-only and are never enabled by game tools. */
    suspend fun setTouchOverlay(enable: Boolean): Result<String> =
        if (enable) Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不在其他应用中显示系统级触控坐标。"
        )) else flagged("touchoverlay", false) {
            runAll(
                "触控位置显示已关闭。",
                { restoreSetting("system", "show_touches") },
                { restoreSetting("system", "pointer_location") }
            )
        }

''',
    "lock global touch overlay"
)

s = region(
    s,
    "    suspend fun setNightLight(enable: Boolean)",
    "    /** Monochrome display:",
    '''    suspend fun setNightLight(enable: Boolean): Result<String> =
        if (enable) Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不修改系统级护眼显示策略。"
        )) else flagged("nightlight", false) {
            runAll("夜间护眼模式已恢复。", { restoreSetting("secure", "night_display_activated") })
        }

''',
    "lock global night light"
)

s = region(
    s,
    "    /** Monochrome display:",
    "    /** Extra Dim (Android 12+),",
    '''    /** System grayscale is restore-only; XZ never changes display colour for other apps. */
    suspend fun setGrayscale(enable: Boolean): Result<String> =
        if (enable) Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不修改系统级屏幕颜色策略。"
        )) else flagged("grayscale", false) {
            runAll(
                "屏幕颜色设置已恢复。",
                { restoreSetting("secure", "accessibility_display_daltonizer_enabled") },
                { restoreSetting("secure", "accessibility_display_daltonizer") }
            )
        }

''',
    "lock global grayscale"
)

s = region(
    s,
    "    /** Extra Dim (Android 12+),",
    "    /** System font scale 0.7-1.5;",
    '''    /** System Extra Dim is restore-only in game isolation mode. */
    suspend fun setExtraDim(level: Int?): Result<String> =
        if (level != null) Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不修改系统级额外调暗设置。"
        )) else flagged("dim", false) {
            runAll(
                "额外调暗已恢复。",
                { restoreSetting("secure", "reduce_bright_colors_activated") },
                { restoreSetting("secure", "reduce_bright_colors_level") }
            )
        }

''',
    "lock global extra dim"
)

s = region(
    s,
    "    /** System font scale 0.7-1.5;",
    "    /** Forces the dark theme (Android 10+);",
    '''    /** System font scaling is restore-only in game isolation mode. */
    suspend fun setFontScale(scale: Float?): Result<String> =
        if (scale != null) Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不修改系统级字体比例。"
        )) else flagged("font", false) {
            runAll("系统字体大小已恢复。", { restoreSetting("system", "font_scale") })
        }

''',
    "lock global font scale"
)

s = region(
    s,
    "    /** Forces the dark theme (Android 10+);",
    "    // ------------------------------------------------------------------------------------------\n    // State read-back & global restore",
    '''    /** System dark-theme changes are restore-only in strict game isolation mode. */
    suspend fun setForceDark(enable: Boolean): Result<String> {
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不修改系统级深色主题。"
            ))
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Result.failure(UnsupportedOperationException("恢复旧版深色主题设置需要 Android 10 或更新版本"))
        }
        val original = prefs.getString("uimode_orig", "auto") ?: "auto"
        return exec("cmd uimode night $original", "系统原有主题设置已恢复。", "恢复系统主题失败")
            .onSuccess { markApplied("forcedark", false) }
    }

''',
    "lock global force dark"
)

s = region(
    s,
    "    suspend fun setAdaptiveBrightnessOff(enable: Boolean)",
    "    /** Shows Android's refresh-rate overlay",
    '''    /** Global adaptive brightness is restore-only in game isolation mode. */
    suspend fun setAdaptiveBrightnessOff(enable: Boolean): Result<String> =
        if (enable) Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不修改影响所有应用的自动亮度设置。"
        )) else flagged("brightness", false) {
            runAll("自动亮度设置已恢复。", { restoreSetting("system", "screen_brightness_mode") })
        }

''',
    "lock global adaptive brightness"
)

s = region(
    s,
    "    /** Shows Android's refresh-rate overlay",
    "    /**\n     * Thermal protection remains under the device firmware's control.",
    '''    /** Global refresh-rate overlay is restore-only in game isolation mode. */
    suspend fun setShowRefreshRate(enable: Boolean): Result<String> =
        if (enable) Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不在其他应用界面显示系统级刷新率浮层。"
        )) else flagged("showhz", false) {
            runAll("屏幕刷新率显示设置已恢复。", { restoreSetting("system", "show_refresh_rate") })
        }

''',
    "lock global refresh overlay"
)

core.write_text(s,encoding="utf-8")

# Restore a complete, prebuilt 7.3 dashboard. Do not slice source ranges at build time.
reference_dashboard = Path(__file__).resolve().parent / "references" / "DashboardScreen_full_baseline.kt"
if not reference_dashboard.is_file():
    raise SystemExit("Complete DashboardScreen reference is missing")
dashboard.write_text(reference_dashboard.read_text(encoding="utf-8"), encoding="utf-8")

# Run the idempotent Chinese-label sweep after restoring the complete dashboard.
sweep_script = Path(__file__).resolve().parent / "patch_chinese_ui_sweep.py"
subprocess.run([sys.executable, str(sweep_script), str(project)], check=True)

d=dashboard.read_text(encoding="utf-8")
d=d.replace('text = "HyperBoost",', 'text = "XZ 模式 7.3",', 1)
d=d.replace('"Thanks for supporting HyperBoost!"', '"感谢支持 XZ 模式！"')
required_components = [
    "fun GamingTuningSection(",
    "fun AdvancedTuningSection(",
    "fun ActionTile(",
    "fun EasyToggleCard(",
    "fun ShizukuStatusBanner(",
    "fun LiveTelemetrySection(",
    "fun HudControlsCard(",
    "fun GameLauncherSection(",
    "private fun GameModeDialog(",
    "fun CrosshairConfigDialog(",
    "fun AdbGuideDialog("
]
for component in required_components:
    if component not in d:
        raise SystemExit("Dashboard component missing from restored source: " + component)
dashboard.write_text(d,encoding="utf-8")

# Improve chip page visual hierarchy and keep every visible title Chinese.
page=page_path.read_text(encoding="utf-8")
page=page.replace("GAME ONLY · 游戏白名单隔离","仅游戏生效 · 白名单隔离")
page=page.replace("骁龙 7 Gen 3 专属性能中心","骁龙 7 Gen 3 · 7.3 性能中心")
page=page.replace("整机处理器频率实测：","整机处理器频率：")
page_path.write_text(page,encoding="utf-8")

# Final source assertions.
vm=vm_path.read_text(encoding="utf-8")
if "private suspend fun applyXzModeBundle()" in vm:
    raise SystemExit("Legacy global XZ function remains")
if "performanceEngine.lockRefreshRate(" in vm:
    raise SystemExit("ViewModel still writes global refresh rate")
if "private suspend fun applyXzModeBundle(game: GameProfile)" not in vm:
    raise SystemExit("Package-scoped XZ apply method missing")
s=core.read_text(encoding="utf-8")
if "已启用游戏隔离保护：禁止修改全局刷新率" not in s:
    raise SystemExit("Engine global refresh guard missing")
if "已启用游戏隔离保护：不再写入系统级触控设置" not in s:
    raise SystemExit("Engine touch guard missing")
print("Strict game-only hardening completed.")
