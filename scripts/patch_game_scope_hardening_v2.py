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

core.write_text(s,encoding="utf-8")

# Restore the last known-complete dashboard source before editing one bounded section.
reference_dashboard = Path(__file__).resolve().parent / "references" / "DashboardScreen_full_baseline.kt"
if not reference_dashboard.is_file():
    raise SystemExit("Complete DashboardScreen reference is missing")
dashboard.write_text(reference_dashboard.read_text(encoding="utf-8"), encoding="utf-8")
# Re-run the idempotent Chinese-label sweep after restoring the reference source.
sweep_script = Path(__file__).resolve().parent / "patch_chinese_ui_sweep.py"
subprocess.run([sys.executable, str(sweep_script), str(project)], check=True)

# Replace only the quick-performance section; all subsequent Compose components remain intact.
d=dashboard.read_text(encoding="utf-8")
d=d.replace('text = "HyperBoost",', 'text = "XZ 模式 7.3",', 1)
d=d.replace('"Thanks for supporting HyperBoost!"', '"感谢支持 XZ 模式！"')
start=d.find("@Composable\nfun EasyEnableOptimizationSection(")
if start<0: raise SystemExit("EasyEnableOptimizationSection start missing")
next_comp=d.find("\n@Composable\nfun GamingTuningSection(",start)
if next_comp<0: raise SystemExit("GamingTuningSection boundary after quick section missing")
signature_end=d.find(") {",start)
if signature_end<0 or signature_end>next_comp: raise SystemExit("Quick section signature malformed")
signature=d[start:signature_end+1]
new_body=''' {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(
            title = "游戏专属性能控制",
            trailing = "严格白名单隔离"
        )
        HbCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = NeonGreen)
                    Text(
                        "仅当前前台白名单游戏可启用加速",
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
                Text(
                    "XZ 7.3 只向已加入白名单且处于前台的游戏包发送 Android Game Mode 请求和经核验的 ART 指令。离开游戏或移出白名单后，立即停止请求并恢复该游戏原模式。",
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        HbCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("其他应用隔离保护", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                Text(
                    "全局刷新率、Vulkan、SurfaceFlinger、系统触控、窗口动画、Wi-Fi、省电模式、固定性能模式、私人 DNS 和后台清理均不会由 XZ 游戏加速启用。相关全局性能开关已锁定为恢复优先，避免影响视频播放、桌面和普通应用。",
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        HbCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("系统显示由设备管理", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                Text(
                    "屏幕刷新率、图形渲染器和温控由 Android 与设备固件自行管理。XZ 不写入全局刷新率或 CPU/GPU 频率节点，不关闭固件温控。",
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}'''
d=d[:start]+signature+new_body+d[next_comp]
for required_component in [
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
]:
    if required_component not in d:
        raise SystemExit("Dashboard component was lost during patch: " + required_component)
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
