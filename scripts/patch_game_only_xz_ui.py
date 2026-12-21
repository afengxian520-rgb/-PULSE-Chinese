#!/usr/bin/env python3
"""Convert XZ one-tap to game-only, stop automatic global interventions, and polish the UI."""
from pathlib import Path
import argparse

p = argparse.ArgumentParser()
p.add_argument("project_dir", type=Path)
project = p.parse_args().project_dir
ui = project / "app/src/main/java/com/hyperboost/engine/ui"
vm_path = ui / "MainViewModel.kt"
dashboard_path = ui / "DashboardScreen.kt"
page_path = ui / "Snapdragon7Gen3PerformancePage.kt"
vm = vm_path.read_text(encoding="utf-8")

def replace_region(source, start, end, replacement, label):
    a = source.find(start)
    if a < 0:
        raise SystemExit(label + ": start anchor missing")
    b = source.find(end, a + len(start))
    if b < 0:
        raise SystemExit(label + ": end anchor missing")
    return source[:a] + replacement + source[b:]

vm = vm.replace("const val XZ_MODE_STEPS = 5", "const val XZ_MODE_STEPS = 1")

active_field = "    @Volatile private var activeProfilePackage: String? = null"
if active_field in vm and "private var xzBoostPackage: String? = null" not in vm:
    vm = vm.replace(active_field, active_field + "\n    @Volatile private var xzBoostPackage: String? = null", 1)

vm = replace_region(
    vm,
    "    /** Count the five video-safe modules enabled by the one-tap XZ preset. */",
    "    /** Package whose profile is currently applied",
    '''    /** XZ one-tap represents one verified package-scoped Game Mode request. */
    val xzActiveModulesCount: StateFlow<Int> = combine(listOf(_isMasterTurboActive)) { values: Array<Boolean> ->
        if (values.firstOrNull() == true) 1 else 0
    }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

''',
    "replace XZ counter"
)

migration = '''    /** Restore legacy system-wide XZ values once; new XZ mode never changes global settings. */
    private suspend fun migrateLegacyGlobalXzPreset() {
        if (modePrefs.getBoolean("xz_game_scope_migration_v1", false)) return
        val failures = mutableListOf<String>()
        if (modePrefs.getBoolean(PREF_XZ_MODE_ACTIVE, false)) {
            suspend fun restore(label: String, action: suspend () -> Result<String>) {
                action().onFailure { failures += label + "：" + it.message }
            }
            restore("恢复原窗口动画") { performanceEngine.restoreWindowAnimationScale() }
            restore("恢复原触控设置") { performanceEngine.setTouchLatencyBoost(false) }
            restore("恢复原 Wi-Fi 设置") { performanceEngine.setWifiGamingOptimization(false) }
            restore("关闭旧版固定性能请求") { performanceEngine.setFixedPerformanceMode(false) }
            restore("恢复原电池策略") { performanceEngine.setBatteryThrottlingOff(false) }
            restore("恢复旧版全局渲染设置") { performanceEngine.forceVulkanRenderer(false) }
            restore("恢复旧版合成设置") { performanceEngine.setSurfaceFlingerLowLatency(false) }
        }
        if (modePrefs.getBoolean("global_high_refresh_active", false) || _isGlobalHighRefreshActive.value) {
            performanceEngine.resetRefreshRate().onFailure { failures += "恢复原屏幕刷新率：" + it.message }
        }
        _isGlobalHighRefreshActive.value = false
        _isMasterTurboActive.value = false
        xzBoostPackage = null
        if (failures.isEmpty()) {
            modePrefs.edit()
                .putBoolean(PREF_XZ_MODE_ACTIVE, false)
                .putBoolean("global_high_refresh_active", false)
                .remove("global_high_refresh_previous_hz")
                .putBoolean("xz_game_scope_migration_v1", true)
                .apply()
            _userFeedbackMessage.emit("旧版全局 XZ 设置已迁移恢复；现在的一键加速只作用于前台白名单游戏。")
        } else {
            // Keep the old flags so the next Shizuku authorization retries the remaining restores.
            _userFeedbackMessage.emit("旧版全局设置有部分未能恢复，将在下次 Shizuku 授权后重试：" + failures.first())
        }
    }

'''
anchor = "    /** Re-reads the real device state each time Shizuku becomes authorized (survives app restarts). */"
if anchor not in vm:
    raise SystemExit("Shizuku sync anchor missing")
if "private suspend fun migrateLegacyGlobalXzPreset()" not in vm:
    vm = vm.replace(anchor, migration + anchor, 1)

vm = vm.replace(
    '''                if (status == ShizukuManager.ShizukuStatus.AUTHORIZED) {
                    performanceEngine.restoreUnsafeGraphicsOverrides(''',
    '''                if (status == ShizukuManager.ShizukuStatus.AUTHORIZED) {
                    migrateLegacyGlobalXzPreset()
                    performanceEngine.restoreUnsafeGraphicsOverrides(''',
    1
)
vm = vm.replace(
    '''                    if (_isGlobalHighRefreshActive.value) ensureGlobalHighRefreshApplied()
''',
    ''
)
vm = vm.replace(
    '''            if (_isGlobalHighRefreshActive.value && shizukuStatus.value == ShizukuManager.ShizukuStatus.AUTHORIZED) {
                viewModelScope.launch { ensureGlobalHighRefreshApplied() }
            }
''',
    ''
)

old_master = '''        val xzWasEnabled = modePrefs.getBoolean(PREF_XZ_MODE_ACTIVE, false)
        val xzHasPendingChanges = performanceEngine.hasPendingXzModeChanges(includeRefreshRate = !_isGlobalHighRefreshActive.value)
        _isMasterTurboActive.value = xzWasEnabled && (anyXzModuleActive || xzHasPendingChanges)
        if (xzWasEnabled && !anyXzModuleActive && !xzHasPendingChanges) {
            modePrefs.edit().putBoolean(PREF_XZ_MODE_ACTIVE, false).apply()
        }'''
new_master = '''        // The XZ master reflects only a live foreground whitelisted game session.
        _isMasterTurboActive.value = xzBoostPackage != null &&
            xzBoostPackage == activeProfilePackage &&
            _installedGames.value.any { it.packageName == xzBoostPackage && it.isOptimized }'''
if old_master not in vm:
    raise SystemExit("Global XZ master derivation block not found")
vm = vm.replace(old_master, new_master, 1)

xz_methods = '''    fun toggleXzMode() = launchBoostTask {
        val foregroundPackage = telemetryHub.foregroundPackage.value
        val game = _installedGames.value.firstOrNull {
            it.packageName == foregroundPackage && it.isOptimized
        }
        if (game == null) {
            _userFeedbackMessage.emit("XZ 游戏专属加速仅对当前前台白名单游戏生效；没有修改任何系统级设置。")
            return@launchBoostTask
        }
        if (activeProfilePackage != game.packageName) {
            onForegroundChanged(game.packageName)
        }
        if (activeProfilePackage != game.packageName) {
            _userFeedbackMessage.emit("尚未确认当前游戏会话；本次未执行任何性能修改。")
            return@launchBoostTask
        }
        if (_isMasterTurboActive.value && xzBoostPackage == game.packageName) {
            disableGameScopedXzBoost(game)
        } else {
            applyXzModeBundle(game)
        }
    }

    private suspend fun applyXzModeBundle(game: GameProfile) {
        val packageName = game.packageName
        val requestEpoch = gameModeRequestEpoch
        val requestedMode = if (_isSnapdragonProfileActive.value && isSnapdragon7Gen3) {
            Snapdragon7Gen3Policy.recommendedGameMode(_telemetryState.value.thermalStatus, "performance")
        } else {
            "performance"
        }
        performanceEngine.setAndroidGameMode(packageName, requestedMode, shouldApply = {
            requestEpoch == gameModeRequestEpoch &&
                activeProfilePackage == packageName &&
                telemetryHub.foregroundPackage.value == packageName &&
                _installedGames.value.any { it.packageName == packageName && it.isOptimized }
        }).onSuccess {
            xzBoostPackage = packageName
            _isMasterTurboActive.value = true
            modePrefs.edit().putBoolean(PREF_XZ_MODE_ACTIVE, true).apply()
            _userFeedbackMessage.emit("XZ 游戏加速已确认：仅对 " + game.appName + " 请求 " + requestedMode + " 模式；没有修改其他应用或全局设置。")
        }.onFailure {
            xzBoostPackage = null
            _isMasterTurboActive.value = false
            modePrefs.edit().putBoolean(PREF_XZ_MODE_ACTIVE, false).apply()
            _userFeedbackMessage.emit("未能启用 " + game.appName + " 的游戏专属模式：" + it.message)
        }
    }

    private suspend fun disableGameScopedXzBoost(game: GameProfile) {
        val packageName = game.packageName
        // Invalidate any queued profile/thermal write before the restore is serialized.
        gameModeRequestEpoch += 1L
        val requestEpoch = gameModeRequestEpoch
        _isSnapdragonProfileActive.value = false
        modePrefs.edit().putBoolean("snapdragon_7_gen_3_profile_active", false).apply()
        lastSnapdragonThermalMode = null
        lastSnapdragonThermalModePackage = null
        lastSnapdragonThermalAttemptPackage = null
        lastSnapdragonThermalAttemptMode = null
        lastSnapdragonThermalAttemptAtMs = 0L
        performanceEngine.resetAndroidGameMode(packageName, shouldReset = {
            requestEpoch == gameModeRequestEpoch &&
                activeProfilePackage == packageName &&
                telemetryHub.foregroundPackage.value == packageName &&
                _installedGames.value.any { it.packageName == packageName && it.isOptimized }
        }).onSuccess {
            xzBoostPackage = null
            _isMasterTurboActive.value = false
            modePrefs.edit().putBoolean(PREF_XZ_MODE_ACTIVE, false).apply()
            _userFeedbackMessage.emit("已关闭 " + game.appName + " 的 XZ 游戏加速，并恢复其操作前的游戏模式。")
        }.onFailure {
            _userFeedbackMessage.emit("关闭 " + game.appName + " 游戏加速时未能确认恢复：" + it.message)
        }
    }

'''
vm = replace_region(
    vm,
    "    fun toggleXzMode() = launchBoostTask {",
    "    /** One-tap game boost is strictly package-scoped",
    xz_methods,
    "replace XZ toggle"
)

# Disabling the chip strategy also invalidates pending thermal-mode writes.
needle_disable = "    fun disableSnapdragon7Gen3Profile() = launchBoostTask {\\n        _isSnapdragonProfileActive.value = false"
replacement_disable = "    fun disableSnapdragon7Gen3Profile() = launchBoostTask {\\n        gameModeRequestEpoch += 1L\\n        _isSnapdragonProfileActive.value = false"
if needle_disable not in vm:
    raise SystemExit("Snapdragon disable function anchor missing")
vm = vm.replace(needle_disable, replacement_disable, 1)

vm = vm.replace(
    '''            if (previousGamePackage != null) {
                activeProfilePackage = null''',
    '''            if (previousGamePackage != null) {
                if (xzBoostPackage == previousGamePackage) {
                    xzBoostPackage = null
                    _isMasterTurboActive.value = false
                    modePrefs.edit().putBoolean(PREF_XZ_MODE_ACTIVE, false).apply()
                }
                activeProfilePackage = null'''
)

vm = vm.replace(
    '''        modePrefs.edit().putBoolean(PREF_XZ_MODE_ACTIVE, false).apply()
        sessionApplied.clear()''',
    '''        modePrefs.edit()
            .putBoolean(PREF_XZ_MODE_ACTIVE, false)
            .putBoolean("global_high_refresh_active", false)
            .remove("global_high_refresh_previous_hz")
            .apply()
        xzBoostPackage = null
        _isMasterTurboActive.value = false
        _isGlobalHighRefreshActive.value = false
        sessionApplied.clear()''',
    1
)

global_toggle = '''    fun toggleGlobalHighRefresh() = launchBoostTask {
        performanceEngine.resetRefreshRate().getOrThrow()
        _isGlobalHighRefreshActive.value = false
        modePrefs.edit()
            .putBoolean("global_high_refresh_active", false)
            .remove("global_high_refresh_previous_hz")
            .apply()
        _selectedRefreshRate.value = telemetryHub.telemetry.value.refreshRateHz
        _userFeedbackMessage.emit("全局刷新率锁定已停用；交由系统自适应管理，避免干预视频和其他应用。")
    }

'''
vm = replace_region(
    vm,
    "    fun toggleGlobalHighRefresh() = launchBoostTask {",
    "    private suspend fun ensureGlobalHighRefreshApplied()",
    global_toggle,
    "replace global refresh control"
)
ensure = '''    private suspend fun ensureGlobalHighRefreshApplied() {
        // Compatibility method is restore-only. It never reapplies a global refresh request.
        if (_isGlobalHighRefreshActive.value) {
            performanceEngine.resetRefreshRate()
            _isGlobalHighRefreshActive.value = false
            modePrefs.edit().putBoolean("global_high_refresh_active", false)
                .remove("global_high_refresh_previous_hz").apply()
        }
    }

'''
vm = replace_region(
    vm,
    "    private suspend fun ensureGlobalHighRefreshApplied()",
    "    fun setPrivateDns(",
    ensure,
    "disable refresh reapply"
)

guard = '''    private suspend fun guardTick(t: TelemetryState) {
        val cpu = t.cpuTempCelsius
        val gpu = t.gpuTempCelsius
        val bat = t.batteryTempCelsius
        val lowBattery = t.batteryPercent in 0..GUARD_LOW_BATTERY_PCT && !t.isCharging
        val hot = (cpu != null && cpu >= GUARD_CPU_HOT_C) ||
            (gpu != null && gpu >= GUARD_GPU_HOT_C) ||
            (bat != null && bat >= GUARD_BATTERY_HOT_C)
        val cool = (cpu == null || cpu <= GUARD_CPU_COOL_C) &&
            (gpu == null || gpu <= GUARD_GPU_COOL_C) &&
            (bat == null || bat <= GUARD_BATTERY_COOL_C)

        // Only recover a legacy cap from an older build. Never create a new global refresh override.
        if (guardRestoreHz != null && cool && !lowBattery) releaseRefreshCap()

        val now = System.currentTimeMillis()
        if ((hot || lowBattery) && now - lastAutoCleanMs > GUARD_CLEAN_COOLDOWN_MS) {
            lastAutoCleanMs = now
            val reason = if (hot) "设备温度偏高" else "电量偏低"
            _userFeedbackMessage.emit(reason + "；稳定性保护仅监测状态，不修改全局刷新率、不结束其他应用。")
        }
        val freePct = if (t.ramTotalMb > 0) {
            (t.ramTotalMb - t.ramUsedMb) * 100f / t.ramTotalMb
        } else 100f
        if (activeProfilePackage != null && freePct < GUARD_LOW_RAM_FREE_PCT &&
            now - lastAutoCleanMs > GUARD_CLEAN_COOLDOWN_MS
        ) {
            lastAutoCleanMs = now
            _userFeedbackMessage.emit("游戏运行期间可用内存约 " + freePct.toInt() + "%；为保护其他应用，不自动清理或结束后台进程。")
        }
    }

'''
vm = replace_region(
    vm,
    "    private suspend fun guardTick(t: TelemetryState) {",
    "    private suspend fun releaseRefreshCap()",
    guard,
    "replace Stability Guard"
)

session_noop = '''    private suspend fun startGameSession() {
        _userFeedbackMessage.emit("自动系统级游戏会话动作已停用；游戏优化只使用当前白名单包的游戏模式。")
    }

'''
if "private suspend fun startGameSession()" in vm:
    vm = replace_region(
        vm,
        "    private suspend fun startGameSession()",
        "    /** Restores the previous game's package mode",
        session_noop,
        "disable automatic global game-session actions"
    )

vm = vm.replace(
    '''        _isSnapdragonProfileActive.value = false
        modePrefs.edit().putBoolean("snapdragon_7_gen_3_profile_active", false).apply()
        lastSnapdragonThermalMode = null''',
    '''        _isSnapdragonProfileActive.value = false
        modePrefs.edit().putBoolean("snapdragon_7_gen_3_profile_active", false).apply()
        if (xzBoostPackage == activeProfilePackage) {
            xzBoostPackage = null
            _isMasterTurboActive.value = false
            modePrefs.edit().putBoolean(PREF_XZ_MODE_ACTIVE, false).apply()
        }
        lastSnapdragonThermalMode = null''',
    1
)

vm_path.write_text(vm, encoding="utf-8")

dashboard = dashboard_path.read_text(encoding="utf-8")
refresh_start = dashboard.find('        EasyToggleCard(\n            title = "全局高刷 · 持续请求 120Hz",')
if refresh_start >= 0:
    refresh_end = dashboard.find("\n        )", refresh_start)
    if refresh_end < 0:
        raise SystemExit("Global refresh UI end anchor missing")
    refresh_end += len("\n        )")
    new_card = '''        HbCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("全局刷新率锁定已停用", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(
                    "XZ 不再强制修改系统刷新率。屏幕刷新由 Android 与设备固件自行管理，避免干预视频播放器和其他应用。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }'''
    dashboard = dashboard[:refresh_start] + new_card + dashboard[refresh_end:]
elif "全局刷新率锁定已停用" not in dashboard:
    raise SystemExit("Global refresh UI card not found")

dashboard = dashboard.replace(
    'title = "触控响应优化（系统级）"',
    'title = "触控响应优化（系统级·手动）"'
)
dashboard = dashboard.replace(
    'title = "Wi-Fi 低延迟模式（系统级）"',
    'title = "Wi-Fi 低延迟模式（系统级·手动）"'
)
dashboard = dashboard.replace('"视频播放兼容性保护"', '"游戏隔离与视频兼容保护"')
dashboard = dashboard.replace(
    '"全局 Vulkan 和 SurfaceFlinger 覆写已停用，因为它们会影响整个显示合成链路，包括视频播放器。自动游戏档案只请求按应用生效的 Android 游戏模式；XZ 的常规触控、动画、Wi-Fi 和电源控制仍属于系统级设置。"',
    '"游戏加速只向当前前台白名单游戏发送按包名的 Android 游戏模式和 ART 指令。全局 Vulkan、SurfaceFlinger、刷新率、温控和后台清理不会由游戏加速触发。触控、动画和 Wi-Fi 开关是独立手动系统设置，启用后会影响其他应用，不属于游戏加速。"'
)
dashboard = dashboard.replace('text = "XZ 模式",', 'text = "XZ 游戏专属加速",', 1)
dashboard = dashboard.replace(
    'text = if (isActive) "已启用 $shownCount/$safeTotal 个设备支持的优化模块" else "一键应用设备支持的优化；不支持的项目会跳过并反馈",',
    'text = if (isActive) "仅对当前前台白名单游戏生效；不修改系统级设置" else "仅为前台白名单游戏请求性能模式；普通应用与视频播放器不受影响",'
)
dashboard_path.write_text(dashboard, encoding="utf-8")

page = page_path.read_text(encoding="utf-8")
if "import androidx.compose.ui.graphics.Brush" not in page:
    page = page.replace(
        "import androidx.compose.ui.Alignment\n",
        "import androidx.compose.ui.Alignment\nimport androidx.compose.ui.graphics.Brush\nimport androidx.compose.ui.graphics.Color\nimport androidx.compose.foundation.background\n",
        1
    )
page = page.replace(
    '''        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)),
            shape = RoundedCornerShape(22.dp)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {''',
    '''        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF10283A)),
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(listOf(Color(0xFF153B55), Color(0xFF102333))))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "GAME ONLY · 游戏白名单隔离",
                    color = NeonGreen,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp
                )'''
)
page = page.replace(
    '"芯片识别通过后，策略只对你手动加入白名单的游戏生效。CPU/GPU 频率仍由 Android 与厂商调度器管理，不写入未经验证的频率节点。"',
    '"只在游戏位于前台且已加入白名单时，才会为该游戏包请求性能模式。不会写入全局图形、刷新率、CPU/GPU 频率或系统温控设置；视频播放器、桌面和普通应用不参与。"'
)
page = page.replace(
    'colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.58f))',
    'colors = CardDefaults.cardColors(containerColor = Color(0xFF132B3B))'
)
page_path.write_text(page, encoding="utf-8")

print("XZ is now game-only; legacy global preset is restored once, stability is read-only, and the game page is restyled.")
