#!/usr/bin/env python3
"""Apply the narrowly scoped XZ Mode source, branding, and launcher-icon patch."""
from __future__ import annotations

import argparse
import re
import shutil
from pathlib import Path


def replace_once(text: str, old: str, new: str, label: str) -> str:
    count = text.count(old)
    if count != 1:
        raise SystemExit(f"{label}: expected exactly one target block, found {count}")
    return text.replace(old, new, 1)


def set_string(xml: str, name: str, value: str) -> str:
    pattern = rf'(<string name="{re.escape(name)}">).*?(</string>)'
    updated, count = re.subn(pattern, lambda m: m.group(1) + value + m.group(2), xml, count=1, flags=re.S)
    if count != 1:
        raise SystemExit(f"Could not find string resource: {name}")
    return updated


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("project_dir", type=Path)
    parser.add_argument("icon_file", type=Path)
    args = parser.parse_args()

    project = args.project_dir.resolve()
    icon_source = args.icon_file.resolve()
    if not icon_source.is_file():
        raise SystemExit(f"Icon asset not found: {icon_source}")

    # Fix restoreAllDefaults: bucket/original/<package> holds a user's saved standby-bucket
    # value. It is metadata, not an Android Settings namespace/key, and must only be consumed
    # by the dedicated per-app restore block later in this method.
    engine = project / "app/src/main/java/com/hyperboost/engine/core/PerformanceEngine.kt"
    source = engine.read_text(encoding="utf-8")
    old_block = '''                id.startsWith("applied/") || id.startsWith("pkgs/") || id == "dnd_orig" -> continue
                id.contains('/') -> restoreSetting(id.substringBefore('/'), id.substringAfter('/'), deleteIfNoSnapshot = false)
'''
    new_block = '''                id.startsWith("applied/") ||
                    id.startsWith("pkgs/") ||
                    id.startsWith("bucket/original/") ||
                    id == "dnd_orig" -> continue
                // Only these prefixes are real Android Settings namespaces. Other slash-delimited
                // keys are engine metadata / backup values and must never be sent to settings put.
                id.startsWith("global/") || id.startsWith("system/") || id.startsWith("secure/") ->
                    restoreSetting(id.substringBefore('/'), id.substringAfter('/'), deleteIfNoSnapshot = false)
'''
    source = replace_once(source, old_block, new_block, "restoreAllDefaults backup-key guard")
    source = replace_once(
        source,
        '''    suspend fun setSurfaceFlingerLowLatency(enable: Boolean): Result<String> =
        (if (enable) runAll(
            "SurfaceFlinger instant buffer latching enabled.",
            { putProp("debug.sf.latch_unsignaled", "1") }
        ) else runAll(
            "SurfaceFlinger standard sync restored.",
            { restoreProp("debug.sf.latch_unsignaled") },
            { restoreProp("debug.sf.early_app_phase_offset_ns") },
            { restoreProp("debug.sf.early_gl_app_phase_offset_ns") }
        )).onSuccess { markApplied("sf", enable) }
''',
        '''    suspend fun setSurfaceFlingerLowLatency(enable: Boolean): Result<String> =
        (if (enable) runAll(
            "SurfaceFlinger instant buffer latching enabled.",
            { putProp("debug.sf.latch_unsignaled", "1") }
        ) else runAll(
            "SurfaceFlinger standard sync restored.",
            { restoreProp("debug.sf.latch_unsignaled") },
            { restoreProp("debug.sf.early_app_phase_offset_ns") },
            { restoreProp("debug.sf.early_gl_app_phase_offset_ns") }
        )).onSuccess { markApplied("sf", enable) }

    /**
     * Migration safety: remove renderer/compositor overrides written by older builds.
     * Refresh-rate snapshots are restored only when the separate global-high-refresh preference
     * is not enabled by the user.
     */
    suspend fun restoreUnsafeGraphicsOverrides(restoreRefreshRate: Boolean): Result<String> {
        val result = if (restoreRefreshRate) {
            runAll(
                "Previous global graphics overrides restored.",
                { restoreProp("debug.hwui.renderer") },
                { restoreProp("debug.renderengine.backend") },
                { restoreProp("debug.sf.latch_unsignaled") },
                { restoreProp("debug.sf.early_app_phase_offset_ns") },
                { restoreProp("debug.sf.early_gl_app_phase_offset_ns") },
                { restoreSetting("system", "peak_refresh_rate") },
                { restoreSetting("system", "min_refresh_rate") }
            )
        } else {
            runAll(
                "Previous global graphics overrides restored.",
                { restoreProp("debug.hwui.renderer") },
                { restoreProp("debug.renderengine.backend") },
                { restoreProp("debug.sf.latch_unsignaled") },
                { restoreProp("debug.sf.early_app_phase_offset_ns") },
                { restoreProp("debug.sf.early_gl_app_phase_offset_ns") }
            )
        }
        return result.onSuccess {
            markApplied("vulkan", false)
            markApplied("sf", false)
        }
    }
''',
        "add safe-upgrade graphics restoration",
    )
    source = replace_once(
        source,
        '''    suspend fun forceVulkanRenderer(enable: Boolean): Result<String> =
        (if (enable) runAll(
            "Skia-Vulkan renderer forced (restart apps to apply).",
            { putProp("debug.hwui.renderer", "skiavk") },
            { putProp("debug.renderengine.backend", "skiavkthreaded") }
        ) else runAll(
            "Default renderer restored (restart apps to apply).",
            { restoreProp("debug.hwui.renderer") },
            { restoreProp("debug.renderengine.backend") }
        )).onSuccess { markApplied("vulkan", enable) }
''',
        '''    suspend fun forceVulkanRenderer(enable: Boolean): Result<String> {
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "Global Vulkan forcing is disabled because it cannot be isolated to one app."
            ))
        }
        return runAll(
            "Default renderer restored (restart apps to apply).",
            { restoreProp("debug.hwui.renderer") },
            { restoreProp("debug.renderengine.backend") }
        ).onSuccess { markApplied("vulkan", false) }
    }
''',
        "block global Vulkan enable at engine boundary",
    )
    source = replace_once(
        source,
        '''    suspend fun setSurfaceFlingerLowLatency(enable: Boolean): Result<String> =
        (if (enable) runAll(
            "SurfaceFlinger instant buffer latching enabled.",
            { putProp("debug.sf.latch_unsignaled", "1") }
        ) else runAll(
            "SurfaceFlinger standard sync restored.",
            { restoreProp("debug.sf.latch_unsignaled") },
            { restoreProp("debug.sf.early_app_phase_offset_ns") },
            { restoreProp("debug.sf.early_gl_app_phase_offset_ns") }
        )).onSuccess { markApplied("sf", enable) }
''',
        '''    suspend fun setSurfaceFlingerLowLatency(enable: Boolean): Result<String> {
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "Global SurfaceFlinger buffer-latching override is disabled to protect video composition."
            ))
        }
        return runAll(
            "SurfaceFlinger standard sync restored.",
            { restoreProp("debug.sf.latch_unsignaled") },
            { restoreProp("debug.sf.early_app_phase_offset_ns") },
            { restoreProp("debug.sf.early_gl_app_phase_offset_ns") }
        ).onSuccess { markApplied("sf", false) }
    }
''',
        "block SurfaceFlinger enable at engine boundary",
    )
    engine.write_text(source, encoding="utf-8")

    # Global renderer/compositor overrides are blocked because they cannot be safely
    # isolated to one app and can interfere with video playback across the device.
    view_model = project / "app/src/main/java/com/hyperboost/engine/ui/MainViewModel.kt"
    vm_source = view_model.read_text(encoding="utf-8")
    vm_source = replace_once(
        vm_source,
        """        const val XZ_MODE_STEPS = 7
""",
        """        const val XZ_MODE_STEPS = 5
""",
        "video-safe XZ module count",
    )
    old_count = '''    /** Count only the seven verified modules that XZ mode actually orchestrates. */
    val xzActiveModulesCount: StateFlow<Int> = combine(
        listOf(
            _isVulkanActive, _isZeroAnimationActive, _isTouchBoostActive, _isWifiGamingActive,
            _isSurfaceFlingerUncapped, _isSustainedPerfActive, _isBatteryThrottleOff
        )
    ) { values: Array<Boolean> -> values.count { it } }
'''
    new_count = '''    /** Count the five video-safe modules enabled by the one-tap XZ preset. */
    val xzActiveModulesCount: StateFlow<Int> = combine(
        listOf(
            _isZeroAnimationActive, _isTouchBoostActive, _isWifiGamingActive,
            _isSustainedPerfActive, _isBatteryThrottleOff
        )
    ) { values: Array<Boolean> -> values.count { it } }
'''
    vm_source = replace_once(vm_source, old_count, new_count, "video-safe XZ module counter")
    vm_source = replace_once(
        vm_source,
        "    /** Applies the existing seven-module XZ sequence and verifies what the device exposes. */",
        "    /** Applies the five-module video-safe XZ preset and verifies what the device exposes. */",
        "video-safe XZ sequence description",
    )
    vm_source = replace_once(
        vm_source,
        '''        step(_isVulkanActive, "Vulkan") { performanceEngine.forceVulkanRenderer(true) }
''',
        '''        // Vulkan renderer forcing and SurfaceFlinger unsignaled-buffer latching are deliberately
        // excluded from one-tap mode; keep them as explicit manual/advanced controls only.
''',
        "exclude global Vulkan from one-tap XZ",
    )
    vm_source = replace_once(
        vm_source,
        '''        step(_isSurfaceFlingerUncapped, "SurfaceFlinger") { performanceEngine.setSurfaceFlingerLowLatency(true) }
''',
        "",
        "exclude SurfaceFlinger unsignaled latching from one-tap XZ",
    )
    # Game profiles used to force the global HWUI/RenderEngine Vulkan backend by default.
    # That is not a per-app graphics setting and can interfere with video playback in other apps.
    vm_source = replace_once(
        vm_source,
        "        val forceVulkan: Boolean = true,",
        "        val forceVulkan: Boolean = false,",
        "disable default global Vulkan override in game profiles",
    )
    vm_source = replace_once(
        vm_source,
        '''            if (game.forceVulkan) {
                performanceEngine.forceVulkanRenderer(true)
                    .onSuccess { _isVulkanActive.value = true }
                    .onFailure { results += "vulkan: ${it.message}" }
            }
''',
        '''            // Do not change the global graphics backend when a game is detected.
            // Vulkan remains an explicit manual option, never an automatic profile side effect.
''',
        "remove automatic global Vulkan from game session",
    )
    vm_source = replace_once(
        vm_source,
        "                        forceVulkan = true,",
        "                        forceVulkan = false,",
        "new game profiles default to system renderer",
    )
    vm_source = replace_once(
        vm_source,
        '''        performanceEngine.lockRefreshRate(_selectedRefreshRate.value.toFloat())
            .onFailure { failures += "Refresh rate: ${it.message}" }
''',
        '''        // Preserve the system's adaptive refresh-rate policy in one-tap mode.
        // Global high refresh remains an independent, explicit user preference.
''',
        "preserve adaptive refresh for video playback",
    )
    vm_source = replace_once(
        vm_source,
        '''        val verified = listOf(
            _isVulkanActive, _isZeroAnimationActive, _isTouchBoostActive, _isWifiGamingActive,
            _isSurfaceFlingerUncapped, _isSustainedPerfActive, _isBatteryThrottleOff
        ).count { it.value }
''',
        '''        val verified = listOf(
            _isZeroAnimationActive, _isTouchBoostActive, _isWifiGamingActive,
            _isSustainedPerfActive, _isBatteryThrottleOff
        ).count { it.value }
''',
        "count only video-safe XZ modules",
    )
    vm_source = replace_once(
        vm_source,
        '''                    syncStateFromDevice()
                    cleanupLegacyDisplayOverride()
''',
        '''                    performanceEngine.restoreUnsafeGraphicsOverrides(
                        restoreRefreshRate = !_isGlobalHighRefreshActive.value
                    ).onFailure {
                        _userFeedbackMessage.emit("Old graphics overrides could not be fully restored: " + it.message)
                    }
                    syncStateFromDevice()
                    cleanupLegacyDisplayOverride()
''',
        "migrate old global graphics overrides on Shizuku authorization",
    )
    vm_source = replace_once(
        vm_source,
        '''            val targetHz = when {
                _isGlobalHighRefreshActive.value -> globalHighRefreshTargetHz()
                _isSnapdragonProfileActive.value -> maxRefreshRate
                else -> game.targetRefreshRate
            }
            val hz = _supportedRefreshRates.value
                .filter { it <= targetHz }.maxOrNull() ?: maxRefreshRate
            performanceEngine.lockRefreshRate(hz.toFloat())
                .onSuccess { profileLockedRefresh = true; _selectedRefreshRate.value = hz }
                .onFailure { results += "refresh: ${it.message}" }
''',
        '''            // Never lock display-wide refresh for one game. Android's peak/min refresh
            // settings affect every app, including video playback. Game Mode below is per-app.
''',
        "remove global refresh lock from game profile",
    )
    vm_source = replace_once(
        vm_source,
        '''    fun toggleVulkan() {
        viewModelScope.launch {
            _isBusy.value = true
            val next = !_isVulkanActive.value
            try {
                val res = performanceEngine.forceVulkanRenderer(next).getOrThrow()
                _isVulkanActive.value = next
                _userFeedbackMessage.emit(res)
                reconcileEngineState()
            } catch (e: Exception) {
                _userFeedbackMessage.emit("Vulkan error: ${e.message}")
                reconcileEngineState()
            } finally {
                _isBusy.value = false
            }
        }
    }
''',
        '''    fun toggleVulkan() {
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
''',
        "make Vulkan UI control restore-only",
    )
    vm_source = replace_once(
        vm_source,
        '''    fun toggleSurfaceFlingerLatency() {
        viewModelScope.launch {
            _isBusy.value = true
            val next = !_isSurfaceFlingerUncapped.value
            try {
                val res = performanceEngine.setSurfaceFlingerLowLatency(next).getOrThrow()
                _isSurfaceFlingerUncapped.value = next
                _userFeedbackMessage.emit(res)
                reconcileEngineState()
            } catch (e: Exception) {
                _userFeedbackMessage.emit("SurfaceFlinger error: ${e.message}")
                reconcileEngineState()
            } finally {
                _isBusy.value = false
            }
        }
    }
''',
        '''    fun toggleSurfaceFlingerLatency() {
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
''',
        "make SurfaceFlinger UI control restore-only",
    )

    # Keep only genuinely per-app game controls in game sessions. Refresh-rate locks are
    # display-wide, so a game profile must never use them.
    vm_source = replace_once(
        vm_source,
        '''            // Clamp to what the panel really supports instead of requesting a rate it doesn't have.
            // Never lock display-wide refresh for one game. Android's peak/min refresh
            // settings affect every app, including video playback. Game Mode below is per-app.
            // Do not change the global graphics backend when a game is detected.
            // Vulkan remains an explicit manual option, never an automatic profile side effect.
''',
        '''            // Android Game Mode and the doze allowlist below are scoped to this game package.
            // No global renderer or display refresh setting is changed for a game session.
''',
        "clarify app-scoped game profile",
    )
    view_model.write_text(vm_source, encoding="utf-8")

    # The Quick Settings tile has its own XZ implementation; keep it in parity with the app.
    quick_boost = project / "app/src/main/java/com/hyperboost/engine/services/QuickBoostService.kt"
    quick_source = quick_boost.read_text(encoding="utf-8")
    quick_source = quick_source.replace(
        "import com.hyperboost.engine.core.RefreshRatePolicy\n", ""
    ).replace(
        "import com.hyperboost.engine.telemetry.TelemetryHub\n", ""
    )
    quick_source = replace_once(
        quick_source,
        '''                step("Vulkan") { engine.forceVulkanRenderer(true) }
                step("Animations") { engine.setWindowAnimationScale(0f) }
                step("Touch") { engine.setTouchLatencyBoost(true) }
                step("Wi-Fi") { engine.setWifiGamingOptimization(true) }
                step("SurfaceFlinger") { engine.setSurfaceFlingerLowLatency(true) }
                step("Fixed performance") { engine.setFixedPerformanceMode(true) }
                // Do not alter Android's phantom-process cap as part of one-tap XZ.
                step("Battery Saver") { engine.setBatteryThrottlingOff(true) }

                val xzPrefs = getSharedPreferences("hyperboost_xz_mode", MODE_PRIVATE)
                val availableRates = TelemetryHub.get(this@QuickBoostService).supportedRefreshRates()
                val hz = if (xzPrefs.getBoolean("global_high_refresh_active", false)) {
                    RefreshRatePolicy.preferredGlobalRate(availableRates, 120)
                } else {
                    availableRates.maxOrNull() ?: 60
                }
                engine.lockRefreshRate(hz.toFloat())
''',
        '''                // Global renderer/compositor and display-refresh overrides are deliberately
                // excluded; they affect video apps as well as games.
                step("Animations") { engine.setWindowAnimationScale(0f) }
                step("Touch") { engine.setTouchLatencyBoost(true) }
                step("Wi-Fi") { engine.setWifiGamingOptimization(true) }
                step("Fixed performance") { engine.setFixedPerformanceMode(true) }
                // Do not alter Android's phantom-process cap as part of one-tap XZ.
                step("Battery Saver") { engine.setBatteryThrottlingOff(true) }

                val xzPrefs = getSharedPreferences("hyperboost_xz_mode", MODE_PRIVATE)
                // Preserve the system's adaptive refresh-rate policy.
''',
        "isolate Quick Settings XZ from global graphics and refresh settings",
    )
    quick_source = replace_once(
        quick_source,
        '''                    listOf(
                        it.touchBoost, it.zeroAnimations, it.vulkan, it.surfaceFlingerLatch,
                        it.fixedPerformanceMode, it.batterySaverOff, it.wifiGaming
                    ).count { active -> active }
''',
        '''                    listOf(
                        it.touchBoost, it.zeroAnimations, it.fixedPerformanceMode,
                        it.batterySaverOff, it.wifiGaming
                    ).count { active -> active }
''',
        "count only video-safe Quick Settings XZ modules",
    )
    quick_source = replace_once(
        quick_source,
        '"XZ Mode applied: $verified/7 verified"',
        '"XZ Mode applied: $verified/5 verified"',
        "update Quick Settings XZ module total",
    )
    quick_boost.write_text(quick_source, encoding="utf-8")

    # Remove the global graphics experiment switches from the dashboard; show a clear
    # compatibility note instead. The underlying engine methods are restore-only.
    dashboard = project / "app/src/main/java/com/hyperboost/engine/ui/DashboardScreen.kt"
    dashboard_source = dashboard.read_text(encoding="utf-8")
    for old_decl in (
        "    val isVulkanActive by viewModel.isVulkanActive.collectAsState()\n",
        "    val isSurfaceFlingerUncapped by viewModel.isSurfaceFlingerUncapped.collectAsState()\n",
    ):
        if dashboard_source.count(old_decl) != 1:
            raise SystemExit("DashboardScreen: expected one graphics toggle state declaration")
        dashboard_source = dashboard_source.replace(old_decl, "", 1)
    dashboard_source = replace_once(
        dashboard_source,
        '''                            isVulkanActive = isVulkanActive,
                            onToggleVulkan = { viewModel.toggleVulkan() },
                            isSurfaceFlingerUncapped = isSurfaceFlingerUncapped,
                            onToggleSurfaceFlinger = { viewModel.toggleSurfaceFlingerLatency() },
''',
        "",
        "remove global graphics toggles from dashboard call",
    )
    dashboard_source = replace_once(
        dashboard_source,
        '''    isVulkanActive: Boolean,
    onToggleVulkan: () -> Unit,
    isSurfaceFlingerUncapped: Boolean,
    onToggleSurfaceFlinger: () -> Unit,
''',
        "",
        "remove global graphics toggle parameters",
    )
    dashboard_source = replace_once(
        dashboard_source,
        '''        isWifiGamingActive,
        isVulkanActive,
        isSurfaceFlingerUncapped
    ).count { it }
''',
        '''        isWifiGamingActive
    ).count { it }
''',
        "count only app-safe dashboard modules",
    )
    dashboard_source = replace_once(
        dashboard_source,
        '            trailing = "$activeCount/5 active"',
        '            trailing = "$activeCount/3 active"',
        "update dashboard module total",
    )
    dashboard_source = replace_once(
        dashboard_source,
        '''        // 4. Force Vulkan GPU Engine Card
        EasyToggleCard(
            title = "Force Vulkan GPU Pipeline",
            description = "Requests Vulkan for supported Android UI/compositor paths; 3D games still choose their own graphics API.",
            icon = Icons.Default.Layers,
            isActive = isVulkanActive,
            onToggle = onToggleVulkan,
            tag = "toggle_vulkan"
        )

        // 5. SurfaceFlinger Uncapped Latching Card
        EasyToggleCard(
            title = "SurfaceFlinger Instant Latch",
            description = "Unsignaled buffer submission eliminates compositor queue latency",
            icon = Icons.Default.Timeline,
            isActive = isSurfaceFlingerUncapped,
            onToggle = onToggleSurfaceFlinger,
            tag = "toggle_surfaceflinger"
        )
''',
        '''        HbCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Video-safe graphics isolation",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    "Global Vulkan and SurfaceFlinger overrides are disabled because they affect the whole display pipeline, including video players. Automatic game profiles use per-app Android Game Mode and Doze allowlisting; XZ's general touch, animation, Wi-Fi and power controls remain system-wide.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }
''',
        "replace global graphics switches with video compatibility notice",
    )
    dashboard.write_text(dashboard_source, encoding="utf-8")

    view_model.write_text(vm_source, encoding="utf-8")

    # The hosted Android runner exposes the stable API 36 platform, while this source
    # declares compileSdk 37. Compile against API 36 in CI; targetSdk remains 36 and the
    # app remains installable/runnable on newer Android releases (including API 37).
    gradle_file = project / "app/build.gradle.kts"
    gradle_source = gradle_file.read_text(encoding="utf-8")
    old_sdk_block = '''  // Android 17 is API 37. Keep targetSdk at 36 until the API 37 runtime behavior
  // changes have been exercised on physical devices.
  compileSdk = 37
'''
    new_sdk_block = '''  // Use the stable API 36 platform available in hosted CI. targetSdk remains 36;
  // the app continues to run on newer Android releases.
  compileSdk = 36
'''
    gradle_file.write_text(
        replace_once(gradle_source, old_sdk_block, new_sdk_block, "compile SDK compatibility"),
        encoding="utf-8",
    )

    # MainActivity uses rememberSaveable for Compose UI state. The original source omitted
    # its saveable-package import, which causes unresolved-reference errors and cascading
    # lambda-parameter inference errors during Kotlin compilation.
    activity = project / "app/src/main/java/com/hyperboost/engine/MainActivity.kt"
    activity_source = activity.read_text(encoding="utf-8")
    saveable_import = "import androidx.compose.runtime.saveable.rememberSaveable"
    wrong_saveable_import = "import androidx.compose.runtime.rememberSaveable"
    if "rememberSaveable" in activity_source:
        if wrong_saveable_import in activity_source:
            activity_source = activity_source.replace(wrong_saveable_import, saveable_import)
        elif saveable_import not in activity_source:
            import_lines = [i for i, line in enumerate(activity_source.splitlines()) if line.startswith("import ")]
            if not import_lines:
                raise SystemExit("MainActivity.kt: expected imports but found none")
            activity_lines = activity_source.splitlines()
            activity_lines.insert(import_lines[-1] + 1, saveable_import)
            activity_source = "\n".join(activity_lines) + "\n"
        if wrong_saveable_import in activity_source:
            raise SystemExit("MainActivity.kt: incorrect rememberSaveable import remains")
        activity.write_text(activity_source, encoding="utf-8")

    # Rename the launcher/app labels while preserving package ID and upgrade compatibility.
    strings = project / "app/src/main/res/values/strings.xml"
    xml = strings.read_text(encoding="utf-8")
    for key, value in (
        ("app_name", "XZ模式"),
        ("app_full_title", "XZ模式"),
        ("quick_settings_tile_label", "XZ模式"),
        ("accessibility_service_name", "XZ模式游戏检测"),
    ):
        xml = set_string(xml, key, value)
    strings.write_text(xml, encoding="utf-8")

    # Use the user's uploaded character image for both adaptive launcher icon variants.
    res = project / "app/src/main/res"
    icon_dir = res / "drawable-nodpi"
    icon_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(icon_source, icon_dir / "xz_mode_icon.webp")
    icon_xml_dir = res / "mipmap-anydpi-v26"
    for name in ("ic_launcher.xml", "ic_launcher_round.xml"):
        path = icon_xml_dir / name
        xml = path.read_text(encoding="utf-8")
        old_foreground = '@drawable/ic_launcher_foreground'
        count = xml.count(old_foreground)
        if count < 1:
            raise SystemExit(f"{name}: launcher foreground reference not found")
        # Both the adaptive foreground and monochrome layer intentionally use the new image.
        xml = xml.replace(old_foreground, '@drawable/xz_mode_icon')
        path.write_text(xml, encoding="utf-8")

    print("XZ Mode patch applied:")
    print("- restoreAllDefaults now skips bucket/original backup metadata")
    print("- launcher, quick settings, and accessibility labels renamed to XZ模式")
    print("- adaptive launcher icon updated from the supplied image")
    print("- global graphics overrides are blocked; old renderer/compositor snapshots are restored")
    print("- game profiles and Quick Settings XZ do not set global graphics or refresh-rate overrides")
    print("- dashboard replaces global graphics toggles with a video-compatibility notice")


if __name__ == "__main__":
    main()
