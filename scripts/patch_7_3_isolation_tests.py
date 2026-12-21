#!/usr/bin/env python3
"""Replace legacy global-boost tests with tests for 7.3's fail-closed isolation and restore paths."""
from pathlib import Path
import argparse

p=argparse.ArgumentParser()
p.add_argument("project_dir",type=Path)
project=p.parse_args().project_dir

test=project/"app/src/test/java/com/hyperboost/engine/core/PerformanceEngineRestoreTest.kt"
test.parent.mkdir(parents=True,exist_ok=True)
test.write_text(r'''package com.hyperboost.engine.core

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlinx.coroutines.runBlocking

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PerformanceEngineRestoreTest {

    private class RecordingShell : ShellRunner {
        val commands = mutableListOf<String>()
        val settings = mutableMapOf<Pair<String, String>, String>()
        val deviceConfig = mutableMapOf<Pair<String, String>, String>()
        val properties = mutableMapOf<String, String>()

        override suspend fun execute(
            command: String,
            timeoutMs: Long
        ): Result<ShizukuShellExecutor.ShellResult> {
            commands += command
            fun ok(output: String = "") =
                Result.success(ShizukuShellExecutor.ShellResult(0, output, ""))

            Regex("^settings get (\\S+) (\\S+)$").matchEntire(command)?.let {
                return ok(settings[it.groupValues[1] to it.groupValues[2]] ?: "null")
            }
            Regex("^settings put (\\S+) (\\S+) '?(.*?)'?$").matchEntire(command)?.let {
                settings[it.groupValues[1] to it.groupValues[2]] = it.groupValues[3].removeSurrounding("'")
                return ok()
            }
            Regex("^settings delete (\\S+) (\\S+)$").matchEntire(command)?.let {
                settings.remove(it.groupValues[1] to it.groupValues[2])
                return ok()
            }
            Regex("^device_config get (\\S+) (\\S+)$").matchEntire(command)?.let {
                return ok(deviceConfig[it.groupValues[1] to it.groupValues[2]] ?: "null")
            }
            Regex("^device_config put (\\S+) (\\S+) '?(.*?)'?$").matchEntire(command)?.let {
                deviceConfig[it.groupValues[1] to it.groupValues[2]] = it.groupValues[3].removeSurrounding("'")
                return ok()
            }
            Regex("^device_config delete (\\S+) (\\S+)$").matchEntire(command)?.let {
                deviceConfig.remove(it.groupValues[1] to it.groupValues[2])
                return ok()
            }
            Regex("^getprop (\\S+)$").matchEntire(command)?.let {
                return ok(properties[it.groupValues[1]] ?: "")
            }
            Regex("^setprop (\\S+) '?(.*?)'?$").matchEntire(command)?.let {
                properties[it.groupValues[1]] = it.groupValues[2].removeSurrounding("'")
                return ok()
            }
            return ok()
        }
    }

    private fun newEngine(shell: RecordingShell): Pair<PerformanceEngine, android.app.Application> {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("hyperboost_snapshots", Context.MODE_PRIVATE)
            .edit().clear().commit()
        return PerformanceEngine(app, shell) to app
    }

    @Test
    fun globalPerformanceWritesFailClosedWithoutIssuingShellCommands() = runBlocking {
        val shell = RecordingShell()
        val (engine, _) = newEngine(shell)

        val results = listOf(
            engine.lockRefreshRate(120f),
            engine.forceVulkanRenderer(true),
            engine.setSurfaceFlingerLowLatency(true),
            engine.setThermalOverride(true),
            engine.whitelistAppFromDoze("com.example.other"),
            engine.setWindowAnimationScale(0f),
            engine.setTouchLatencyBoost(true),
            engine.setWifiGamingOptimization(true),
            engine.setFixedPerformanceMode(true),
            engine.setBatteryThrottlingOff(true),
            engine.setPrivateDns("dns.example"),
            engine.setGameDnd(true),
            engine.setPhantomProcessProtection(true),
            engine.killBackgroundApps(),
            engine.trimSystemCaches(),
            engine.runStorageMaintenance(),
            engine.setWindowBlurDisabled(true),
            engine.turnOffBatterySaver(),
            engine.setCachedAppsFreezer(true),
            engine.setAdaptiveBrightnessOff(true),
            engine.setShowRefreshRate(true),
            engine.setStayAwakeWhileCharging(true),
            engine.setScreenTimeout(60_000),
            engine.setLandscapeLock(true),
            engine.setRadioQuiet(true),
            engine.setTouchOverlay(true),
            engine.setNightLight(true),
            engine.setGrayscale(true),
            engine.setExtraDim(25),
            engine.setFontScale(0.9f),
            engine.setForceDark(true),
            engine.setCachedProcessLimit(true),
            engine.setPackageFrozen("com.example.other", true),
            engine.restrictBackgroundApp("com.example.other")
        )

        assertTrue("Every system-wide enable must be rejected in game-only mode", results.all { it.isFailure })
        assertTrue("No global shell mutation may be issued by blocked operations", shell.commands.isEmpty())
    }

    @Test
    fun restoreAllDefaultsRestoresOriginalSettingsAndDeviceConfigSnapshots() = runBlocking {
        val shell = RecordingShell()
        val (engine, app) = newEngine(shell)
        val prefs = app.getSharedPreferences("hyperboost_snapshots", Context.MODE_PRIVATE)

        shell.settings["global" to "window_animation_scale"] = "0.0"
        shell.settings["system" to "min_refresh_rate"] = "120"
        shell.deviceConfig["activity_manager" to "max_phantom_processes"] = "128"

        prefs.edit()
            .putString("global/window_animation_scale", "1.25")
            .putString("system/min_refresh_rate", "60")
            .putString("device_config/activity_manager/max_phantom_processes", "32")
            .apply()

        val problems = engine.restoreAllDefaults()

        assertTrue("Restore problems: $problems", problems.isEmpty())
        assertEquals("1.25", shell.settings["global" to "window_animation_scale"])
        assertEquals("60", shell.settings["system" to "min_refresh_rate"])
        assertEquals("32", shell.deviceConfig["activity_manager" to "max_phantom_processes"])
        assertFalse(prefs.contains("global/window_animation_scale"))
        assertFalse(prefs.contains("system/min_refresh_rate"))
        assertFalse(prefs.contains("device_config/activity_manager/max_phantom_processes"))
    }

    @Test
    fun originallyUnsetSettingsAreDeletedOnRestore() = runBlocking {
        val shell = RecordingShell()
        val (engine, app) = newEngine(shell)
        val prefs = app.getSharedPreferences("hyperboost_snapshots", Context.MODE_PRIVATE)

        shell.settings["system" to "peak_refresh_rate"] = "90"
        prefs.edit().putString("system/peak_refresh_rate", "\u0000unset").apply()

        val problems = engine.restoreAllDefaults()

        assertTrue("Restore problems: $problems", problems.isEmpty())
        assertFalse(shell.settings.containsKey("system" to "peak_refresh_rate"))
        assertFalse(prefs.contains("system/peak_refresh_rate"))
    }

    @Test
    fun restoreRateApiRemainsAvailableButCannotCreateANewGlobalOverride() = runBlocking {
        val shell = RecordingShell()
        val (engine, app) = newEngine(shell)
        val prefs = app.getSharedPreferences("hyperboost_snapshots", Context.MODE_PRIVATE)

        assertTrue(engine.lockRefreshRate(120f).isFailure)
        prefs.edit()
            .putString("system/peak_refresh_rate", "60")
            .putString("system/min_refresh_rate", "60")
            .apply()
        shell.settings["system" to "peak_refresh_rate"] = "120"
        shell.settings["system" to "min_refresh_rate"] = "120"

        val restored = engine.resetRefreshRate()

        assertTrue(restored.isSuccess)
        assertEquals("60", shell.settings["system" to "peak_refresh_rate"])
        assertEquals("60", shell.settings["system" to "min_refresh_rate"])
        assertFalse(prefs.contains("system/peak_refresh_rate"))
        assertFalse(prefs.contains("system/min_refresh_rate"))
    }
}
''',encoding="utf-8")

print("Updated PerformanceEngineRestoreTest to validate strict 7.3 isolation and preserved snapshot recovery.")
