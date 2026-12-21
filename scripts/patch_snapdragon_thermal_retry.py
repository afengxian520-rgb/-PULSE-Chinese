#!/usr/bin/env python3
from pathlib import Path
import argparse
p=argparse.ArgumentParser()
p.add_argument("project_dir",type=Path)
vm=p.parse_args().project_dir/"app/src/main/java/com/hyperboost/engine/ui/MainViewModel.kt"
s=vm.read_text(encoding="utf-8")
if "lastSnapdragonThermalAttemptAtMs" not in s:
    anchor="""    private var lastSnapdragonThermalModePackage: String? = null
    private var lastSnapdragonThermalMode: String? = null
"""
    if s.count(anchor)!=1:
        raise SystemExit("Could not find unique Snapdragon thermal cache fields")
    s=s.replace(anchor,anchor+"""    private var lastSnapdragonThermalAttemptPackage: String? = null
    private var lastSnapdragonThermalAttemptMode: String? = null
    private var lastSnapdragonThermalAttemptAtMs: Long = 0L
""",1)
start=s.index("    private fun updateSnapdragonThermalGameMode(thermalStatus: Int?) {")
end=s.index("    private fun observeForegroundAppChanges()",start)
new="""    private fun updateSnapdragonThermalGameMode(thermalStatus: Int?) {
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
            performanceEngine.setAndroidGameMode(packageName, targetMode)
                .onSuccess {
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

"""
s=s[:start]+new+s[end:]
if "lastSnapdragonThermalAttemptAtMs = 0L" not in s:
    s=s.replace(
        "lastSnapdragonThermalMode = null\n",
        "lastSnapdragonThermalMode = null\n                lastSnapdragonThermalAttemptPackage = null\n                lastSnapdragonThermalAttemptMode = null\n                lastSnapdragonThermalAttemptAtMs = 0L\n"
    )
vm.write_text(s,encoding="utf-8")
print("Thermal Game Mode cache records success only and retries with backoff.")
