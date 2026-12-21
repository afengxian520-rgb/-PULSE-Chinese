// app/src/main/java/com/hyperboost/engine/ui/MainViewModel.kt
package com.hyperboost.engine.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.PowerManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyperboost.engine.core.EngineState
import com.hyperboost.engine.core.PerformanceEngine
import com.hyperboost.engine.core.RefreshRatePolicy
import com.hyperboost.engine.core.ChipsetProfileDetector
import com.hyperboost.engine.core.Snapdragon7Gen3Policy
import com.hyperboost.engine.core.ShizukuManager
import com.hyperboost.engine.services.MacroAutomationService
import com.hyperboost.engine.services.AutoTapService
import com.hyperboost.engine.services.OverlayHudService
import com.hyperboost.engine.telemetry.GyroProbe
import com.hyperboost.engine.telemetry.TelemetryHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Main ViewModel coordinating state for Shizuku, rootless performance modules,
 * live telemetry, per-game profiles, and HUD overlay services.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "MainViewModel"
        const val TOTAL_BOOSTERS = 10
        const val XZ_MODE_STEPS = 1
        private const val PREF_XZ_MODE_ACTIVE = "xz_mode_active"

        /** Choices for the level cards (index 0 = off / user's own value). */
        val FONT_STEPS: List<Float?> = listOf(null, 0.85f, 1.15f, 1.3f)
        val DIM_STEPS: List<Int?> = listOf(null, 25, 50, 75)
        val TIMEOUT_STEPS: List<Int?> = listOf(null, 60_000, 300_000, 900_000)

        /** Stability Guard thresholds (the app-level 60 Hz cap is skipped when Global High Refresh is explicitly enabled). */
        const val STABILITY_CHECK_MS = 5_000L
        const val GUARD_CPU_HOT_C = 55f
        const val GUARD_CPU_COOL_C = 48f
        const val GUARD_GPU_HOT_C = 58f
        const val GUARD_GPU_COOL_C = 50f
        const val GUARD_BATTERY_HOT_C = 42f
        const val GUARD_BATTERY_COOL_C = 38f
        const val GUARD_LOW_BATTERY_PCT = 15
        const val GUARD_LOW_RAM_FREE_PCT = 10f
        const val GUARD_CLEAN_COOLDOWN_MS = 120_000L
    }

    private val context: Context get() = getApplication<Application>().applicationContext
    private val shizukuManager = ShizukuManager.getInstance(context)
    val performanceEngine = PerformanceEngine(context)
    private val telemetryHub = TelemetryHub.get(context)
    private val gamePrefs = context.getSharedPreferences("hyperboost_games", Context.MODE_PRIVATE)
    private val modePrefs = context.getSharedPreferences("hyperboost_xz_mode", Context.MODE_PRIVATE)
    private val chipsetInfo = ChipsetProfileDetector.detect(
        manufacturer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MANUFACTURER else "",
        model = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else "",
        hardware = Build.HARDWARE
    )
    val chipsetName: String = chipsetInfo.displayName
    val isSnapdragon7Gen3: Boolean = chipsetInfo.isSnapdragon7Gen3

    private val _isSnapdragonProfileActive = MutableStateFlow(
        modePrefs.getBoolean("snapdragon_7_gen_3_profile_active", false)
    )
    val isSnapdragonProfileActive: StateFlow<Boolean> = _isSnapdragonProfileActive.asStateFlow()

    data class GameProfile(
        val packageName: String,
        val appName: String,
        val icon: android.graphics.drawable.Drawable?,
        val targetResolutionScale: Float = 1.0f,
        val targetRefreshRate: Int = 120,
        val forceVulkan: Boolean = false,
        val isOptimized: Boolean = false,
        val isCompiled: Boolean = false,
        /** Android 12+ per-game mode: performance, standard or battery. */
        val gameMode: String = "performance"
    )

    /** Every value is a real measurement; null means "not measurable right now" (never faked). */
    data class TelemetryState(
        val fps: Float? = null,
        val frametimeMs: Float? = null,
        val onePercentLowFps: Float? = null,
        val jankPercentage: Float? = null,
        val frametimeHistory: List<Float> = emptyList(),
        val frameSource: String = "n/a",
        val measuredPackage: String? = null,
        val statusNote: String? = null,
        val ramUsedMb: Long = 0,
        val ramTotalMb: Long = 0,
        val batteryTempCelsius: Float? = null,
        val cpuTempCelsius: Float? = null,
        val gpuTempCelsius: Float? = null,
        val cpuUsagePct: Float? = null,
        val cpuFrequencySummary: String? = null,
        val powerDrainMw: Int? = null,
        val isCharging: Boolean = false,
        val batteryPercent: Int = -1,
        val thermalStatus: Int? = null,
        val displayResolution: String = "Detecting...",
        val refreshRateHz: Int = 60
    )

    // Shizuku & Service States
    val shizukuStatus: StateFlow<ShizukuManager.ShizukuStatus> = shizukuManager.statusFlow
    val shizukuVersion: StateFlow<Int> = shizukuManager.shizukuVersion
    val isHudRunning: StateFlow<Boolean> = OverlayHudService.isHudRunning
    val isCrosshairActive: StateFlow<Boolean> = OverlayHudService.isCrosshairActive
    val crosshairColorHex: StateFlow<Int> = OverlayHudService.crosshairColorHex
    val crosshairSizeDp: StateFlow<Int> = OverlayHudService.crosshairSizeDp
    val crosshairStrokeDp: StateFlow<Int> = OverlayHudService.crosshairStrokeDp
    val isAccessibilityActive: StateFlow<Boolean> = MacroAutomationService.isServiceConnected

    // Real-Time Telemetry
    private val _telemetryState = MutableStateFlow(TelemetryState())
    val telemetryState: StateFlow<TelemetryState> = _telemetryState.asStateFlow()

    // Easy Enable Rootless Engine Boost Toggles
    private val _isMasterTurboActive = MutableStateFlow(false)
    val isMasterTurboActive: StateFlow<Boolean> = _isMasterTurboActive.asStateFlow()

    private val _isTouchBoostActive = MutableStateFlow(false)
    val isTouchBoostActive: StateFlow<Boolean> = _isTouchBoostActive.asStateFlow()

    private val _isZeroAnimationActive = MutableStateFlow(false)
    val isZeroAnimationActive: StateFlow<Boolean> = _isZeroAnimationActive.asStateFlow()

    private val _isWifiGamingActive = MutableStateFlow(false)
    val isWifiGamingActive: StateFlow<Boolean> = _isWifiGamingActive.asStateFlow()

    private val _isVulkanActive = MutableStateFlow(false)
    val isVulkanActive: StateFlow<Boolean> = _isVulkanActive.asStateFlow()

    private val _isSurfaceFlingerUncapped = MutableStateFlow(false)
    val isSurfaceFlingerUncapped: StateFlow<Boolean> = _isSurfaceFlingerUncapped.asStateFlow()

    private val _isSustainedPerfActive = MutableStateFlow(false)
    val isSustainedPerfActive: StateFlow<Boolean> = _isSustainedPerfActive.asStateFlow()

    private val _isGameDndActive = MutableStateFlow(false)
    val isGameDndActive: StateFlow<Boolean> = _isGameDndActive.asStateFlow()

    private val _isPhantomProtectionActive = MutableStateFlow(false)
    val isPhantomProtectionActive: StateFlow<Boolean> = _isPhantomProtectionActive.asStateFlow()

    private val _isBatteryThrottleOff = MutableStateFlow(false)
    val isBatteryThrottleOff: StateFlow<Boolean> = _isBatteryThrottleOff.asStateFlow()

    private val _isBlurDisabled = MutableStateFlow(false)
    val isBlurDisabled: StateFlow<Boolean> = _isBlurDisabled.asStateFlow()

    private val _isCachedFreezerActive = MutableStateFlow(false)
    val isCachedFreezerActive: StateFlow<Boolean> = _isCachedFreezerActive.asStateFlow()

    private val _isAdaptiveBrightnessOff = MutableStateFlow(false)
    val isAdaptiveBrightnessOff: StateFlow<Boolean> = _isAdaptiveBrightnessOff.asStateFlow()

    private val _isShowRefreshRateActive = MutableStateFlow(false)
    val isShowRefreshRateActive: StateFlow<Boolean> = _isShowRefreshRateActive.asStateFlow()

    private val _userApps = MutableStateFlow<List<UserApp>>(emptyList())
    val userApps: StateFlow<List<UserApp>> = _userApps.asStateFlow()

    val isAutoTapRunning: StateFlow<Boolean> = AutoTapService.isRunning

    /** Cleanup that must still run after this ViewModel has been cleared. */
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** A user-installed app as shown in the freeze list. */
    data class UserApp(
        val packageName: String,
        val appName: String,
        val frozen: Boolean,
        val backgroundRestricted: Boolean
    )

    private val _supportedRefreshRates = MutableStateFlow(telemetryHub.supportedRefreshRates())
    val supportedRefreshRates: StateFlow<List<Int>> = _supportedRefreshRates.asStateFlow()
    private val maxRefreshRate: Int get() = _supportedRefreshRates.value.maxOrNull() ?: 60

    private val _isGlobalHighRefreshActive = MutableStateFlow(
        modePrefs.getBoolean("global_high_refresh_active", false)
    )
    val isGlobalHighRefreshActive: StateFlow<Boolean> = _isGlobalHighRefreshActive.asStateFlow()

    private fun globalHighRefreshTargetHz(): Int =
        RefreshRatePolicy.preferredGlobalRate(_supportedRefreshRates.value, 120)

    private val _selectedRefreshRate = MutableStateFlow(
        if (_isGlobalHighRefreshActive.value) globalHighRefreshTargetHz() else maxRefreshRate
    )
    val selectedRefreshRate: StateFlow<Int> = _selectedRefreshRate.asStateFlow()

    private val _selectedDns = MutableStateFlow<String?>(null)
    val selectedDns: StateFlow<String?> = _selectedDns.asStateFlow()

    private val _installedGames = MutableStateFlow<List<GameProfile>>(emptyList())
    val installedGames: StateFlow<List<GameProfile>> = _installedGames.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _userFeedbackMessage = MutableSharedFlow<String>(extraBufferCapacity = 5)
    val userFeedbackMessage: SharedFlow<String> = _userFeedbackMessage.asSharedFlow()

    // Active boosters count
    val activeBoostersCount: StateFlow<Int> = combine(
        listOf(
            _isTouchBoostActive,
            _isZeroAnimationActive,
            _isWifiGamingActive,
            _isVulkanActive,
            _isSurfaceFlingerUncapped,
            _isSustainedPerfActive,
            _isGameDndActive,
            _isPhantomProtectionActive,
            _isBatteryThrottleOff,
            _isBlurDisabled
        )
    ) { values: Array<Boolean> ->
        values.count { it }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /** XZ one-tap represents one verified package-scoped Game Mode request. */
    val xzActiveModulesCount: StateFlow<Int> = combine(listOf(_isMasterTurboActive)) { values: Array<Boolean> ->
        if (values.firstOrNull() == true) 1 else 0
    }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /** Package whose profile is currently applied (so a profile is applied once per session, not per event). */
    @Volatile private var activeProfilePackage: String? = null
    @Volatile private var xzBoostPackage: String? = null
    @Volatile private var gameModeRequestEpoch: Long = 0L
    private var profileLockedRefresh = false
    private var lastSnapdragonThermalModePackage: String? = null
    private var lastSnapdragonThermalMode: String? = null
    private var lastSnapdragonThermalAttemptPackage: String? = null
    private var lastSnapdragonThermalAttemptMode: String? = null
    private var lastSnapdragonThermalAttemptAtMs: Long = 0L

    private val knownGamePrefixes = listOf(
        "com.tencent.ig", "com.pubg", "com.activision.callofduty", "com.garena.game", "com.miHoYo",
        "com.HoYoverse", "com.mobile.legends", "com.moonton", "com.dts.freefire", "com.supercell",
        "com.roblox", "com.mojang", "com.epicgames", "com.ea.game", "com.king.", "com.netease",
        "com.proximabeta", "com.levelinfinite", "com.krafton", "com.riotgames", "com.nianticlabs",
        "com.gameloft", "com.kiloo", "com.innersloth", "com.criticalforceentertainment", "com.rockstargames"
    )

    // --- Advanced tweaks, stability guard, session automation ---
    private val _advancedActive = MutableStateFlow<Set<String>>(emptySet())
    val advancedActive: StateFlow<Set<String>> = _advancedActive.asStateFlow()

    private val _levels = MutableStateFlow<Map<String, Int>>(emptyMap())
    val levels: StateFlow<Map<String, Int>> = _levels.asStateFlow()

    private val _stabilityGuardOn = MutableStateFlow(gamePrefs.getBoolean("auto/guard", false))
    val stabilityGuardOn: StateFlow<Boolean> = _stabilityGuardOn.asStateFlow()

    private val _sessionAutomation =
        MutableStateFlow(gamePrefs.getStringSet("auto/session", emptySet()).orEmpty().toSet())
    val sessionAutomation: StateFlow<Set<String>> = _sessionAutomation.asStateFlow()

    private var stabilityJob: Job? = null
    private var guardRestoreHz: Int? = null // non-null while capped; 0 = hand control back to the system
    private var lastAutoCleanMs = 0L
    private val sessionApplied = mutableSetOf<String>()

    init {
        if (!isSnapdragon7Gen3 && _isSnapdragonProfileActive.value) {
            _isSnapdragonProfileActive.value = false
            modePrefs.edit().putBoolean("snapdragon_7_gen_3_profile_active", false).apply()
        }
        observeTelemetry()
        loadInstalledGames()
        refreshDisplayConfig()
        observeForegroundAppChanges()
        syncStateWhenAuthorized()
        refreshAdvanced()
        if (_stabilityGuardOn.value) startStabilityGuard()
    }

    /** The dashboard only samples while it is on screen (the HUD keeps its own sampling alive). */
    fun setUiVisible(visible: Boolean) {
        if (visible) {
            _supportedRefreshRates.value = telemetryHub.supportedRefreshRates()
            telemetryHub.acquire("ui", 1000L)
        } else telemetryHub.release("ui")
    }

    override fun onCleared() {
        telemetryHub.release("ui")
        stabilityJob?.cancel()
        telemetryHub.release("guard")
        if (guardRestoreHz != null) cleanupScope.launch { releaseRefreshCap() }
        super.onCleared()
    }

    /** Restore legacy system-wide XZ values once; new XZ mode never changes global settings. */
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

    /** Re-reads the real device state each time Shizuku becomes authorized (survives app restarts). */
    private fun syncStateWhenAuthorized() {
        viewModelScope.launch {
            shizukuStatus.collect { status ->
                if (status == ShizukuManager.ShizukuStatus.AUTHORIZED) {
                    migrateLegacyGlobalXzPreset()
                    performanceEngine.restoreUnsafeGraphicsOverrides(
                        restoreRefreshRate = !_isGlobalHighRefreshActive.value
                    ).onFailure {
                        _userFeedbackMessage.emit("旧版全局图形设置未能完全恢复：" + it.message)
                    }
                    syncStateFromDevice()
                    cleanupLegacyDisplayOverride()
                }
            }
        }
    }

    /**
     * The render-scale feature was removed. If an earlier build left a wm size/density override,
     * recover it once Shizuku is authorized, and drop the old per-game scale preferences.
     */
    private fun cleanupLegacyDisplayOverride() {
        if (gamePrefs.getBoolean("display/legacy_cleanup_done", false)) return
        val legacyKeys = gamePrefs.all.keys.filter { it.startsWith("scale/") || it.startsWith("res/") }
        viewModelScope.launch {
            val config = performanceEngine.getDisplayConfig().getOrNull()
            val overridden = config != null &&
                (config.overrideWidth != null || config.overrideDensity != null)
            if (overridden && legacyKeys.isNotEmpty()) {
                performanceEngine.resetDisplayResolution()
                performanceEngine.resetDisplayDensity()
                _userFeedbackMessage.emit("已清除旧版显示缩放功能留下的分辨率设置。")
            }
            if (legacyKeys.isNotEmpty()) {
                gamePrefs.edit().apply { legacyKeys.forEach { remove(it) } }.apply()
            }
            gamePrefs.edit().putBoolean("display/legacy_cleanup_done", true).apply()
            refreshDisplayConfig()
        }
    }

    private suspend fun syncStateFromDevice() {
        performanceEngine.readState().onSuccess { s ->
            applyEngineState(s)
            // Clean up a legacy thermal override from older builds; this version never enables it.
            if (s.thermalOverride) {
                performanceEngine.setThermalOverride(false).onSuccess {
                    _userFeedbackMessage.emit("已清除旧版温控覆写；设备固件温控保护仍保持启用。")
                }
            }
        }
    }

    private suspend fun reconcileEngineState() {
        performanceEngine.readState().onSuccess { applyEngineState(it) }
    }

    private fun applyEngineState(s: EngineState) {
        _isZeroAnimationActive.value = s.zeroAnimations
        _isTouchBoostActive.value = s.touchBoost
        _isWifiGamingActive.value = s.wifiGaming
        _isVulkanActive.value = s.vulkan
        _isSurfaceFlingerUncapped.value = s.surfaceFlingerLatch
        _isSustainedPerfActive.value = s.fixedPerformanceMode
        _isGameDndActive.value = s.gameDnd
        _isPhantomProtectionActive.value = s.phantomProtection
        _isBatteryThrottleOff.value = s.batterySaverOff
        _isBlurDisabled.value = s.blurDisabled
        _isCachedFreezerActive.value = s.cachedAppsFreezer
        _isAdaptiveBrightnessOff.value = s.adaptiveBrightnessOff
        _isShowRefreshRateActive.value = s.showRefreshRate
        _selectedRefreshRate.value = s.refreshRateHz ?: _telemetryState.value.refreshRateHz
        _selectedDns.value = s.privateDns
        val anyXzModuleActive = listOf(
            s.vulkan, s.zeroAnimations, s.touchBoost, s.wifiGaming,
            s.surfaceFlingerLatch, s.fixedPerformanceMode, s.batterySaverOff
        ).any { it }
        // Keep the master switch distinct from manually enabled individual modules. Pending
        // snapshots count too: some ROMs accept writes but do not publish readable state.
        // The XZ master reflects only a live foreground whitelisted game session.
        _isMasterTurboActive.value = xzBoostPackage != null &&
            xzBoostPackage == activeProfilePackage &&
            _installedGames.value.any { it.packageName == xzBoostPackage && it.isOptimized }
        refreshAdvanced()
    }

    private fun observeTelemetry() {
        viewModelScope.launch {
            telemetryHub.telemetry.collect { t ->
                val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.currentThermalStatus
                } else null
                _telemetryState.update { current ->
                    current.copy(
                        fps = t.fps,
                        frametimeMs = t.avgFrametimeMs,
                        onePercentLowFps = t.onePercentLowFps,
                        jankPercentage = t.jankPercentage,
                        frametimeHistory = t.frametimeHistory,
                        frameSource = t.frameSource.label,
                        measuredPackage = t.measuredPackage,
                        statusNote = t.statusNote,
                        ramUsedMb = t.ramUsedMb,
                        ramTotalMb = t.ramTotalMb,
                        batteryTempCelsius = t.batteryTempC,
                        cpuTempCelsius = t.cpuTempC,
                        gpuTempCelsius = t.gpuTempC,
                        cpuUsagePct = t.cpuUsagePct,
                        cpuFrequencySummary = t.cpuFrequencySummary,
                        powerDrainMw = t.powerMw,
                        isCharging = t.isCharging,
                        batteryPercent = t.batteryPercent,
                        thermalStatus = thermalStatus,
                        refreshRateHz = t.refreshRateHz
                    )
                }
                updateSnapdragonThermalGameMode(thermalStatus)
            }
        }
    }

    private fun updateSnapdragonThermalGameMode(thermalStatus: Int?) {
        val packageName = activeProfilePackage ?: return
        if (!isSnapdragon7Gen3 || !_isSnapdragonProfileActive.value) return
        val game = _installedGames.value.firstOrNull {
            it.packageName == packageName && it.isOptimized
        } ?: return
        val targetMode = Snapdragon7Gen3Policy.recommendedGameMode(thermalStatus, game.gameMode)
        if (lastSnapdragonThermalModePackage == packageName && lastSnapdragonThermalMode == targetMode) return

        // OEM rejection is not cached as success. Retry at most once per 30s for the same state.
        val now = System.currentTimeMillis()
        if (lastSnapdragonThermalAttemptPackage == packageName &&
            lastSnapdragonThermalAttemptMode == targetMode &&
            now - lastSnapdragonThermalAttemptAtMs < 30_000L
        ) return
        lastSnapdragonThermalAttemptPackage = packageName
        lastSnapdragonThermalAttemptMode = targetMode
        lastSnapdragonThermalAttemptAtMs = now

        viewModelScope.launch(Dispatchers.IO) {
            // A thermal sample may be queued as the user exits or removes this game from the whitelist.
            // Re-check the live session immediately before issuing the package-scoped command.
            if (activeProfilePackage != packageName || !_isSnapdragonProfileActive.value ||
                !_installedGames.value.any { it.packageName == packageName && it.isOptimized }
            ) return@launch
            val requestEpoch = gameModeRequestEpoch
performanceEngine.setAndroidGameMode(packageName, targetMode, shouldApply = {
                    requestEpoch == gameModeRequestEpoch &&
                activeProfilePackage == packageName &&
                    _isSnapdragonProfileActive.value &&
                    telemetryHub.foregroundPackage.value == packageName &&
                    _installedGames.value.any { it.packageName == packageName && it.isOptimized }
            }).onSuccess {
                    lastSnapdragonThermalModePackage = packageName
                    lastSnapdragonThermalMode = targetMode
                    _userFeedbackMessage.emit("温控策略已为白名单游戏请求${targetMode}模式。")
                }
                .onFailure {
                    Log.w(TAG, "Thermal-aware game mode update failed for $packageName: ${it.message}")
                    _userFeedbackMessage.emit("系统未接受该游戏的温控模式请求；不会修改其他应用或全局设置。")
                }
        }
    }

    private fun observeForegroundAppChanges() {
        // The system-resolved foreground package works with Shizuku alone; the accessibility
        // service (if enabled) just makes detection faster.
        viewModelScope.launch {
            merge(telemetryHub.foregroundPackage, MacroAutomationService.currentForegroundPackage)
                .filterNotNull()
                .distinctUntilChanged()
                .collect { pkg -> onForegroundChanged(pkg) }
        }
    }

    private suspend fun onForegroundChanged(pkg: String) {
        if (pkg != activeProfilePackage) gameModeRequestEpoch += 1L

        if (pkg == context.packageName) {
            val previousGamePackage = activeProfilePackage
            if (previousGamePackage != null) {
                if (xzBoostPackage == previousGamePackage) {
                    xzBoostPackage = null
                    _isMasterTurboActive.value = false
                    modePrefs.edit().putBoolean(PREF_XZ_MODE_ACTIVE, false).apply()
                }
                activeProfilePackage = null
                lastSnapdragonThermalModePackage = null
                lastSnapdragonThermalMode = null
                lastSnapdragonThermalAttemptPackage = null
                lastSnapdragonThermalAttemptMode = null
                lastSnapdragonThermalAttemptAtMs = 0L
                endGameSession(previousGamePackage)
            }
            return
        }

        val game = _installedGames.value.firstOrNull { it.packageName == pkg }
        if (game != null && game.isOptimized) {
            if (activeProfilePackage == pkg) return

            val previousGamePackage = activeProfilePackage
            if (previousGamePackage != null) {
                if (xzBoostPackage == previousGamePackage) {
                    xzBoostPackage = null
                    _isMasterTurboActive.value = false
                    modePrefs.edit().putBoolean(PREF_XZ_MODE_ACTIVE, false).apply()
                }
                activeProfilePackage = null
                lastSnapdragonThermalModePackage = null
                lastSnapdragonThermalMode = null
                lastSnapdragonThermalAttemptPackage = null
                lastSnapdragonThermalAttemptMode = null
                lastSnapdragonThermalAttemptAtMs = 0L
                endGameSession(previousGamePackage)
            }

            activeProfilePackage = pkg
            _userFeedbackMessage.emit("白名单游戏已识别：${game.appName}，正在应用该游戏的独立档案。")
            applyGameProfile(game)
            // Legacy DND, rotation, keep-awake and background cleanup remain separate manual tools.
        } else {
            val previousGamePackage = activeProfilePackage
            if (previousGamePackage != null) {
                if (xzBoostPackage == previousGamePackage) {
                    xzBoostPackage = null
                    _isMasterTurboActive.value = false
                    modePrefs.edit().putBoolean(PREF_XZ_MODE_ACTIVE, false).apply()
                }
                activeProfilePackage = null
                lastSnapdragonThermalModePackage = null
                lastSnapdragonThermalMode = null
                lastSnapdragonThermalAttemptPackage = null
                lastSnapdragonThermalAttemptMode = null
                lastSnapdragonThermalAttemptAtMs = 0L

                if (profileLockedRefresh) {
                    profileLockedRefresh = false
                    if (!_isMasterTurboActive.value && !_isGlobalHighRefreshActive.value) {
                        performanceEngine.resetRefreshRate()
                        _selectedRefreshRate.value = telemetryHub.telemetry.value.refreshRateHz
                        Log.i(TAG, "Left ${previousGamePackage}; refresh rate restored")
                    }
                }
                endGameSession(previousGamePackage)
            }
        }
    }

    fun requestShizukuPermission() {
        shizukuManager.requestPermission()
    }

    fun reevaluateShizuku() {
        shizukuManager.evaluateState()
    }

    /**
     * XZ mode one-tap orchestration. Each subsystem is applied independently: one unsupported tweak
     * (e.g. Android-12-only features) no longer aborts the rest. Turning it off restores the
     * user's ORIGINAL values from the snapshot, not assumed factory defaults.
     * Do Not Disturb stays opt-in so calls are never silenced by surprise.
     */
    fun toggleXzMode() = launchBoostTask {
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
        if (xzBoostPackage == activeProfilePackage) {
            xzBoostPackage = null
            _isMasterTurboActive.value = false
            modePrefs.edit().putBoolean(PREF_XZ_MODE_ACTIVE, false).apply()
        }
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

    /** One-tap game boost is strictly package-scoped; the separate XZ master switch remains system-wide. */
    fun activateOneTapBoost() = launchBoostTask {
        val foreground = telemetryHub.foregroundPackage.value
        val game = _installedGames.value.firstOrNull {
            it.packageName == foreground && it.isOptimized
        }
        if (game == null) {
            _userFeedbackMessage.emit("当前前台应用不在游戏白名单中；没有应用任何性能设置。")
            return@launchBoostTask
        }
        val mode = if (_isSnapdragonProfileActive.value && isSnapdragon7Gen3) {
            Snapdragon7Gen3Policy.recommendedGameMode(_telemetryState.value.thermalStatus, game.gameMode)
        } else game.gameMode
        val requestEpoch = gameModeRequestEpoch
performanceEngine.setAndroidGameMode(game.packageName, mode, shouldApply = {
                    requestEpoch == gameModeRequestEpoch &&
            telemetryHub.foregroundPackage.value == game.packageName &&
                _installedGames.value.any { it.packageName == game.packageName && it.isOptimized }
        }).onSuccess { _userFeedbackMessage.emit("${game.appName}：已请求该游戏专属 $mode 模式，未修改其他应用或全局图形设置。") }
            .onFailure { _userFeedbackMessage.emit("${game.appName}：系统未接受该游戏模式请求（${it.message}）。") }
    }

    /** Enables the Snapdragon 7 Gen 3 policy for explicitly whitelisted games only. */
    fun applySnapdragon7Gen3Profile() {
        if (!isSnapdragon7Gen3) {
            val localizedChipsetName = when (chipsetName) {
                "Qualcomm Snapdragon 7 Gen 3" -> "高通骁龙 7 Gen 3"
                "SoC 未知" -> "芯片型号未知"
                else -> chipsetName
            }
            emitMessage("当前设备未识别为骁龙 7 Gen 3（检测到：$localizedChipsetName），未应用芯片专属策略。")
            return
        }
        launchBoostTask {
            _isSnapdragonProfileActive.value = true
            modePrefs.edit().putBoolean("snapdragon_7_gen_3_profile_active", true).apply()
            val foregroundPackage = telemetryHub.foregroundPackage.value
            val game = _installedGames.value.firstOrNull {
                it.packageName == foregroundPackage && it.isOptimized
            }
            if (game != null) {
                val mode = Snapdragon7Gen3Policy.recommendedGameMode(_telemetryState.value.thermalStatus, game.gameMode)
                val requestEpoch = gameModeRequestEpoch
performanceEngine.setAndroidGameMode(game.packageName, mode, shouldApply = {
                    requestEpoch == gameModeRequestEpoch &&
                    _isSnapdragonProfileActive.value &&
                        telemetryHub.foregroundPackage.value == game.packageName &&
                        _installedGames.value.any { it.packageName == game.packageName && it.isOptimized }
                }).onSuccess { _userFeedbackMessage.emit("${game.appName}：已应用该游戏专属 $mode 模式。") }
                    .onFailure { _userFeedbackMessage.emit("${game.appName}：系统未接受游戏模式请求：${it.message}") }
            } else {
                _userFeedbackMessage.emit("骁龙 7 Gen 3 芯片策略已开启；只有游戏白名单中的游戏会应用专属配置。没有启用任何全局图形、刷新率或温控覆写。")
            }
        }
    }

    /** Turns the chip policy off and returns the active whitelisted game to its saved mode. */
    fun disableSnapdragon7Gen3Profile() = launchBoostTask {
        gameModeRequestEpoch += 1L
        _isSnapdragonProfileActive.value = false
        modePrefs.edit().putBoolean("snapdragon_7_gen_3_profile_active", false).apply()
        lastSnapdragonThermalMode = null
                lastSnapdragonThermalAttemptPackage = null
                lastSnapdragonThermalAttemptMode = null
                lastSnapdragonThermalAttemptAtMs = 0L
        val active = _installedGames.value.firstOrNull { it.packageName == activeProfilePackage }
        if (active != null) {
            val requestEpoch = gameModeRequestEpoch
performanceEngine.setAndroidGameMode(active.packageName, active.gameMode, shouldApply = {
                    requestEpoch == gameModeRequestEpoch &&
                activeProfilePackage == active.packageName &&
                    telemetryHub.foregroundPackage.value == active.packageName &&
                    _installedGames.value.any { it.packageName == active.packageName && it.isOptimized }
            }).onFailure { _userFeedbackMessage.emit("${active.appName}：恢复已保存游戏模式失败：${it.message}") }
        }
        _userFeedbackMessage.emit("骁龙 7 Gen 3 芯片策略已关闭；其他 XZ 功能保持原状。")
    }

    private fun launchBoostTask(block: suspend () -> Unit) {
        viewModelScope.launch {
            if (_isBusy.value) return@launch
            _isBusy.value = true
            try {
                block()
            } catch (e: Exception) {
                _userFeedbackMessage.emit("性能操作失败：${e.message}")
            } finally {
                _isBusy.value = false
                refreshDisplayConfig()
            }
        }
    }

    /** Applies the five-module video-safe XZ preset and verifies what the device exposes. */
    private suspend fun applyXzModeBundle() {
        modePrefs.edit().putBoolean(PREF_XZ_MODE_ACTIVE, true).apply()
        _isMasterTurboActive.value = true
        val failures = mutableListOf<String>()
        suspend fun step(flow: MutableStateFlow<Boolean>, label: String, block: suspend () -> Result<String>) {
            val result = block()
            if (result.isSuccess) flow.value = true
            else failures += "$label: ${result.exceptionOrNull()?.message}"
        }

        // Vulkan renderer forcing and SurfaceFlinger unsignaled-buffer latching are deliberately
        // excluded from one-tap mode; keep them as explicit manual/advanced controls only.
        step(_isZeroAnimationActive, "Animations") { performanceEngine.setWindowAnimationScale(0f) }
        step(_isTouchBoostActive, "Touch") { performanceEngine.setTouchLatencyBoost(true) }
        step(_isWifiGamingActive, "Wi-Fi") { performanceEngine.setWifiGamingOptimization(true) }
        step(_isSustainedPerfActive, "Fixed performance") { performanceEngine.setFixedPerformanceMode(true) }
        // Battery Saver is an Android power preference, not a thermal-limit override.
        step(_isBatteryThrottleOff, "Battery Saver") { performanceEngine.setBatteryThrottlingOff(true) }
        // Preserve the system's adaptive refresh-rate policy in one-tap mode.
        // Global high refresh remains an independent, explicit user preference.

        // Never kill user apps or raise phantom-process limits as a default side effect.
        syncStateFromDevice()
        val verified = listOf(
            _isZeroAnimationActive, _isTouchBoostActive, _isWifiGamingActive,
            _isSustainedPerfActive, _isBatteryThrottleOff
        ).count { it.value }
        val pendingRestore = performanceEngine.hasPendingXzModeChanges(includeRefreshRate = !_isGlobalHighRefreshActive.value)
        val xzRemainsActive = verified > 0 || pendingRestore
        _isMasterTurboActive.value = xzRemainsActive
        modePrefs.edit().putBoolean(PREF_XZ_MODE_ACTIVE, xzRemainsActive).apply()
        val note = failures.firstOrNull()?.let { " (${failures.size} skipped — ${it.take(90)})" } ?: ""
        val restoreNote = if (verified == 0 && pendingRestore) "；部分状态无法回读，仍可通过关闭 XZ 恢复" else ""
        _userFeedbackMessage.emit("⚡ XZ 模式：$verified/$XZ_MODE_STEPS 个模块已验证$note$restoreNote")
    }

    /** Compatibility alias for the original action name. New UI code calls [toggleXzMode]. */
    @Deprecated("Use toggleXzMode()")
    fun toggleMasterTurbo() = toggleXzMode()

    /** Panic button: restore every tweak to the values the user had before HyperBoost touched them. */
    fun restoreDefaults() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                restoreEverything(restoreGlobalHighRefresh = true)
            } finally {
                _isBusy.value = false
                refreshDisplayConfig()
            }
        }
    }

    private suspend fun restoreEverything(restoreGlobalHighRefresh: Boolean = false) {
        gameModeRequestEpoch += 1L

        modePrefs.edit()
            .putBoolean(PREF_XZ_MODE_ACTIVE, false)
            .putBoolean("global_high_refresh_active", false)
            .remove("global_high_refresh_previous_hz")
            .apply()
        xzBoostPackage = null
        _isMasterTurboActive.value = false
        _isGlobalHighRefreshActive.value = false
        sessionApplied.clear()
        guardRestoreHz = null
        profileLockedRefresh = false
        if (restoreGlobalHighRefresh) {
            _isGlobalHighRefreshActive.value = false
            modePrefs.edit()
                .putBoolean("global_high_refresh_active", false)
                .remove("global_high_refresh_previous_hz")
                .apply()
        }
        // Undo every setting changed by HyperBoost, while firmware thermal protection stays active.
        if (AutoTapService.isRunning.value) stopAutoTap()
        val problems = performanceEngine.restoreAllDefaults().toMutableList()
        // Turning XZ off must not silently turn off the separate global high-refresh preference.
        if (_isGlobalHighRefreshActive.value) {
            val target = globalHighRefreshTargetHz()
            performanceEngine.lockRefreshRate(target.toFloat())
                .onSuccess { _selectedRefreshRate.value = target }
                .onFailure { problems += "重新应用全局高刷新率失败：${it.message}" }
        }

        // Show the REAL state after restoring (not an assumption), so the switches never lie.
        val synced = performanceEngine.readState().onSuccess { applyEngineState(it) }.isSuccess
        if (!synced) {
            _isMasterTurboActive.value = false
            _isVulkanActive.value = false
            _isZeroAnimationActive.value = false
            _isTouchBoostActive.value = false
            _isWifiGamingActive.value = false
            _isSurfaceFlingerUncapped.value = false
            _isSustainedPerfActive.value = false
            _isGameDndActive.value = false
            _isPhantomProtectionActive.value = false
            _isBatteryThrottleOff.value = false
            _isBlurDisabled.value = false
        }
        _isMasterTurboActive.value = false
        _isSnapdragonProfileActive.value = false
        modePrefs.edit().putBoolean("snapdragon_7_gen_3_profile_active", false).apply()
        refreshAdvanced()
        _userFeedbackMessage.emit(
            if (problems.isEmpty()) "已恢复到操作前保存的原始设置。"
            else "已执行恢复，但仍有 ${problems.size} issue(s): ${problems.first()}"
        )
    }

    private fun friendlyFeatureError(label: String): String =
        "${label}暂时无法启用。设备可能不支持此功能，或安卓系统限制了该操作。请检查所需权限和 Shizuku 连接状态后重试。"

    private fun runToggle(
        flow: MutableStateFlow<Boolean>,
        label: String,
        apply: suspend (Boolean) -> Result<String>
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val next = !flow.value
            try {
                val res = apply(next).getOrThrow()
                flow.value = next
                _userFeedbackMessage.emit(res)
                reconcileEngineState()
            } catch (e: Exception) {
                _userFeedbackMessage.emit(friendlyFeatureError(label))
                reconcileEngineState()
            } finally {
                _isBusy.value = false
            }
        }
    }

    private fun runAction(label: String, action: suspend () -> Result<String>) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                _userFeedbackMessage.emit(action().getOrThrow())
            } catch (e: Exception) {
                _userFeedbackMessage.emit("${label}执行失败：${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun toggleFixedPerformanceMode() =
        runToggle(_isSustainedPerfActive, "Fixed performance") { performanceEngine.setFixedPerformanceMode(it) }

    @Deprecated("Use toggleFixedPerformanceMode()")
    fun toggleSustainedPerformance() = toggleFixedPerformanceMode()

    fun toggleGameDnd() =
        runToggle(_isGameDndActive, "Do Not Disturb") { performanceEngine.setGameDnd(it) }

    fun togglePhantomProtection() =
        runToggle(_isPhantomProtectionActive, "Phantom killer") { performanceEngine.setPhantomProcessProtection(it) }

    fun toggleBatteryThrottle() =
        runToggle(_isBatteryThrottleOff, "Battery management") { performanceEngine.setBatteryThrottlingOff(it) }

    // ------------------------------------------------------------------------------------------
    // Benimaru-style tools: window blur, firmware-managed thermal status, gyro check, freeze, auto tap
    // ------------------------------------------------------------------------------------------

    private fun emitMessage(text: String) {
        viewModelScope.launch { _userFeedbackMessage.emit(text) }
    }

    fun toggleWindowBlur() =
        runToggle(_isBlurDisabled, "Window blur") { performanceEngine.setWindowBlurDisabled(it) }

    fun toggleCachedAppsFreezer() =
        runToggle(_isCachedFreezerActive, "Cached apps freezer") { performanceEngine.setCachedAppsFreezer(it) }

    fun toggleAdaptiveBrightness() =
        runToggle(_isAdaptiveBrightnessOff, "Adaptive brightness") { performanceEngine.setAdaptiveBrightnessOff(it) }

    fun toggleShowRefreshRate() =
        runToggle(_isShowRefreshRateActive, "Refresh-rate overlay") { performanceEngine.setShowRefreshRate(it) }

    /** Turns Battery Saver off, then measures the gyroscope's real sample rate. */
    fun runGyroCheck() = runAction("Gyro check") {
        val saver = performanceEngine.turnOffBatterySaver()
        val prefix = if (saver.isSuccess) "省电模式已关闭。" else "Could not turn 省电模式已关闭。"
        val reading = GyroProbe.measure(context)
        val hz = reading.hz
        if (hz == null) Result.failure<String>(RuntimeException(prefix + reading.note))
        else Result.success(prefix + "陀螺仪采样频率约为 ${hz.roundToInt()} Hz. " + reading.note)
    }

    /** Loads the user-installed apps and which of them are frozen. System and protected apps are never listed. */
    @Suppress("DEPRECATION")
    fun loadUserApps() {
        viewModelScope.launch(Dispatchers.IO) {
            val pm = context.packageManager
            val frozenSet = performanceEngine.listFrozenPackages()
            val restrictedSet = performanceEngine.listRestrictedBackgroundPackages()
            val labels = pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)
                .asSequence()
                .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                .filterNot { performanceEngine.isProtected(it.packageName) }
                .associate { it.packageName to pm.getApplicationLabel(it).toString() }
            _userApps.value = (labels.keys + frozenSet + restrictedSet)
                .filterNot { performanceEngine.isProtected(it) }
                .map { pkg ->
                    UserApp(
                        pkg,
                        labels[pkg] ?: pkg,
                        frozen = pkg in frozenSet,
                        backgroundRestricted = pkg in restrictedSet
                    )
                }
                .sortedBy { it.appName.lowercase() }
        }
    }

    fun setAppFrozen(packageName: String, frozen: Boolean) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                _userFeedbackMessage.emit(performanceEngine.setPackageFrozen(packageName, frozen).getOrThrow())
            } catch (e: Exception) {
                _userFeedbackMessage.emit("冻结应用失败：${e.message}")
            } finally {
                _isBusy.value = false
                loadUserApps()
            }
        }
    }

    fun setAppBackgroundRestricted(packageName: String, restricted: Boolean) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val result = if (restricted) performanceEngine.restrictBackgroundApp(packageName)
                else performanceEngine.unrestrictApp(packageName)
                _userFeedbackMessage.emit(result.getOrThrow())
            } catch (e: Exception) {
                _userFeedbackMessage.emit("后台限制设置失败：${e.message}")
            } finally {
                _isBusy.value = false
                loadUserApps()
            }
        }
    }

    fun runNetworkPing() = runAction("Network ping") { performanceEngine.runNetworkPing() }

    fun startAutoTap(config: AutoTapService.Config) {
        when {
            !Settings.canDrawOverlays(context) ->
                emitMessage("自动点击需要悬浮窗权限，请前往系统设置授权。")
            shizukuStatus.value != ShizukuManager.ShizukuStatus.AUTHORIZED ->
                emitMessage("自动点击需要 Shizuku，请先启动 Shizuku 并授权 XZ 模式。")
            else -> runCatching { context.startService(AutoTapService.intentFor(context, config)) }
                .onFailure { emitMessage("无法启动自动点击：${it.message}") }
        }
    }

    fun stopAutoTap() {
        runCatching {
            context.startService(Intent(context, AutoTapService::class.java).apply { action = AutoTapService.ACTION_STOP })
        }
    }

    fun killBackgroundApps() = runAction("Background clean") { performanceEngine.killBackgroundApps() }

    fun runStorageMaintenance() = runAction("Storage maintenance") { performanceEngine.runStorageMaintenance() }

    fun toggleTouchBoost() {
        viewModelScope.launch {
            _isBusy.value = true
            val next = !_isTouchBoostActive.value
            try {
                val res = performanceEngine.setTouchLatencyBoost(next).getOrThrow()
                _isTouchBoostActive.value = next
                _userFeedbackMessage.emit(res)
                reconcileEngineState()
            } catch (e: Exception) {
                _userFeedbackMessage.emit("触控优化失败：${e.message}")
                reconcileEngineState()
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun toggleZeroAnimations() {
        viewModelScope.launch {
            _isBusy.value = true
            val next = !_isZeroAnimationActive.value
            try {
                val res = if (next) performanceEngine.setWindowAnimationScale(0f).getOrThrow()
                else performanceEngine.restoreWindowAnimationScale().getOrThrow()
                _isZeroAnimationActive.value = next
                _userFeedbackMessage.emit(res)
                reconcileEngineState()
            } catch (e: Exception) {
                _userFeedbackMessage.emit("动画设置失败：${e.message}")
                reconcileEngineState()
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun toggleWifiGaming() {
        viewModelScope.launch {
            _isBusy.value = true
            val next = !_isWifiGamingActive.value
            try {
                val res = performanceEngine.setWifiGamingOptimization(next).getOrThrow()
                _isWifiGamingActive.value = next
                _userFeedbackMessage.emit(res)
                reconcileEngineState()
            } catch (e: Exception) {
                _userFeedbackMessage.emit("Wi-Fi 优化失败：${e.message}")
                reconcileEngineState()
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun toggleVulkan() {
        viewModelScope.launch {
            if (!_isVulkanActive.value) {
                _userFeedbackMessage.emit("全局 Vulkan 强制已隔离停用，避免干扰视频播放。")
                return@launch
            }
            _isBusy.value = true
            try {
                val res = performanceEngine.forceVulkanRenderer(false).getOrThrow()
                _isVulkanActive.value = false
                _userFeedbackMessage.emit(res)
                reconcileEngineState()
            } catch (e: Exception) {
                _userFeedbackMessage.emit("Vulkan 恢复失败：${e.message}")
                reconcileEngineState()
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun toggleSurfaceFlingerLatency() {
        viewModelScope.launch {
            if (!_isSurfaceFlingerUncapped.value) {
                _userFeedbackMessage.emit("SurfaceFlinger 实验性缓冲区设置已隔离停用，避免视频合成异常。")
                return@launch
            }
            _isBusy.value = true
            try {
                val res = performanceEngine.setSurfaceFlingerLowLatency(false).getOrThrow()
                _isSurfaceFlingerUncapped.value = false
                _userFeedbackMessage.emit(res)
                reconcileEngineState()
            } catch (e: Exception) {
                _userFeedbackMessage.emit("SurfaceFlinger 恢复失败：${e.message}")
                reconcileEngineState()
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun setRefreshRate(hz: Int) {
        if (_isGlobalHighRefreshActive.value) {
            emitMessage("全局高刷已开启；请先关闭全局高刷，再手动选择刷新率。")
            return
        }
        if (hz !in _supportedRefreshRates.value) {
            emitMessage("设备未报告支持 ${hz}Hz，未应用该刷新率。")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            val previous = _selectedRefreshRate.value
            try {
                val res = performanceEngine.lockRefreshRate(hz.toFloat()).getOrThrow()
                _selectedRefreshRate.value = hz
                _userFeedbackMessage.emit(res)
                reconcileEngineState()
            } catch (e: Exception) {
                // A ROM may accept peak_refresh_rate but reject min_refresh_rate. Roll back the
                // partial pair to the previously selected supported mode.
                performanceEngine.lockRefreshRate(previous.toFloat())
                _userFeedbackMessage.emit("刷新率设置失败：${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    /**
     * Holds Android's global peak/min refresh-rate requests at the best panel mode around 120Hz.
     * The OS, app frame-rate caps and firmware may still override the request; this is not an FPS unlock.
     */
    fun toggleGlobalHighRefresh() = launchBoostTask {
        performanceEngine.resetRefreshRate().getOrThrow()
        _isGlobalHighRefreshActive.value = false
        modePrefs.edit()
            .putBoolean("global_high_refresh_active", false)
            .remove("global_high_refresh_previous_hz")
            .apply()
        _selectedRefreshRate.value = telemetryHub.telemetry.value.refreshRateHz
        _userFeedbackMessage.emit("全局刷新率锁定已停用；交由系统自适应管理，避免干预视频和其他应用。")
    }

    private suspend fun ensureGlobalHighRefreshApplied() {
        // Compatibility method is restore-only. It never reapplies a global refresh request.
        if (_isGlobalHighRefreshActive.value) {
            performanceEngine.resetRefreshRate()
            _isGlobalHighRefreshActive.value = false
            modePrefs.edit().putBoolean("global_high_refresh_active", false)
                .remove("global_high_refresh_previous_hz").apply()
        }
    }

    fun setPrivateDns(hostname: String?) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = performanceEngine.setPrivateDns(hostname).getOrThrow()
                _selectedDns.value = hostname
                _userFeedbackMessage.emit(res)
                reconcileEngineState()
            } catch (e: Exception) {
                _userFeedbackMessage.emit("DNS 设置失败：${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun compileGameShaders(game: GameProfile) {
        viewModelScope.launch {
            if (!_installedGames.value.any { it.packageName == game.packageName && it.isOptimized }) {
                _userFeedbackMessage.emit("请先将${game.appName}加入游戏白名单，再执行应用代码预编译。")
                return@launch
            }
            if (activeProfilePackage == game.packageName || telemetryHub.foregroundPackage.value == game.packageName) {
                _userFeedbackMessage.emit("请先退出${game.appName}，再执行预编译，避免打断游戏。")
                return@launch
            }
            _isBusy.value = true
            try {
                val result = performanceEngine.compileAppSpeedProfile(game.packageName) {
                    _installedGames.value.any { it.packageName == game.packageName && it.isOptimized } &&
                        activeProfilePackage != game.packageName &&
                        telemetryHub.foregroundPackage.value != game.packageName
                }.getOrThrow()
                val updated = _installedGames.value.map {
                    if (it.packageName == game.packageName) it.copy(isCompiled = true)
                    else it
                }
                _installedGames.value = updated
                gamePrefs.edit().putBoolean("compiled/${game.packageName}", true).apply()
                _userFeedbackMessage.emit("$result 此操作针对该游戏的 ART 应用代码；不保证提高平均帧率。")
            } catch (e: Exception) {
                _userFeedbackMessage.emit("应用代码预编译失败：${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun trimCaches() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = performanceEngine.trimSystemCaches().getOrThrow()
                _userFeedbackMessage.emit(res)
            } catch (e: Exception) {
                _userFeedbackMessage.emit("缓存整理失败：${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun toggleHudOverlay() {
        if (!Settings.canDrawOverlays(context)) {
            viewModelScope.launch {
                _userFeedbackMessage.emit("需要悬浮窗权限，请前往系统设置授权。")
            }
            return
        }

        val intent = Intent(context, OverlayHudService::class.java)
        if (OverlayHudService.isHudRunning.value) {
            intent.action = OverlayHudService.ACTION_STOP_HUD
        } else {
            intent.action = OverlayHudService.ACTION_START_HUD
        }
        context.startService(intent)
    }

    fun toggleCrosshair() {
        if (!Settings.canDrawOverlays(context)) {
            viewModelScope.launch {
                _userFeedbackMessage.emit("准星功能需要悬浮窗权限。")
            }
            return
        }
        val intent = Intent(context, OverlayHudService::class.java).apply {
            action = OverlayHudService.ACTION_TOGGLE_CROSSHAIR
        }
        context.startService(intent)
    }

    fun updateCrosshairSettings(color: Int, sizeDp: Int, strokeDp: Int) {
        OverlayHudService.setCrosshairConfig(color, sizeDp, strokeDp)
    }

    fun launchGame(game: GameProfile) {
        try {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(game.packageName)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
            } else {
                viewModelScope.launch {
                    _userFeedbackMessage.emit("无法启动${game.appName}。请确认游戏仍已安装。")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch game", e)
        }
    }

    fun setGameMode(packageName: String, mode: String) {
        val clean = mode.takeIf { it in setOf("performance", "standard", "battery") } ?: return
        val game = _installedGames.value.firstOrNull { it.packageName == packageName } ?: return
        _installedGames.update { list ->
            list.map { if (it.packageName == packageName) it.copy(gameMode = clean) else it }
        }
        gamePrefs.edit().putString("mode/$packageName", clean).apply()
        gameModeRequestEpoch += 1L
        if (!game.isOptimized) {
            emitMessage("已保存" + game.appName + "的模式偏好；加入白名单后才会应用。")
            return
        }
        if (activeProfilePackage == packageName) {
            viewModelScope.launch(Dispatchers.IO) {
                if (activeProfilePackage != packageName ||
                    !_installedGames.value.any { it.packageName == packageName && it.isOptimized }
                ) return@launch
                val requestEpoch = gameModeRequestEpoch
performanceEngine.setAndroidGameMode(packageName, clean, shouldApply = {
                    requestEpoch == gameModeRequestEpoch &&
                    activeProfilePackage == packageName &&
                        telemetryHub.foregroundPackage.value == packageName &&
                        _installedGames.value.any { it.packageName == packageName && it.isOptimized }
                }).onSuccess {
                        if (_isSnapdragonProfileActive.value && isSnapdragon7Gen3) {
                            lastSnapdragonThermalModePackage = packageName
                            lastSnapdragonThermalMode = clean
                        }
                        emitMessage(game.appName + "已立即切换游戏模式。")
                    }
                    .onFailure { emitMessage("系统未接受" + game.appName + "的游戏模式请求：" + it.message) }
            }
        } else {
            emitMessage("已保存" + game.appName + "的模式偏好，下次进入游戏时应用。")
        }
    }

    fun toggleGameOptimization(game: GameProfile) {
        val updatedList = _installedGames.value.map {
            if (it.packageName == game.packageName) it.copy(isOptimized = !it.isOptimized)
            else it
        }
        _installedGames.value = updatedList
        updatedList.find { it.packageName == game.packageName }?.let { updated ->
            gamePrefs.edit().putBoolean("opt/" + updated.packageName, updated.isOptimized).apply()
            if (!updated.isOptimized) {
                val wasActive = activeProfilePackage == updated.packageName
                if (wasActive) {
                    gameModeRequestEpoch += 1L
                    activeProfilePackage = null
                    lastSnapdragonThermalModePackage = null
                    lastSnapdragonThermalMode = null
                    lastSnapdragonThermalAttemptPackage = null
                    lastSnapdragonThermalAttemptMode = null
                    lastSnapdragonThermalAttemptAtMs = 0L
                }
                viewModelScope.launch(Dispatchers.IO) {
                    performanceEngine.resetAndroidGameMode(updated.packageName, shouldReset = { activeProfilePackage != updated.packageName })
                        .onFailure {
                            Log.w(TAG, "Could not reset Game Mode for " + updated.packageName + ": " + it.message)
                            _userFeedbackMessage.emit("未能恢复" + updated.appName + "的系统默认游戏模式，请检查设备是否支持。")
                        }
                    if (wasActive) endGameSession()
                }
                emitMessage(updated.appName + "已从白名单移除；该游戏的性能模式正在恢复为系统默认。")
            } else if (telemetryHub.foregroundPackage.value == updated.packageName) {
                viewModelScope.launch(Dispatchers.IO) {
                    onForegroundChanged(updated.packageName)
                }
            }
        }
    }

    private fun applyGameProfile(game: GameProfile) {
        viewModelScope.launch {
            val results = mutableListOf<String>()
            // Android Game Mode requests are scoped to this game package; Doze standby allowlisting is intentionally excluded.
            // No global renderer or display refresh setting is changed for a game session.
            if (!game.isOptimized || activeProfilePackage != game.packageName) return@launch
            val requestedGameMode = if (_isSnapdragonProfileActive.value && isSnapdragon7Gen3) {
                Snapdragon7Gen3Policy.recommendedGameMode(_telemetryState.value.thermalStatus, game.gameMode)
            } else game.gameMode
            val requestEpoch = gameModeRequestEpoch
performanceEngine.setAndroidGameMode(game.packageName, requestedGameMode, shouldApply = {
                    requestEpoch == gameModeRequestEpoch &&
                activeProfilePackage == game.packageName &&
                    telemetryHub.foregroundPackage.value == game.packageName &&
                    _installedGames.value.any { it.packageName == game.packageName && it.isOptimized }
            }).onSuccess {
                    if (_isSnapdragonProfileActive.value && isSnapdragon7Gen3) {
                        lastSnapdragonThermalModePackage = game.packageName
                        lastSnapdragonThermalMode = requestedGameMode
                    }
                }
                .onFailure { results += "游戏模式：${it.message}" }
            if (results.isNotEmpty()) {
                Log.w(TAG, "Profile for ${game.packageName} partly applied: $results")
                _userFeedbackMessage.emit("${game.appName}有${results.size}项设置不受此设备支持，其他已执行项目不受影响。")
            }
        }
    }

    fun refreshDisplayConfig() {
        viewModelScope.launch {
            val config = performanceEngine.getDisplayConfig().getOrNull()
            if (config != null) {
                val resString = if (config.overrideWidth != null && config.overrideHeight != null) {
                    "${config.overrideWidth}x${config.overrideHeight} (Scaled)"
                } else {
                    "${config.physicalWidth}x${config.physicalHeight} (Native)"
                }
                _telemetryState.update { it.copy(displayResolution = resString) }
            }
        }
    }

    private fun loadInstalledGames() {
        viewModelScope.launch(Dispatchers.IO) {
            val pm = context.packageManager
            val target = maxRefreshRate
            val list = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .asSequence()
                .filter { it.packageName != context.packageName }
                .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 || (it.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0 }
                .filter { app ->
                    @Suppress("DEPRECATION")
                    app.category == ApplicationInfo.CATEGORY_GAME ||
                        (app.flags and ApplicationInfo.FLAG_IS_GAME) != 0 ||
                        knownGamePrefixes.any { app.packageName.startsWith(it) }
                }
                .filter { pm.getLaunchIntentForPackage(it.packageName) != null }
                .map { app ->
                    GameProfile(
                        packageName = app.packageName,
                        appName = pm.getApplicationLabel(app).toString(),
                        icon = pm.getApplicationIcon(app),
                        targetRefreshRate = target,
                        forceVulkan = false,
                        // Saved per game; newly discovered games remain OFF until the user explicitly opts in.
                        isOptimized = gamePrefs.getBoolean("opt/${app.packageName}", false),
                        isCompiled = gamePrefs.getBoolean("compiled/${app.packageName}", false),
                        gameMode = gamePrefs.getString("mode/${app.packageName}", "performance")
                            ?.takeIf { it in setOf("performance", "standard", "battery") }
                            ?: "performance"
                    )
                }
                .sortedBy { it.appName.lowercase() }
                .toList()

            withContext(Dispatchers.Main) { _installedGames.value = list }
        }
    }

    // ------------------------------------------------------------------------------------------
    // Advanced tweaks
    // ------------------------------------------------------------------------------------------

    private fun refreshAdvanced() {
        val active = performanceEngine.activeAdvancedTweaks()
        _advancedActive.value = active
        _levels.value = listOf("font", "dim", "timeout").associateWith { key ->
            if (key in active) gamePrefs.getInt("lvl/$key", 0) else 0
        }
    }

    private fun runAdvanced(name: String, label: String, apply: suspend (Boolean) -> Result<String>) {
        viewModelScope.launch {
            _isBusy.value = true
            val next = name !in _advancedActive.value
            try {
                val res = apply(next).getOrThrow()
                _advancedActive.update { if (next) it + name else it - name }
                _userFeedbackMessage.emit(res)
                reconcileEngineState()
            } catch (e: Exception) {
                _userFeedbackMessage.emit("${label}执行失败：${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    private fun applyLevel(key: String, index: Int, label: String, apply: suspend () -> Result<String>) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = apply().getOrThrow()
                gamePrefs.edit().putInt("lvl/$key", index).apply()
                _levels.update { it + (key to index) }
                _advancedActive.update { if (index == 0) it - key else it + key }
                _userFeedbackMessage.emit(res)
                reconcileEngineState()
            } catch (e: Exception) {
                _userFeedbackMessage.emit("${label}执行失败：${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun toggleCachedProcesses() = runAdvanced("cachedprocs", "Cached apps") { performanceEngine.setCachedProcessLimit(it) }
    fun toggleStayAwake() = runAdvanced("stayawake", "Stay awake") { performanceEngine.setStayAwakeWhileCharging(it) }
    fun toggleLandscapeLock() = runAdvanced("landscape", "Landscape lock") { performanceEngine.setLandscapeLock(it) }
    fun toggleRadioQuiet() = runAdvanced("radio", "Radio quiet") { performanceEngine.setRadioQuiet(it) }
    fun toggleTouchOverlay() = runAdvanced("touchoverlay", "Touch overlay") { performanceEngine.setTouchOverlay(it) }
    fun toggleNightLight() = runAdvanced("nightlight", "Night Light") { performanceEngine.setNightLight(it) }
    fun toggleGrayscale() = runAdvanced("grayscale", "Grayscale") { performanceEngine.setGrayscale(it) }
    fun toggleForceDark() = runAdvanced("forcedark", "Dark theme") { performanceEngine.setForceDark(it) }

    fun setFontLevel(i: Int) = applyLevel("font", i, "Font size") { performanceEngine.setFontScale(FONT_STEPS[i]) }
    fun setDimLevel(i: Int) = applyLevel("dim", i, "Extra Dim") { performanceEngine.setExtraDim(DIM_STEPS[i]) }
    fun setTimeoutLevel(i: Int) = applyLevel("timeout", i, "Screen timeout") { performanceEngine.setScreenTimeout(TIMEOUT_STEPS[i]) }

    fun copyDiagnostics() {
        val t = _telemetryState.value
        val adv = _advancedActive.value.joinToString().ifBlank { "无" }
        val report = buildString {
            appendLine("XZ 模式设备报告")
            appendLine("设备：${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
            appendLine("显示：${t.displayResolution} @ ${t.refreshRateHz} Hz; 全局高刷新率=${_isGlobalHighRefreshActive.value}")
            appendLine("内存：${t.ramUsedMb}/${t.ramTotalMb} MB")
            appendLine("温度：处理器 ${t.cpuTempCelsius ?: "--"} C, GPU ${t.gpuTempCelsius ?: "--"} C, battery ${t.batteryTempCelsius ?: "--"} C")
            appendLine("Shizuku：${shizukuStatus.value} (v${shizukuVersion.value})")
            appendLine("核心优化模块：${activeBoostersCount.value}; advanced: $adv")
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("HyperBoost report", report))
        emitMessage("设备报告已复制到剪贴板。")
    }

    // ------------------------------------------------------------------------------------------
    // Stability Guard: heat / low battery cap to 60 Hz, low-RAM clean during games
    // ------------------------------------------------------------------------------------------

    fun toggleStabilityGuard() {
        val next = !_stabilityGuardOn.value
        _stabilityGuardOn.value = next
        gamePrefs.edit().putBoolean("auto/guard", next).apply()
        if (next) {
            startStabilityGuard()
            emitMessage("稳定性保护已开启。")
        } else {
            stabilityJob?.cancel()
            stabilityJob = null
            telemetryHub.release("guard")
            if (guardRestoreHz != null) cleanupScope.launch { releaseRefreshCap() }
            emitMessage("稳定性保护已关闭。")
        }
    }

    private fun startStabilityGuard() {
        stabilityJob?.cancel()
        telemetryHub.acquire("guard", STABILITY_CHECK_MS) // keeps sampling alive while a game is in front
        stabilityJob = viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(STABILITY_CHECK_MS)
                if (shizukuStatus.value != ShizukuManager.ShizukuStatus.AUTHORIZED) continue
                guardTick(_telemetryState.value)
            }
        }
    }

    private suspend fun guardTick(t: TelemetryState) {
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

    private suspend fun releaseRefreshCap() {
        val hz = guardRestoreHz ?: return
        val r = if (hz > 0) performanceEngine.lockRefreshRate(hz.toFloat()) else performanceEngine.resetRefreshRate()
        if (r.isSuccess) {
            guardRestoreHz = null
            _selectedRefreshRate.value = if (hz > 0) hz else telemetryHub.telemetry.value.refreshRateHz
            _userFeedbackMessage.emit("设备温度已恢复正常，稳定性保护已解除刷新率限制。")
        }
    }

    // ------------------------------------------------------------------------------------------
    // Game Session Automation (runs only for games with Optimize switched on)
    // ------------------------------------------------------------------------------------------

    fun toggleSessionAutomation(key: String) {
        val next = _sessionAutomation.value.let { if (key in it) it - key else it + key }
        _sessionAutomation.value = next
        gamePrefs.edit().putStringSet("auto/session", next).apply()
    }

    private suspend fun startGameSession() {
        _userFeedbackMessage.emit("自动系统级游戏会话动作已停用；游戏优化只使用当前白名单包的游戏模式。")
    }

    /** Restores the previous game's package mode and only this session's own switches. */
    private suspend fun endGameSession(gamePackage: String? = null) {
        if (gamePackage != null) {
            performanceEngine.resetAndroidGameMode(gamePackage, shouldReset = { activeProfilePackage != gamePackage }).onFailure {
                Log.w(TAG, "Could not restore Game Mode for $gamePackage: ${it.message}")
                _userFeedbackMessage.emit("未能将该游戏恢复为标准模式：${it.message}")
            }
        }
        for (key in sessionApplied.toList()) {
            when (key) {
                "dnd" -> performanceEngine.setGameDnd(false).onSuccess { _isGameDndActive.value = false }
                "stayawake" -> performanceEngine.setStayAwakeWhileCharging(false)
                    .onSuccess { _advancedActive.update { it - "stayawake" } }
                "landscape" -> performanceEngine.setLandscapeLock(false)
                    .onSuccess { _advancedActive.update { it - "landscape" } }
            }
        }
        sessionApplied.clear()
    }
}