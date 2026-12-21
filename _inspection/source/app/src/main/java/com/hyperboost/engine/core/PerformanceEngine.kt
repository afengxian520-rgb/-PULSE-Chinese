// app/src/main/java/com/hyperboost/engine/core/PerformanceEngine.kt
package com.hyperboost.engine.core

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.util.Log
import com.hyperboost.engine.telemetry.FrameParsers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Executes system tuning through rootless (Shizuku / ADB-level) shell commands.
 *
 * Safety model:
 *  - Every `settings` key and system property the engine changes is snapshotted ONCE (the user's
 *    original value) and restored verbatim on reset, instead of assuming "factory defaults".
 *  - Package names / hostnames are validated and every value is shell-quoted (no injection).
 *  - Tweaks that depend on the Android version or the OEM are best-effort and report why they
 *    were skipped rather than failing the whole boost.
 */
class PerformanceEngine(
    context: Context,
    private val shell: ShellRunner = ShizukuShellRunner
) {

    companion object {
        private const val TAG = "PerformanceEngine"
        private const val PREFS = "hyperboost_snapshots"
        private const val UNSET = "\u0000unset"

        // DNS Hostnames
        const val DNS_CLOUDFLARE = "one.one.one.one"
        const val DNS_GOOGLE = "dns.google"
        const val DNS_ADGUARD = "dns.adguard.com"

        private val SAFE_PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
        private val SAFE_HOST = Regex("^[A-Za-z0-9]([A-Za-z0-9.-]{0,251}[A-Za-z0-9])?$")

        /** Flag names for the advanced tweaks (see "Deep customization" section below). */
        private val ADVANCED_FLAGS = listOf(
            "cachedprocs", "stayawake", "landscape", "radio", "touchoverlay",
            "nightlight", "grayscale", "forcedark", "dim", "font", "timeout"
        )
    }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // All per-package Game Mode changes and restores share this lock.
    private val gameModeMutex = Mutex()

    data class DisplayConfig(
        val physicalWidth: Int,
        val physicalHeight: Int,
        val overrideWidth: Int?,
        val overrideHeight: Int?,
        val physicalDensity: Int,
        val overrideDensity: Int?
    )

    // ------------------------------------------------------------------------------------------
    // Low-level helpers
    // ------------------------------------------------------------------------------------------

    private fun requirePackage(packageName: String) {
        require(SAFE_PACKAGE.matches(packageName)) { "Invalid package name: $packageName" }
    }

    private fun ShizukuShellExecutor.ShellResult.errorText(): String =
        stderr.ifBlank { stdout }.ifBlank { "exit code $exitCode" }

    /** Runs a command; success only when exit code == 0. */
    private suspend fun exec(
        command: String,
        okMessage: String,
        failPrefix: String,
        timeoutMs: Long = ShizukuShellExecutor.DEFAULT_TIMEOUT_MS
    ): Result<String> = withContext(Dispatchers.IO) {
        Log.i(TAG, command)
        shell.execute(command, timeoutMs).mapCatching {
            if (it.exitCode == 0) okMessage else throw RuntimeException("$failPrefix: ${it.errorText()}")
        }
    }

    private suspend fun readOut(command: String): String? =
        shell.execute(command).getOrNull()?.takeIf { it.exitCode == 0 }?.stdout?.trim()

    // ---- settings (snapshot + restore) -------------------------------------------------------

    private suspend fun snapshotSetting(ns: String, key: String) {
        val id = "$ns/$key"
        if (prefs.contains(id)) return
        val value = readOut("settings get $ns $key") ?: return
        prefs.edit().putString(id, if (value.isEmpty() || value == "null") UNSET else value).apply()
    }

    /** Writes a setting, then READS IT BACK so a silently ignored write is reported, not faked. */
    private suspend fun putSetting(ns: String, key: String, value: String): Result<Unit> {
        snapshotSetting(ns, key)
        if (!prefs.contains("$ns/$key")) {
            return Result.failure(IllegalStateException(
                "Cannot safely change $ns/$key because its original value could not be read."
            ))
        }
        val write = shell.execute("settings put $ns $key ${ShizukuShellExecutor.quote(value)}").mapCatching {
            if (it.exitCode != 0) throw RuntimeException("settings put $key: ${it.errorText()}")
        }
        if (write.isFailure) return write
        val now = readOut("settings get $ns $key")
        val actualNumber = now?.toFloatOrNull()
        val requestedNumber = value.toFloatOrNull()
        val same = now == value || (actualNumber != null && requestedNumber != null && actualNumber == requestedNumber)
        return if (same) Result.success(Unit)
        else Result.failure(RuntimeException("$key was ignored by this device (still '$now')"))
    }

    /**
     * Restores the user's original value. If no snapshot was captured (for example, because the
     * initial read failed), leave the setting untouched by default. Deletion must be explicitly
     * requested because deleting an unknown prior value can silently change the user's setup.
     */
    private suspend fun restoreSetting(ns: String, key: String, deleteIfNoSnapshot: Boolean = false): Result<Unit> {
        val id = "$ns/$key"
        val saved = prefs.getString(id, null)
        val cmd = when {
            saved == null && !deleteIfNoSnapshot -> return Result.success(Unit)
            saved == null || saved == UNSET -> "settings delete $ns $key"
            else -> "settings put $ns $key ${ShizukuShellExecutor.quote(saved)}"
        }
        return shell.execute(cmd).mapCatching {
            if (it.exitCode != 0) throw RuntimeException("restore $key: ${it.errorText()}")
            val actual = readOut("settings get $ns $key")
            val expected = saved
            val restored = if (expected == null || expected == UNSET) {
                actual.isNullOrBlank() || actual == "null"
            } else {
                val actualNumber = actual?.toFloatOrNull()
                val expectedNumber = expected.toFloatOrNull()
                actual == expected || (actualNumber != null && expectedNumber != null && actualNumber == expectedNumber)
            }
            if (!restored) throw RuntimeException("restore $key was not verified (read '$actual')")
            prefs.edit().remove(id).apply()
        }
    }

    // ---- system properties (snapshot + restore) ----------------------------------------------

    private suspend fun snapshotProp(key: String) {
        val id = "prop/$key"
        if (prefs.contains(id)) return
        val value = readOut("getprop $key") ?: return
        prefs.edit().putString(id, value).apply()
    }

    private suspend fun putProp(key: String, value: String): Result<Unit> {
        snapshotProp(key)
        if (!prefs.contains("prop/$key")) {
            return Result.failure(IllegalStateException(
                "Cannot safely change property $key because its original value could not be read."
            ))
        }
        val write = shell.execute("setprop $key ${ShizukuShellExecutor.quote(value)}").mapCatching {
            if (it.exitCode != 0) throw RuntimeException("setprop $key: ${it.errorText()}")
        }
        if (write.isFailure) return write
        val now = readOut("getprop $key")
        return if (now == value) Result.success(Unit)
        else Result.failure(RuntimeException("$key was blocked by this ROM (still '$now')"))
    }

    private suspend fun restoreProp(key: String): Result<Unit> {
        val id = "prop/$key"
        val saved = prefs.getString(id, null) ?: return Result.success(Unit)
        return shell.execute("setprop $key ${ShizukuShellExecutor.quote(saved)}").mapCatching {
            if (it.exitCode != 0) throw RuntimeException("restore $key: ${it.errorText()}")
            val actual = readOut("getprop $key")
            if (actual != saved) throw RuntimeException("restore property $key was not verified (read '$actual')")
            prefs.edit().remove(id).apply()
        }
    }

    // ---- device_config snapshots ---------------------------------------------------------------

    private suspend fun snapshotDeviceConfig(namespace: String, key: String) {
        val id = "device_config/$namespace/$key"
        if (prefs.contains(id)) return
        val value = readOut("device_config get $namespace $key") ?: return
        prefs.edit().putString(id, if (value.isBlank() || value == "null") UNSET else value).apply()
    }

    /** Writes a device_config value and confirms the namespace reports the new value. */
    private suspend fun putDeviceConfig(namespace: String, key: String, value: String): Result<Unit> {
        snapshotDeviceConfig(namespace, key)
        if (!prefs.contains("device_config/$namespace/$key")) {
            return Result.failure(IllegalStateException(
                "Cannot safely change device_config $namespace/$key because its original value could not be read."
            ))
        }
        val write = shell.execute(
            "device_config put $namespace $key ${ShizukuShellExecutor.quote(value)}"
        ).mapCatching {
            if (it.exitCode != 0) throw RuntimeException("device_config put $key: ${it.errorText()}")
        }
        if (write.isFailure) return write
        val actual = readOut("device_config get $namespace $key")
        return if (actual == value) Result.success(Unit)
        else Result.failure(RuntimeException("device_config $namespace/$key was not verified (read '$actual')"))
    }

    /** Restores the exact original device_config value, including an originally unset key. */
    private suspend fun restoreDeviceConfig(namespace: String, key: String): Result<Unit> {
        val id = "device_config/$namespace/$key"
        val saved = prefs.getString(id, null) ?: return Result.success(Unit)
        val command = if (saved == UNSET) {
            "device_config delete $namespace $key"
        } else {
            "device_config put $namespace $key ${ShizukuShellExecutor.quote(saved)}"
        }
        val write = shell.execute(command)
        if (write.isFailure) return Result.failure(write.exceptionOrNull() ?: RuntimeException("restore device_config $key failed"))
        val response = write.getOrThrow()
        if (response.exitCode != 0) {
            return Result.failure(RuntimeException("restore device_config $key: ${response.errorText()}"))
        }
        val actual = readOut("device_config get $namespace $key")
        val restored = if (saved == UNSET) actual.isNullOrBlank() || actual == "null" else actual == saved
        if (!restored) {
            return Result.failure(RuntimeException("device_config $namespace/$key restore not verified (read '$actual')"))
        }
        prefs.edit().remove(id).apply()
        return Result.success(Unit)
    }

    private fun markApplied(name: String, applied: Boolean) {
        prefs.edit().putBoolean("applied/$name", applied).apply()
    }

    private fun wasApplied(name: String): Boolean = prefs.getBoolean("applied/$name", false)

    /**
     * True when XZ has any outstanding change or recovery marker. Some OEM builds accept a
     * request but do not expose its state through dumpsys; the master switch must remain available
     * so the user can still restore the original snapshot. Snapshot keys also catch partial writes
     * when a multi-step module fails halfway through. Phantom-process policy is intentionally not
     * part of XZ mode; it remains a separate advanced setting.
     */
    fun hasPendingXzModeChanges(includeRefreshRate: Boolean = true): Boolean {
        val flags = listOf("vulkan", "anim", "touch", "wifi", "wifill", "sf", "sustained", "battery")
        if (flags.any(::wasApplied)) return true

        val snapshots = setOf(
            "prop/debug.hwui.renderer", "prop/debug.renderengine.backend",
            "global/window_animation_scale", "global/transition_animation_scale",
            "global/animator_duration_scale", "system/touch_prediction_status",
            "secure/long_press_timeout", "prop/debug.touch.press.debounce",
            "global/wifi_suspend_optimizations_enabled", "global/wifi_scan_always_enabled",
            "prop/debug.sf.latch_unsignaled", "prop/debug.sf.early_app_phase_offset_ns",
            "prop/debug.sf.early_gl_app_phase_offset_ns",
            "global/low_power", "global/adaptive_battery_management_enabled",
            "system/peak_refresh_rate", "system/min_refresh_rate"
        )
        val relevantSnapshots = if (includeRefreshRate) snapshots else snapshots - setOf(
            "system/peak_refresh_rate", "system/min_refresh_rate"
        )
        return relevantSnapshots.any(prefs::contains)
    }

    /** Packages we changed (doze whitelist / game mode / standby bucket) so Restore can undo them. */
    private fun trackPackage(kind: String, pkg: String) {
        val set = prefs.getStringSet("pkgs/$kind", emptySet()).orEmpty().toMutableSet()
        set.add(pkg)
        prefs.edit().putStringSet("pkgs/$kind", set).apply()
    }

    private fun trackedPackages(kind: String): Set<String> =
        prefs.getStringSet("pkgs/$kind", emptySet()).orEmpty().toSet()

    private fun clearTracked(kind: String) {
        prefs.edit().remove("pkgs/$kind").apply()
    }

    /** Experimental tweaks that many ROMs ignore: try them, but never fail the whole feature. */
    private suspend fun soft(block: suspend () -> Result<Unit>): Result<Unit> {
        block()
        return Result.success(Unit)
    }

    /** Runs [steps] in order, collecting failures. Success if no step failed. */
    private suspend fun runAll(okMessage: String, vararg steps: suspend () -> Result<Unit>): Result<String> {
        val errors = mutableListOf<String>()
        for (step in steps) {
            step().onFailure { errors += it.message ?: "unknown error" }
        }
        return if (errors.isEmpty()) Result.success(okMessage)
        else Result.failure(RuntimeException(errors.joinToString("; ")))
    }

    // ------------------------------------------------------------------------------------------
    // Display
    // ------------------------------------------------------------------------------------------

    /**
     * Reset display resolution to the native panel size. Resolution/scale changes were removed;
     * these reset paths remain for "Restore" and for cleaning up overrides from older builds.
     */
    suspend fun resetDisplayResolution(): Result<String> =
        exec("wm size reset", "显示分辨率已恢复为原生值。", "恢复显示分辨率失败")
            .onSuccess { markApplied("display", false) }

    /** Reset display density (DPI) to native. */
    suspend fun resetDisplayDensity(): Result<String> =
        exec("wm density reset", "显示密度已恢复为系统默认值。", "恢复显示密度失败")
            .onSuccess { markApplied("display", false) }

    /** Global refresh-rate writes are disabled in strict game-only isolation mode. */
    suspend fun lockRefreshRate(hz: Float): Result<String> =
        Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：禁止修改全局刷新率；请由 Android 与设备固件自行管理。"
        ))

    /** Restore the user's original (usually dynamic) refresh-rate behaviour. */
    suspend fun resetRefreshRate(): Result<String> = runAll(
        "已恢复系统自适应刷新率。",
        { restoreSetting("system", "peak_refresh_rate") },
        { restoreSetting("system", "min_refresh_rate") }
    )

    // ------------------------------------------------------------------------------------------
    // GPU / compositor
    // ------------------------------------------------------------------------------------------

    /**
     * Force the Skia-Vulkan pipeline for HWUI and RenderEngine. (Valid values are `skiavk` /
     * `skiavkthreaded` — the literal string "vulkan" is silently ignored by Android.)
     * Applies to apps launched after the change.
     */
    suspend fun forceVulkanRenderer(enable: Boolean): Result<String> {
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "全局 Vulkan 强制已停用，因为无法将其限制到单个应用。"
            ))
        }
        return runAll(
            "默认图形渲染器已恢复；重新打开应用后生效。",
            { restoreProp("debug.hwui.renderer") },
            { restoreProp("debug.renderengine.backend") }
        ).onSuccess { markApplied("vulkan", false) }
    }

    /** SurfaceFlinger low-latency unsignaled buffer latching. */
    suspend fun setSurfaceFlingerLowLatency(enable: Boolean): Result<String> {
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "全局 SurfaceFlinger 缓冲区覆写已停用，以保护视频合成兼容性。"
            ))
        }
        return runAll(
            "SurfaceFlinger 标准同步设置已恢复。",
            { restoreProp("debug.sf.latch_unsignaled") },
            { restoreProp("debug.sf.early_app_phase_offset_ns") },
            { restoreProp("debug.sf.early_gl_app_phase_offset_ns") }
        ).onSuccess { markApplied("sf", false) }
    }

    /**
     * Migration safety: remove renderer/compositor overrides written by older builds.
     * Refresh-rate snapshots are restored only when the separate global-high-refresh preference
     * is not enabled by the user.
     */
    suspend fun restoreUnsafeGraphicsOverrides(restoreRefreshRate: Boolean): Result<String> {
        val result = if (restoreRefreshRate) {
            runAll(
                "旧版全局图形设置已恢复。",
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
                "旧版全局图形设置已恢复。",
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

    // ------------------------------------------------------------------------------------------
    // Input / UI responsiveness
    // ------------------------------------------------------------------------------------------

    /** Global animation scaling is locked in game-only mode; the restore path remains available. */
    suspend fun setWindowAnimationScale(scale: Float): Result<String> =
        Result.failure(UnsupportedOperationException(
            "为避免影响视频播放器和其他应用，已锁定全局窗口动画设置。"
        ))

    /** Restore the user's own animation scales. */
    suspend fun restoreWindowAnimationScale(): Result<String> = runAll(
        "窗口动画已恢复为系统原始设置。",
        { restoreSetting("global", "window_animation_scale") },
        { restoreSetting("global", "transition_animation_scale") },
        { restoreSetting("global", "animator_duration_scale") }
    ).onSuccess { markApplied("anim", false) }

    /**
     * Enables only the touch-prediction setting the engine can verify.
     * Long-press timing and undocumented debounce properties are left unchanged.
     */
    suspend fun setTouchLatencyBoost(enable: Boolean): Result<String> {
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不再写入系统级触控设置。"
            ))
        }
        if (enable) {
            // Do not alter long-press timing or undocumented debounce properties globally.
            // Those can change normal interaction without a reliable frame-time benefit.
            val primary = putSetting("system", "touch_prediction_status", "1")

            return primary.fold(
                onSuccess = {
                    markApplied("touch", true)
                    Result.success(
                        "触控预测设置已写入并验证；未修改未经验证的全局触控参数。"
                    )
                },
                onFailure = {
                    markApplied("touch", false)
                    Result.failure(
                        RuntimeException(
                            "This device did not accept touch prediction (${it.message}). Touch latency was not changed.",
                            it
                        )
                    )
                }
            )
        }
        return runAll(
            "触控相关设置已恢复。",
            { restoreSetting("system", "pointer_speed") },
            { restoreSetting("system", "touch_prediction_status") },
            { restoreSetting("secure", "long_press_timeout") },
            { restoreProp("debug.touch.press.debounce") }
        ).onSuccess { markApplied("touch", false) }
    }

    // ------------------------------------------------------------------------------------------
    // Network
    // ------------------------------------------------------------------------------------------

    /** Disable Wi-Fi power-save sleeping and turn on the framework's Wi-Fi low-latency mode. */
    suspend fun setWifiGamingOptimization(enable: Boolean): Result<String> {
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不再修改全局 Wi-Fi 省电或低延迟设置。"
            ))
        }
        if (enable) {
            val primary = putSetting("global", "wifi_suspend_optimizations_enabled", "0")
            soft { putSetting("global", "wifi_scan_always_enabled", "0") }

            // Android 10+; best effort. Do not claim it worked if the command was rejected.
            val lowLatency = shell.execute("cmd wifi force-low-latency-mode enabled")
                .getOrNull()?.exitCode == 0
            if (lowLatency) markApplied("wifill", true)

            return primary.fold(
                onSuccess = {
                    markApplied("wifi", true)
                    Result.success(
                        if (lowLatency) {
                            "Wi-Fi 低延迟模式已启用并确认。"
                        } else {
                            "Wi-Fi power-save setting applied. The extra low-latency command is not supported on this ROM."
                        }
                    )
                },
                onFailure = {
                    markApplied("wifi", false)
                    Result.failure(
                        RuntimeException(
                            "This device did not accept the Wi-Fi power-save setting (${it.message}).",
                            it
                        )
                    )
                }
            )
        }
        return runAll(
            "Wi-Fi 标准省电策略已恢复。",
            { restoreSetting("global", "wifi_suspend_optimizations_enabled") },
            { restoreSetting("global", "wifi_scan_always_enabled") },
            {
                if (wasApplied("wifill")) {
                    shell.execute("cmd wifi force-low-latency-mode disabled")
                    markApplied("wifill", false)
                }
                Result.success(Unit)
            }
        ).onSuccess { markApplied("wifi", false) }
    }

    /** Private DNS hostname for lower-latency lookups (null/blank = turn Private DNS off). */
    suspend fun setPrivateDns(hostname: String?): Result<String> {
        if (!hostname.isNullOrBlank()) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不允许修改影响所有应用的私人 DNS。"
            ))
        }
        if (hostname.isNullOrBlank()) {
            return runAll(
                "私人 DNS 已恢复为系统默认设置。",
                { restoreSetting("global", "private_dns_mode") },
                { restoreSetting("global", "private_dns_specifier") }
            )
        }
        if (!SAFE_HOST.matches(hostname)) return Result.failure(IllegalArgumentException("Invalid DNS hostname"))
        return runAll(
            "Private DNS configured to $hostname",
            { putSetting("global", "private_dns_mode", "hostname") },
            { putSetting("global", "private_dns_specifier", hostname) }
        )
    }

    // ------------------------------------------------------------------------------------------
    // NEW: power / thermal / background-process rootless tweaks
    // ------------------------------------------------------------------------------------------

    /**
     * Android Fixed Performance Mode. The device chooses a fixed CPU/GPU operating point; this is
     * not a maximum-frequency lock and does not guarantee higher FPS. Android documents that the
     * operating point is device-specific and the mode can still overheat, so firmware thermal
     * protection remains enabled. Android 11+.
     */
    suspend fun setFixedPerformanceMode(enable: Boolean): Result<String> {
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不允许开启系统级固定性能模式；设备调度与温控由固件管理。"
            ))
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return Result.failure(UnsupportedOperationException("Fixed Performance Mode needs Android 11+"))
        }
        val r = exec(
            "cmd power set-fixed-performance-mode-enabled $enable",
            if (enable) "Power HAL accepted Fixed Performance Mode request; the device selects the CPU/GPU operating point." else "Fixed Performance Mode disable request accepted.",
            "Fixed Performance Mode unsupported on this device"
        )
        if (r.isFailure) return r

        // The shell command returns failure when Power HAL rejects the mode. Some OEM dumpsys
        // builds do not publish this state, so keep a restoration marker even when read-back is
        // unavailable; never describe that case as independently verified.
        if (!enable) {
            markApplied("sustained", false)
            return r
        }

        val actual = readFixedPerformanceMode()
        return when (actual) {
            true -> {
                markApplied("sustained", true)
                r
            }
            false -> {
                markApplied("sustained", false)
                Result.failure(RuntimeException("Power HAL accepted the request, but the reported state remains OFF."))
            }
            null -> {
                markApplied("sustained", true)
                Result.failure(RuntimeException(
                    "Power HAL accepted the request, but this ROM does not expose a readable state. It is not counted as verified; XZ keeps a restore marker."
                ))
            }
        }
    }

    /** Real Fixed Performance Mode state from the power service, or null if it can't be read. */
    suspend fun readFixedPerformanceMode(): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        // Android exposes the setter through `cmd power`; state is read from PowerManagerService.
        // There is no portable `cmd power get-fixed-performance-mode-enabled` command.
        val out = readOut(
            "dumpsys power 2>/dev/null | grep -m1 'mFixedPerformanceModeEnabled=' | sed 's/.*mFixedPerformanceModeEnabled=//'"
        )?.lowercase()
        if (out.isNullOrBlank()) return null
        return when {
            out.contains("false") || out.contains("disabled") || out.contains("not enabled") -> false
            out.contains("true") || out.contains("enabled") -> true
            else -> null
        }
    }

    /** Backwards-compatible names used by older integrations. */
    @Deprecated("Use setFixedPerformanceMode()")
    suspend fun setSustainedPerformance(enable: Boolean): Result<String> = setFixedPerformanceMode(enable)

    @Deprecated("Use readFixedPerformanceMode()")
    suspend fun readSustainedPerformance(): Boolean? = readFixedPerformanceMode()

    /** Silence notifications / heads-up popups while gaming (priority-only Do Not Disturb). */
    suspend fun setGameDnd(enable: Boolean): Result<String> {
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：游戏优化不会修改系统级通知勿扰状态。"
            ))
        }
        if (enable) {
            if (!wasApplied("dnd")) {
                // remember what the user had (0 = off, 1 = priority, 2 = total silence, 3 = alarms only)
                val orig = readOut("settings get global zen_mode")?.toIntOrNull() ?: 0
                prefs.edit().putInt("dnd_orig", orig).apply()
            }
            val r = exec(
                "cmd notification set_dnd priority",
                "游戏勿扰模式已开启。",
                "Failed to change Do Not Disturb"
            )
            if (r.isFailure) return r
            val zen = readOut("settings get global zen_mode")?.toIntOrNull()
            if (zen != null && zen == 0) {
                return Result.failure(RuntimeException("Do Not Disturb did not turn on (system zen_mode is still 0)"))
            }
            markApplied("dnd", true)
            return r
        }
        val orig = prefs.getInt("dnd_orig", 0)
        val mode = when (orig) { 1 -> "priority"; 2 -> "none"; 3 -> "alarms"; else -> "off" }
        val r = exec("cmd notification set_dnd $mode", "游戏勿扰模式已恢复。", "Failed to restore Do Not Disturb")
        if (r.isSuccess) markApplied("dnd", false)
        return r
    }

    /**
     * Android 12+ kills "phantom" child processes of apps once more than 32 exist, which causes
     * random game / emulator crashes. Lift that limit and stop the monitor.
     */
    suspend fun setPhantomProcessProtection(enable: Boolean): Result<String> {
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不修改影响所有应用的后台进程限制。"
            ))
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return Result.failure(UnsupportedOperationException("Phantom-process limit only exists on Android 12+"))
        }
        return (if (enable) runAll(
            "后台进程保护设置已应用。",
            { putSetting("global", "settings_enable_monitor_phantom_procs", "false") },
            { putDeviceConfig("activity_manager", "max_phantom_processes", "2147483647") }
        ) else runAll(
            "后台进程保护设置已恢复为原始值。",
            { restoreSetting("global", "settings_enable_monitor_phantom_procs") },
            { restoreDeviceConfig("activity_manager", "max_phantom_processes") }
        )).onSuccess { markApplied("phantom", enable) }
    }

    /** Toggle Battery Saver and Adaptive Battery policies; this does not set CPU frequency limits. */
    suspend fun setBatteryThrottlingOff(enable: Boolean): Result<String> {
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

    /** Kill all cached background processes to free RAM (foreground app is untouched). */
    suspend fun killBackgroundApps(): Result<String> =
        Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不会结束或清理其他应用的后台进程。"
        ))

    /** Trim cached app data. */
    suspend fun trimSystemCaches(): Result<String> =
        Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不会对所有应用执行全局缓存整理。"
        ))

    /** Run the idle-maintenance job now: fstrim + background dexopt for faster storage and app starts. */
    suspend fun runStorageMaintenance(): Result<String> =
        Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：不触发全系统存储维护或其他应用的后台代码优化。"
        ))

    // ------------------------------------------------------------------------------------------
    // Per-app tuning
    // ------------------------------------------------------------------------------------------

    /**
     * Package-scoped ART speed-profile compilation.
     * A successful shell exit is not enough: ART may fall back to the verify filter when no
     * usable profile exists. Only report success when verbose output confirms speed-profile.
     */
    suspend fun compileAppSpeedProfile(packageName: String, shouldCompile: () -> Boolean): Result<String> = withContext(Dispatchers.IO) {
        if (!shouldCompile()) {
            return@withContext Result.failure(IllegalStateException("该游戏已不在有效白名单状态，或当前正在运行；已跳过预编译。"))
        }
        val validation = runCatching { requirePackage(packageName) }
        if (validation.isFailure) {
            return@withContext Result.failure(validation.exceptionOrNull() ?: IllegalArgumentException("应用包名无效"))
        }
        val command = "cmd package compile -m speed-profile -f -v $packageName"
        val shellResult = shell.execute(command, ShizukuShellExecutor.LONG_TIMEOUT_MS).getOrElse {
            return@withContext Result.failure(it)
        }
        if (shellResult.exitCode != 0) {
            return@withContext Result.failure(RuntimeException(
                "ART 应用代码预编译失败：" + shellResult.stderr.ifBlank { shellResult.stdout }
            ))
        }
        val output = shellResult.stdout + "\n" + shellResult.stderr
        when {
            Regex("actualCompilerFilter\\s*=\\s*speed-profile", RegexOption.IGNORE_CASE).containsMatchIn(output) ->
                Result.success(packageName + "：已确认使用 ART speed-profile 预编译。")
            Regex("actualCompilerFilter\\s*=\\s*verify", RegexOption.IGNORE_CASE).containsMatchIn(output) ->
                Result.failure(UnsupportedOperationException(
                    packageName + "：系统没有可用的应用使用画像，ART 仅执行校验，未确认预编译。"
                ))
            else ->
                Result.failure(UnsupportedOperationException(
                    packageName + "：系统未返回可核验的 ART 编译过滤器状态，不能确认预编译已生效。"
                ))
        }
    }

    /** Whitelist an active game from Doze throttling. */
    suspend fun whitelistAppFromDoze(packageName: String): Result<String> = runCatching {
        requirePackage(packageName)
    }.fold(
        onSuccess = {
            trackPackage("doze", packageName)
            exec("dumpsys deviceidle whitelist +$packageName", "$packageName exempt from battery throttling.", "Failed to whitelist")
        },
        onFailure = { Result.failure<String>(it) }
    )

    /** Read supported modes for one package. Read-only and never changes another application. */
    internal suspend fun readAndroidGameModes(packageName: String): Result<GameModeInfo> =
        gameModeMutex.withLock {
            val validation = runCatching { requirePackage(packageName) }
            if (validation.isFailure) {
                return@withLock Result.failure(validation.exceptionOrNull() ?: IllegalArgumentException("应用包名无效"))
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                return@withLock Result.failure(UnsupportedOperationException("安卓游戏模式需要 Android 12 或更新版本"))
            }
            val output = readOut("cmd game list-modes $packageName")
                ?: return@withLock Result.failure(UnsupportedOperationException("系统未开放该游戏的模式信息"))
            val info = GameModeOutputParser.parse(output)
                ?: return@withLock Result.failure(UnsupportedOperationException("系统返回的游戏模式信息无法解析"))
            if (info.currentMode == "unsupported" ||
                info.availableModes.none { it in setOf("standard", "performance", "battery") }
            ) {
                return@withLock Result.failure(UnsupportedOperationException("该应用未被系统识别为支持游戏模式的游戏"))
            }
            Result.success(info)
        }

    /**
     * Apply Android Game Mode to one explicitly whitelisted foreground game.
     * A live eligibility predicate is mandatory and evaluated inside the engine mutex.
     */
    suspend fun setAndroidGameMode(
        packageName: String,
        mode: String,
        shouldApply: () -> Boolean
    ): Result<String> = gameModeMutex.withLock {
        if (!shouldApply()) {
            return@withLock Result.failure(IllegalStateException("游戏会话已结束或应用已退出白名单，已跳过过期模式请求。"))
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return@withLock Result.failure(UnsupportedOperationException("安卓游戏模式需要 Android 12 或更新版本"))
        }
        val validation = runCatching {
            requirePackage(packageName)
            require(mode in setOf("standard", "performance", "battery")) { "Invalid game mode" }
        }
        if (validation.isFailure) {
            return@withLock Result.failure(validation.exceptionOrNull() ?: IllegalArgumentException("游戏模式参数无效"))
        }

        val output = readOut("cmd game list-modes $packageName")
            ?: return@withLock Result.failure(UnsupportedOperationException("系统未开放该游戏的模式信息"))
        val info = GameModeOutputParser.parse(output)
            ?: return@withLock Result.failure(UnsupportedOperationException("系统返回的游戏模式信息无法解析"))
        if (info.currentMode == "unsupported" ||
            info.availableModes.none { it in setOf("standard", "performance", "battery") }
        ) {
            return@withLock Result.failure(UnsupportedOperationException("该应用不支持 Android 游戏模式，未执行任何修改"))
        }
        if (mode !in info.availableModes) {
            val label = when (mode) {
                "performance" -> "性能优先"
                "battery" -> "省电"
                else -> "标准"
            }
            return@withLock Result.failure(UnsupportedOperationException("该游戏不支持" + label + "模式；已保持原设置"))
        }

        val originalKey = "gamemode/original/$packageName"
        val alreadyTracked = packageName in trackedPackages("gamemode")
        if (!prefs.contains(originalKey)) {
            if (alreadyTracked) {
                return@withLock Result.failure(IllegalStateException(
                    "该游戏缺少旧版本的原始模式记录；为避免覆盖原设置，已阻止继续切换。请先检查旧记录。"
                ))
            }
            if (info.currentMode !in setOf("standard", "performance", "battery")) {
                return@withLock Result.failure(UnsupportedOperationException("无法读取该游戏可靠的原始模式，未执行修改"))
            }
            prefs.edit().putString(originalKey, info.currentMode).apply()
        }

        if (info.currentMode == mode) {
            trackPackage("gamemode", packageName)
            return@withLock Result.success("$packageName 已处于所选游戏模式。")
        }

        if (!shouldApply()) {
            if (!alreadyTracked) prefs.edit().remove(originalKey).apply()
            return@withLock Result.failure(IllegalStateException(
                "游戏前台或白名单状态已变化；已在写入前取消过期请求。"
            ))
        }
        val command = shell.execute("cmd game mode $mode $packageName")
            .getOrElse {
                if (!alreadyTracked) prefs.edit().remove(originalKey).apply()
                return@withLock Result.failure(it)
            }
        if (command.exitCode != 0) {
            if (!alreadyTracked) prefs.edit().remove(originalKey).apply()
            return@withLock Result.failure(RuntimeException(
                "系统拒绝了该游戏的模式请求：" + command.stderr.ifBlank { command.stdout }
            ))
        }

        // Retain the original-state marker after an accepted write, even if read-back is unavailable.
        trackPackage("gamemode", packageName)
        val verified = readOut("cmd game list-modes $packageName")
            ?.let { GameModeOutputParser.parse(it)?.currentMode }
        if (verified != mode) {
            return@withLock Result.failure(IllegalStateException(
                "系统已接受该游戏模式请求，但读回结果未确认目标模式；已保留恢复记录。"
            ))
        }
        Result.success("$packageName 已确认切换为 $mode 游戏模式。")
    }

    /** Restore only a package mode previously snapshotted by XZ. Restore eligibility is mandatory. */
    suspend fun resetAndroidGameMode(
        packageName: String,
        shouldReset: () -> Boolean
    ): Result<String> = gameModeMutex.withLock {
        if (!shouldReset()) {
            return@withLock Result.success("游戏已重新进入有效会话，已跳过过期恢复请求。")
        }
        val validation = runCatching { requirePackage(packageName) }
        if (validation.isFailure) {
            return@withLock Result.failure(validation.exceptionOrNull() ?: IllegalArgumentException("应用包名无效"))
        }
        if (packageName !in trackedPackages("gamemode")) {
            return@withLock Result.success("$packageName 没有 XZ 留下的游戏模式覆写。")
        }
        val originalMode = prefs.getString("gamemode/original/$packageName", null)
            ?: return@withLock Result.failure(IllegalStateException("缺少该游戏的原始模式快照；没有擅自猜测恢复值。"))
        if (originalMode !in setOf("standard", "performance", "battery")) {
            return@withLock Result.failure(IllegalStateException("该游戏的原始模式快照无效，未执行恢复。"))
        }
        if (!shouldReset()) {
            return@withLock Result.success("游戏会话已变化；已在恢复写入前取消过期请求。")
        }
        val command = shell.execute("cmd game mode $originalMode $packageName")
            .getOrElse { return@withLock Result.failure(it) }
        if (command.exitCode != 0) {
            return@withLock Result.failure(RuntimeException(
                "恢复该游戏原有模式失败：" + command.stderr.ifBlank { command.stdout }
            ))
        }
        val verified = readOut("cmd game list-modes $packageName")
            ?.let { GameModeOutputParser.parse(it)?.currentMode }
        if (verified != originalMode) {
            return@withLock Result.failure(IllegalStateException(
                "系统未确认该游戏已恢复到原始模式；保留恢复记录以便再次处理。"
            ))
        }
        untrackPackage("gamemode", packageName)
        prefs.edit().remove("gamemode/original/$packageName").apply()
        Result.success("$packageName 已恢复到原来的 $originalMode 游戏模式。")
    }

    /** Put a non-essential background package into the restricted standby bucket. */
    suspend fun restrictBackgroundApp(packageName: String): Result<String> = runCatching {
        throw UnsupportedOperationException(
            "已启用游戏隔离保护：不限制其他应用的后台运行策略。"
        )
        requirePackage(packageName)
        require(!isProtected(packageName)) { "Protected apps can't be restricted." }
        require(!isSystemApp(packageName)) { "Only user-installed apps can be restricted." }
        if (!prefs.contains("bucket/original/$packageName")) {
            val original = readOut("am get-standby-bucket $packageName")
                ?.takeIf { Regex("^(active|working_set|frequent|rare|restricted|never|exempted|[0-9]+)$", RegexOption.IGNORE_CASE).matches(it) }
                ?: throw IllegalStateException("This Android version can't read the app's original background policy.")
            prefs.edit().putString("bucket/original/$packageName", original).apply()
        }
        val result = shell.execute("am set-standby-bucket $packageName restricted")
            .getOrElse {
                prefs.edit().remove("bucket/original/$packageName").apply()
                throw it
            }
        if (result.exitCode != 0) throw RuntimeException("Failed to restrict $packageName: ${result.errorText()}")
        trackPackage("bucket", packageName)
        "$packageName background apps restricted. Notifications and sync may be delayed."
    }

    /** Undo [restrictBackgroundApp]. */
    suspend fun unrestrictApp(packageName: String): Result<String> = runCatching {
        requirePackage(packageName)
        val originalBucket = prefs.getString("bucket/original/$packageName", "active") ?: "active"
        val result = shell.execute("am set-standby-bucket $packageName $originalBucket").getOrThrow()
        if (result.exitCode != 0) throw RuntimeException("Failed to restore $packageName background policy: ${result.errorText()}")
        untrackPackage("bucket", packageName)
        prefs.edit().remove("bucket/original/$packageName").apply()
        "$packageName background policy restored."
    }

    /** Apps whose standby bucket was restricted through this app. */
    fun listRestrictedBackgroundPackages(): Set<String> = trackedPackages("bucket")

    /** Run a short, read-only latency check through the Shizuku shell. */
    suspend fun runNetworkPing(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val result = shell.execute("ping -c 4 -W 2 1.1.1.1", 15_000L).getOrThrow()
            if (result.exitCode != 0) {
                val reason = result.stdout.lines().lastOrNull { it.contains("packet loss", ignoreCase = true) }
                    ?: result.errorText()
                throw RuntimeException(reason)
            }
            val avg = Regex("=\\s*[0-9.]+/([0-9.]+)/[0-9.]+/")
                .find(result.stdout)?.groupValues?.getOrNull(1)
                ?: throw RuntimeException("The device did not return ping timing data.")
            "Average network ping to Cloudflare (1.1.1.1): $avg ms (4 packets)."
        }
    }

    // ------------------------------------------------------------------------------------------
    // Extra tweaks: window blur, firmware-managed thermal status, battery saver, freeze, temperatures
    // ------------------------------------------------------------------------------------------

    /** Turns off real-time background blur (Android 12+). Restored from the settings snapshot. */
    suspend fun setWindowBlurDisabled(enable: Boolean): Result<String> {
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不再修改全局窗口合成设置。"
            ))
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return Result.failure(UnsupportedOperationException("Window blur control needs Android 12+"))
        }
        return (if (enable) runAll(
            "窗口背景模糊已关闭，可减少部分界面绘制负担。",
            { putSetting("global", "disable_window_blurs", "1") }
        ) else runAll(
            "窗口背景模糊已恢复。",
            { restoreSetting("global", "disable_window_blurs") }
        )).onSuccess { markApplied("blur", enable) }
    }

    /** Turns Battery Saver off only. Adaptive Battery is left alone (unlike [setBatteryThrottlingOff]). */
    suspend fun turnOffBatterySaver(): Result<Unit> =
        Result.failure(UnsupportedOperationException(
            "已启用游戏隔离保护：检测工具不会更改系统级省电模式。"
        ))

    /** Android 11+ cached-app freezer. More aggressive freezing can keep memory free during games. */
    suspend fun setCachedAppsFreezer(enable: Boolean): Result<String> {
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不再启用系统级缓存应用冻结。"
            ))
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return Result.failure(UnsupportedOperationException("Cached-app freezer needs Android 11+"))
        }
        return flagged("freezer", enable) {
            if (enable) runAll(
                "后台缓存应用冻结功能已启用。",
                { putSetting("global", "cached_apps_freezer", "enabled") }
            ) else runAll(
                "后台缓存应用冻结设置已恢复。",
                { restoreSetting("global", "cached_apps_freezer") }
            )
        }
    }

    /** Stops the screen from changing brightness automatically during a session. */
    suspend fun setAdaptiveBrightnessOff(enable: Boolean): Result<String> = flagged("brightness", enable) {
        if (enable) runAll(
            "自动亮度已关闭。",
            { putSetting("system", "screen_brightness_mode", "0") }
        ) else runAll(
            "自动亮度设置已恢复。",
            { restoreSetting("system", "screen_brightness_mode") }
        )
    }

    /** Shows Android's refresh-rate overlay (developer display option). */
    suspend fun setShowRefreshRate(enable: Boolean): Result<String> = flagged("showhz", enable) {
        if (enable) runAll(
            "屏幕刷新率显示已开启。",
            { putSetting("system", "show_refresh_rate", "1") }
        ) else runAll(
            "屏幕刷新率显示设置已恢复。",
            { restoreSetting("system", "show_refresh_rate") }
        )
    }

    /**
     * Thermal protection remains under the device firmware's control. Enabling a thermal
     * override is intentionally blocked; this method can only reset a legacy override left by
     * an earlier build. XZ mode never disables or bypasses thermal management.
     */
    suspend fun setThermalOverride(enable: Boolean): Result<String> {
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "温控覆写功能已停用；设备温控必须由固件管理，以避免过热。"
            ))
        }
        return exec(
            "cmd thermalservice reset",
            "设备温控已恢复为固件管理。",
            "Failed to reset legacy thermal override"
        ).onSuccess { markApplied("thermal", false) }
    }

    /**
     * Best-effort thermal override state from the thermal service.
     * Null means this ROM did not report enough information to verify it.
     */
    suspend fun readThermalOverride(): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val dump = readOut("dumpsys thermalservice") ?: return null
        val text = dump.lineSequence()
            .filter { it.contains("override", ignoreCase = true) }
            .joinToString(" ")
            .lowercase()
        if (text.isBlank()) return null
        val value = Regex(
            """override(?:\s+status)?\s*[:=]?\s*(0|1|true|false|on|off|enabled|disabled|active)""",
            RegexOption.IGNORE_CASE
        ).find(text)?.groupValues?.getOrNull(1)?.lowercase() ?: return null
        return when (value) {
            "0", "false", "off", "disabled" -> false
            "1", "true", "on", "enabled", "active" -> true
            else -> null
        }
    }

    /** CPU / GPU temperatures in °C (individual fields are null when not readable). Null = read failed. */
    suspend fun readCpuGpuTemps(): FrameParsers.Thermal? = withContext(Dispatchers.IO) {
        val script = "for z in /sys/class/thermal/thermal_zone*; do " +
            "echo \"T \$(cat \$z/type 2>/dev/null) \$(cat \$z/temp 2>/dev/null)\"; done"
        shell.execute(script).getOrNull()
            ?.takeIf { it.exitCode == 0 }
            ?.let { FrameParsers.parseThermal(it.stdout.lines()) }
    }

    /** Apps the freeze tool must never touch: Android core, Google services, Play, Shizuku, this app. */
    private val freezeBlocklist = listOf(
        "com.android.",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.google.android.inputmethod",
        "com.google.android.apps.nexuslauncher",
        "com.google.android.permissioncontroller",
        "com.google.android.packageinstaller",
        "com.google.android.webview",
        "com.android.vending",
        "moe.shizuku.",
        "rikka.shizuku",
        "com.hyperboost.",
        "com.aistudio.hyperboost"
    )

    /** True for packages that [setPackageFrozen] refuses to freeze. */
    fun isProtected(packageName: String): Boolean =
        packageName == appContext.packageName || freezeBlocklist.any { packageName.startsWith(it) }

    /** True when the app is a system app, or when we can't confirm it's a user app (fail closed). */
    private fun isSystemApp(packageName: String): Boolean = runCatching {
        (appContext.packageManager.getApplicationInfo(packageName, 0).flags and ApplicationInfo.FLAG_SYSTEM) != 0
    }.getOrDefault(true)

    /** Packages currently disabled for the user (i.e. frozen by the freeze tool). */
    suspend fun listFrozenPackages(): Set<String> = withContext(Dispatchers.IO) {
        readOut("pm list packages -d --user 0").orEmpty().lines()
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:").trim() }
            .toSet()
    }

    /**
     * Freezes (disables for user 0; data and APK are kept) or un-freezes a user-installed app.
     * Verified by reading the disabled-package list back.
     */
    suspend fun setPackageFrozen(packageName: String, frozen: Boolean): Result<String> = runCatching {
        if (frozen) {
            throw UnsupportedOperationException(
                "已启用游戏隔离保护：不允许冻结普通应用；可使用恢复功能解冻旧记录。"
            )
        }
        requirePackage(packageName)
        if (frozen && isProtected(packageName)) {
            throw IllegalArgumentException("$packageName is a protected system app and can't be frozen")
        }
        if (frozen && isSystemApp(packageName)) {
            throw IllegalArgumentException("$packageName is a system app. Only user-installed apps can be frozen.")
        }
        val out = shell.execute(
            if (frozen) "pm disable-user --user 0 $packageName" else "pm enable --user 0 $packageName"
        ).getOrThrow()
        if (out.exitCode != 0) throw RuntimeException("pm: ${out.errorText()}")
        if ((packageName in listFrozenPackages()) != frozen) {
            throw RuntimeException("the system did not change $packageName (still ${if (frozen) "enabled" else "disabled"})")
        }
        if (frozen) trackPackage("frozen", packageName) else untrackPackage("frozen", packageName)
        if (frozen) "$packageName frozen. Its data is kept; unfreeze it any time."
        else "$packageName is back to normal."
    }

    private fun untrackPackage(kind: String, pkg: String) {
        val set = prefs.getStringSet("pkgs/$kind", emptySet()).orEmpty().toMutableSet()
        set.remove(pkg)
        prefs.edit().putStringSet("pkgs/$kind", set).apply()
    }

    // ------------------------------------------------------------------------------------------
    // Deep customization, visuals and session utilities
    // ------------------------------------------------------------------------------------------

    /** Advanced tweaks that are applied right now (UI reads real state from this). */
    fun activeAdvancedTweaks(): Set<String> = ADVANCED_FLAGS.filter { wasApplied(it) }.toSet()

    /** Flags [name] as applied/unapplied only if [action] succeeded. */
    private suspend fun flagged(
        name: String,
        enable: Boolean,
        action: suspend () -> Result<String>
    ): Result<String> = action().onSuccess { markApplied(name, enable) }

    /** Refresh rate currently forced via min_refresh_rate, or null when the system is in control. */
    suspend fun readRefreshLock(): Int? =
        readOut("settings get system min_refresh_rate")?.toFloatOrNull()?.toInt()?.takeIf { it > 0 }

    // ---- Deep system ----

    /** Keeps up to 64 apps cached in RAM instead of 32. Android 12+. */
    suspend fun setCachedProcessLimit(enable: Boolean): Result<String> {
        if (enable) {
            return Result.failure(UnsupportedOperationException(
                "已启用游戏隔离保护：不再修改全局后台进程上限。"
            ))
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return Result.failure(UnsupportedOperationException("Cached-app limit needs Android 12+"))
        }
        val r = exec(
            if (enable) "device_config put activity_manager max_cached_processes 64"
            else "device_config delete activity_manager max_cached_processes",
            if (enable) "Up to 64 apps stay cached in memory." else "后台缓存应用数量限制已恢复。",
            "Cached-app limit is not supported on this device"
        )
        if (r.isFailure) return r
        if (enable) {
            markApplied("cachedprocs", true)
            val now = readOut("device_config get activity_manager max_cached_processes")
            if (now != "64") {
                shell.execute("device_config delete activity_manager max_cached_processes")
                markApplied("cachedprocs", false)
                return Result.failure(RuntimeException("This ROM ignored the cached-app limit (still '$now')"))
            }
            return r
        }
        markApplied("cachedprocs", false)
        return r
    }

    /** Screen stays on while plugged in (AC + USB + wireless). */
    suspend fun setStayAwakeWhileCharging(enable: Boolean): Result<String> = flagged("stayawake", enable) {
        if (enable) runAll("设备充电时将保持屏幕常亮。", { putSetting("global", "stay_on_while_plugged_in", "7") })
        else runAll("充电时的屏幕行为已恢复。", { restoreSetting("global", "stay_on_while_plugged_in") })
    }

    /** Custom screen-off timeout; null restores the user's own value. */
    suspend fun setScreenTimeout(ms: Int?): Result<String> {
        if (ms != null && ms !in 15_000..1_800_000) {
            return Result.failure(IllegalArgumentException("Screen timeout must be between 15 s and 30 min"))
        }
        return flagged("timeout", ms != null) {
            if (ms != null) runAll("Screen timeout set to ${ms / 1000} s.", { putSetting("system", "screen_off_timeout", ms.toString()) })
            else runAll("屏幕休眠时间已恢复。", { restoreSetting("system", "screen_off_timeout") })
        }
    }

    /** Locks rotation to landscape (games that don't rotate cleanly on their own). */
    suspend fun setLandscapeLock(enable: Boolean): Result<String> = flagged("landscape", enable) {
        if (enable) runAll(
            "屏幕方向已锁定为横屏。",
            { putSetting("system", "accelerometer_rotation", "0") },
            { putSetting("system", "user_rotation", "1") }
        ) else runAll(
            "自动旋转设置已恢复。",
            { restoreSetting("system", "accelerometer_rotation") },
            { restoreSetting("system", "user_rotation") }
        )
    }

    /** Stops background Bluetooth scans and the always-on cellular link while on Wi-Fi. */
    suspend fun setRadioQuiet(enable: Boolean): Result<String> = flagged("radio", enable) {
        if (enable) runAll(
            "Background Bluetooth scans off; cellular no longer kept awake beside Wi-Fi.",
            { putSetting("global", "ble_scan_always_enabled", "0") },
            { soft { putSetting("global", "mobile_data_always_on", "0") } }
        ) else runAll(
            "无线网络后台行为已恢复。",
            { restoreSetting("global", "ble_scan_always_enabled") },
            { restoreSetting("global", "mobile_data_always_on") }
        )
    }

    /** Touch dots + coordinate bar. Handy for finding Auto Tap X/Y. */
    suspend fun setTouchOverlay(enable: Boolean): Result<String> = flagged("touchoverlay", enable) {
        if (enable) runAll(
            "触控位置显示已开启，可查看自动点击坐标。",
            { putSetting("system", "show_touches", "1") },
            { putSetting("system", "pointer_location", "1") }
        ) else runAll(
            "触控位置显示已关闭。",
            { restoreSetting("system", "show_touches") },
            { restoreSetting("system", "pointer_location") }
        )
    }

    // ---- Visuals ----

    suspend fun setNightLight(enable: Boolean): Result<String> = flagged("nightlight", enable) {
        if (enable) runAll("夜间护眼模式已开启。", { putSetting("secure", "night_display_activated", "1") })
        else runAll("夜间护眼模式已恢复。", { restoreSetting("secure", "night_display_activated") })
    }

    /** Monochrome display: calmer on the eyes and lower OLED draw. */
    suspend fun setGrayscale(enable: Boolean): Result<String> = flagged("grayscale", enable) {
        if (enable) runAll(
            "灰度显示已开启。",
            { putSetting("secure", "accessibility_display_daltonizer", "0") },
            { putSetting("secure", "accessibility_display_daltonizer_enabled", "1") }
        ) else runAll(
            "屏幕颜色设置已恢复。",
            { restoreSetting("secure", "accessibility_display_daltonizer_enabled") },
            { restoreSetting("secure", "accessibility_display_daltonizer") }
        )
    }

    /** Extra Dim (Android 12+), level 0-100; null restores the user's own value. */
    suspend fun setExtraDim(level: Int?): Result<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return Result.failure(UnsupportedOperationException("Extra Dim needs Android 12+"))
        }
        if (level != null && level !in 0..100) return Result.failure(IllegalArgumentException("Bad dim level"))
        return flagged("dim", level != null) {
            if (level != null) runAll(
                "Extra Dim set to $level%.",
                { putSetting("secure", "reduce_bright_colors_level", level.toString()) },
                { putSetting("secure", "reduce_bright_colors_activated", "1") }
            ) else runAll(
                "额外调暗已关闭。",
                { restoreSetting("secure", "reduce_bright_colors_activated") },
                { restoreSetting("secure", "reduce_bright_colors_level") }
            )
        }
    }

    /** System font scale 0.7-1.5; null restores the user's own value. */
    suspend fun setFontScale(scale: Float?): Result<String> {
        if (scale != null && scale !in 0.7f..1.5f) {
            return Result.failure(IllegalArgumentException("Font scale must be between 0.7 and 1.5"))
        }
        return flagged("font", scale != null) {
            if (scale != null) runAll("Font size set to ${scale}x.", { putSetting("system", "font_scale", scale.toString()) })
            else runAll("系统字体大小已恢复。", { restoreSetting("system", "font_scale") })
        }
    }

    /** Forces the dark theme (Android 10+); the user's original mode (yes/no/auto) is remembered. */
    suspend fun setForceDark(enable: Boolean): Result<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Result.failure(UnsupportedOperationException("Forced dark theme needs Android 10+"))
        }
        if (enable) {
            if (!wasApplied("forcedark")) {
                val current = Regex("night mode:\\s*(yes|no|auto)", RegexOption.IGNORE_CASE)
                    .find(readOut("cmd uimode night").orEmpty())?.groupValues?.get(1)?.lowercase() ?: "auto"
                prefs.edit().putString("uimode_orig", current).apply()
            }
            return exec("cmd uimode night yes", "系统深色主题已开启。", "Dark theme is not supported here")
                .onSuccess { markApplied("forcedark", true) }
        }
        val original = prefs.getString("uimode_orig", "auto") ?: "auto"
        return exec("cmd uimode night $original", "系统原有主题设置已恢复。", "Failed to restore the theme")
            .onSuccess { markApplied("forcedark", false) }
    }

    // ------------------------------------------------------------------------------------------
    // State read-back & global restore
    // ------------------------------------------------------------------------------------------

    /** Reads the real device state in one shell round-trip so toggles survive app restarts. */
    suspend fun readState(): Result<EngineState> = withContext(Dispatchers.IO) {
        val script = listOf(
            "echo anim=\$(settings get global animator_duration_scale)",
            "echo touchpred=\$(settings get system touch_prediction_status)",
            "echo wifi=\$(settings get global wifi_suspend_optimizations_enabled)",
            "echo hwui=\$(getprop debug.hwui.renderer)",
            "echo sf=\$(getprop debug.sf.latch_unsignaled)",
            "echo zen=\$(settings get global zen_mode)",
            "echo phantom=\$(settings get global settings_enable_monitor_phantom_procs)",
            "echo phantomlimit=\$(device_config get activity_manager max_phantom_processes 2>/dev/null)",
            "echo lowpower=\$(settings get global low_power)",
            "echo adaptive=\$(settings get global adaptive_battery_management_enabled)",
            "echo minhz=\$(settings get system min_refresh_rate)",
            "echo dnsmode=\$(settings get global private_dns_mode)",
            "echo dns=\$(settings get global private_dns_specifier)",
            "echo fixedperf=\$(dumpsys power 2>/dev/null | grep -m1 'mFixedPerformanceModeEnabled=' | sed 's/.*mFixedPerformanceModeEnabled=//')",
            "echo blur=\$(settings get global disable_window_blurs)",
            "echo freezer=\$(settings get global cached_apps_freezer)",
            "echo brightmode=\$(settings get system screen_brightness_mode)",
            "echo showhz=\$(settings get system show_refresh_rate)"
        ).joinToString("; ")

        try {
            val result = shell.execute(script).getOrThrow()
            val state = EngineStateParser.parse(
                stdout = result.stdout,
                applied = ::wasApplied
            )
            val thermalVerified = if (state.thermalOverride) readThermalOverride() else null
            Result.success(state.copy(thermalVerified = thermalVerified))
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    /**
     * Restores everything the engine ever changed to the user's ORIGINAL values.
     * Returns the list of problems (empty = clean).
     */
    suspend fun restoreAllDefaults(): List<String> = withContext(Dispatchers.IO) {
        val problems = mutableListOf<String>()

        // 1) Every settings / prop key that has a snapshot.
        for (id in prefs.all.keys.toList()) {
            val r = when {
                id.startsWith("prop/") -> restoreProp(id.removePrefix("prop/"))
                id.startsWith("device_config/") -> {
                    val path = id.removePrefix("device_config/")
                    restoreDeviceConfig(path.substringBefore('/'), path.substringAfter('/'))
                }
                id.startsWith("applied/") ||
                    id.startsWith("pkgs/") ||
                    id.startsWith("bucket/original/") ||
                    id == "dnd_orig" -> continue
                // Only these prefixes are real Android Settings namespaces. Other slash-delimited
                // keys are engine metadata / backup values and must never be sent to settings put.
                id.startsWith("global/") || id.startsWith("system/") || id.startsWith("secure/") ->
                    restoreSetting(id.substringBefore('/'), id.substringAfter('/'), deleteIfNoSnapshot = false)
                else -> continue
            }
            r.onFailure { problems += it.message ?: id }
        }

        // 2) Non-settings state we flagged as applied.
        if (wasApplied("display")) {
            resetDisplayResolution().onFailure { problems += it.message ?: "display size" }
            resetDisplayDensity().onFailure { problems += it.message ?: "display density" }
            markApplied("display", false)
        }
        if (wasApplied("sustained")) setFixedPerformanceMode(false).onFailure { problems += it.message ?: "sustained" }
        if (wasApplied("dnd")) setGameDnd(false).onFailure { problems += it.message ?: "dnd" }
        if (wasApplied("wifill")) {
            shell.execute("cmd wifi force-low-latency-mode disabled")
            markApplied("wifill", false)
        }
        if (wasApplied("phantom")) {
            setPhantomProcessProtection(false).onFailure { problems += it.message ?: "phantom" }
        }

        if (wasApplied("cachedprocs")) setCachedProcessLimit(false).onFailure { problems += it.message ?: "cached apps" }
        if (wasApplied("forcedark")) setForceDark(false).onFailure { problems += it.message ?: "dark theme" }
        // Settings-based tweaks were already restored from their snapshots in step 1; clear their flags.
        listOf(
            "stayawake", "landscape", "radio", "touchoverlay", "nightlight", "grayscale", "dim", "font", "timeout",
            "freezer", "brightness", "showhz"
        ).forEach { markApplied(it, false) }

        if (wasApplied("thermal")) setThermalOverride(false).onFailure { problems += it.message ?: "thermal" }

        // 3) Per-app changes: doze whitelist, game mode, standby bucket.
        for (pkg in trackedPackages("doze")) {
            if (SAFE_PACKAGE.matches(pkg)) shell.execute("dumpsys deviceidle whitelist -$pkg")
        }
        clearTracked("doze")
        gameModeMutex.withLock {
            for (pkg in trackedPackages("gamemode")) {
                if (!SAFE_PACKAGE.matches(pkg)) {
                    problems += "游戏包名无效，未能恢复游戏模式"
                } else {
                    val originalMode = prefs.getString("gamemode/original/$pkg", null)
                    if (originalMode !in setOf("standard", "performance", "battery")) {
                        problems += "$pkg 缺少可信的原始游戏模式快照；没有猜测恢复值"
                        continue
                    }
                    val command = shell.execute("cmd game mode $originalMode $pkg").getOrNull()
                    val verified = if (command?.exitCode == 0) {
                        readOut("cmd game list-modes $pkg")?.let { GameModeOutputParser.parse(it)?.currentMode }
                    } else null
                    if (verified == originalMode) {
                        untrackPackage("gamemode", pkg)
                        prefs.edit().remove("gamemode/original/$pkg").apply()
                    } else {
                        problems += "未能确认 $pkg 已恢复到原来的游戏模式"
                    }
                }
            }
        }
        for (pkg in trackedPackages("bucket")) {
            if (!SAFE_PACKAGE.matches(pkg)) continue
            val originalBucket = prefs.getString("bucket/original/$pkg", "active") ?: "active"
            val restored = shell.execute("am set-standby-bucket $pkg $originalBucket")
                .getOrNull()?.exitCode == 0
            if (restored) {
                untrackPackage("bucket", pkg)
                prefs.edit().remove("bucket/original/$pkg").apply()
            } else problems += "could not restore background policy for $pkg"
        }

        // 4) Apps frozen by the freeze tool. Anything that fails stays tracked so the next restore retries it.
        for (pkg in trackedPackages("frozen")) {
            val ok = SAFE_PACKAGE.matches(pkg) &&
                shell.execute("pm enable --user 0 $pkg").getOrNull()?.exitCode == 0
            if (ok) untrackPackage("frozen", pkg) else problems += "could not unfreeze $pkg"
        }

        // Settings-based toggles were restored from their snapshots above; clear their applied
        // markers so a pre-existing enabled value cannot make a switch look active again.
        listOf(
            "anim", "touch", "wifi", "vulkan", "sf", "battery", "blur", "display",
            "freezer", "brightness", "showhz"
        ).forEach { markApplied(it, false) }
        problems
    }

    /** Query current display config from `wm size` and `wm density`. */
    suspend fun getDisplayConfig(): Result<DisplayConfig> = withContext(Dispatchers.IO) {
        runCatching {
            val sizeRes = shell.execute("wm size").getOrThrow()
            val densityRes = shell.execute("wm density").getOrThrow()

            var physW: Int? = null
            var physH: Int? = null
            var overW: Int? = null
            var overH: Int? = null

            for (line in sizeRes.stdout.lines()) {
                if (line.contains("Physical size:")) {
                    val parts = line.substringAfter("Physical size:").trim().split("x")
                    if (parts.size == 2) {
                        physW = parts[0].trim().toIntOrNull()
                        physH = parts[1].trim().toIntOrNull()
                    }
                }
                if (line.contains("Override size:")) {
                    val parts = line.substringAfter("Override size:").trim().split("x")
                    if (parts.size == 2) {
                        overW = parts[0].trim().toIntOrNull()
                        overH = parts[1].trim().toIntOrNull()
                    }
                }
            }

            var physDpi: Int? = null
            var overDpi: Int? = null
            for (line in densityRes.stdout.lines()) {
                if (line.contains("Physical density:")) {
                    physDpi = line.substringAfter("Physical density:").trim().toIntOrNull()
                }
                if (line.contains("Override density:")) {
                    overDpi = line.substringAfter("Override density:").trim().toIntOrNull()
                }
            }

            // Refuse to guess: a wrong "native" size would make 720p downscale/reset wrong.
            val pw = physW ?: error("Could not read the panel's physical size from `wm size`")
            val ph = physH ?: error("Could not read the panel's physical size from `wm size`")
            val pd = physDpi ?: error("Could not read the panel's physical density from `wm density`")

            DisplayConfig(pw, ph, overW, overH, pd, overDpi)
        }
    }
}