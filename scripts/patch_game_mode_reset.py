#!/usr/bin/env python3
"""Restore the system's default per-game mode whenever a game is removed from the whitelist."""
from pathlib import Path
import argparse
p=argparse.ArgumentParser()
p.add_argument("project_dir",type=Path)
root=p.parse_args().project_dir/"app/src/main/java/com/hyperboost/engine"

engine=root/"core/PerformanceEngine.kt"
e=engine.read_text(encoding="utf-8")
anchor="""    /** Put a non-essential background package into the restricted standby bucket. */
"""
method="""    /** Reset a package's Game Mode to the device/OEM default and stop tracking our override. */
    suspend fun resetAndroidGameMode(packageName: String): Result<String> = runCatching {
        requirePackage(packageName)
    }.fold(
        onSuccess = {
            exec(
                "cmd game reset $packageName",
                "$packageName 的游戏模式已恢复为系统默认。",
                "恢复游戏默认模式失败",
                ShizukuShellExecutor.DEFAULT_TIMEOUT_MS
            ).onSuccess { untrackPackage("gamemode", packageName) }
        },
        onFailure = { Result.failure<String>(it) }
    )

"""
if "suspend fun resetAndroidGameMode(" not in e:
    if e.count(anchor)!=1:
        raise SystemExit("Could not find unique Game Mode insertion point")
    e=e.replace(anchor,method+anchor,1)
engine.write_text(e,encoding="utf-8")

vm=root/"ui/MainViewModel.kt"
s=vm.read_text(encoding="utf-8")
start=s.index("    fun toggleGameOptimization(game: GameProfile) {")
end=s.index("    private fun applyGameProfile(game: GameProfile) {",start)
new="""    fun toggleGameOptimization(game: GameProfile) {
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
                    activeProfilePackage = null
                    lastSnapdragonThermalModePackage = null
                    lastSnapdragonThermalMode = null
                    lastSnapdragonThermalAttemptPackage = null
                    lastSnapdragonThermalAttemptMode = null
                    lastSnapdragonThermalAttemptAtMs = 0L
                }
                viewModelScope.launch(Dispatchers.IO) {
                    performanceEngine.resetAndroidGameMode(updated.packageName)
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

"""
s=s[:start]+new+s[end:]
vm.write_text(s,encoding="utf-8")
print("Whitelist removal now resets the target package to OEM Game Mode default, whether foreground or background.")
