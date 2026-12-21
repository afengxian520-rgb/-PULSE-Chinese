#!/usr/bin/env python3
"""Audit corrections for package-only game optimization and accurate Game Mode policy."""
from pathlib import Path
import argparse
import re

p = argparse.ArgumentParser()
p.add_argument("project_dir", type=Path)
root = p.parse_args().project_dir / "app/src/main/java/com/hyperboost/engine"

def once(text, old, new, name):
    count = text.count(old)
    if count != 1:
        raise SystemExit(f"{name}: expected exactly one target, found {count}")
    return text.replace(old, new, 1)

vm_path = root / "ui/MainViewModel.kt"
s = vm_path.read_text(encoding="utf-8")
needle = "import com.hyperboost.engine.core.ChipsetProfileDetector\n"
if "import com.hyperboost.engine.core.Snapdragon7Gen3Policy" not in s:
    s = once(s, needle, needle + "import com.hyperboost.engine.core.Snapdragon7Gen3Policy\n", "Snapdragon policy import")

# Doze allowlisting changes standby policy and background battery use; it is not a foreground FPS boost.
s, removed_doze = re.subn(
    r"^\s*performanceEngine\.whitelistAppFromDoze\(game\.packageName\)\s*(?:\.onFailure[^\n]*\n)?",
    "",
    s,
    flags=re.MULTILINE
)
# Remove the same side effect from the explicit app-code precompile action.
s = s.replace("                performanceEngine.whitelistAppFromDoze(game.packageName)\n", "")
s = s.replace("                performanceEngine.setAndroidGameMode(game.packageName, game.gameMode)\n\n                val updated", "                val updated")

# This is ART application-code compilation, not GPU shader compilation. Keep it opt-in and
# report only the command's actual exit status; do not claim that average FPS must increase.
s = s.replace(
    '_userFeedbackMessage.emit("AOT compilation completed for ',
    '_userFeedbackMessage.emit("应用代码预编译已完成：'
)
s = s.replace(
    '_userFeedbackMessage.emit("Compilation error: ',
    '_userFeedbackMessage.emit("应用代码预编译失败：'
)

# Use the user's saved per-game mode in normal temperatures; thermal fallback is only a safety response.
s = s.replace(
    "Snapdragon7Gen3Policy.recommendedGameMode(_telemetryState.value.thermalStatus)",
    "Snapdragon7Gen3Policy.recommendedGameMode(_telemetryState.value.thermalStatus, game.gameMode)"
)
s = s.replace(
    "val targetMode = Snapdragon7Gen3Policy.recommendedGameMode(thermalStatus)",
    "val preferredMode = _installedGames.value.firstOrNull { it.packageName == packageName }?.gameMode ?: \"performance\"\n        val targetMode = Snapdragon7Gen3Policy.recommendedGameMode(thermalStatus, preferredMode)"
)

# Save the user's selected mode and immediately apply it if that whitelisted game is already active.
old_mode = """    fun setGameMode(packageName: String, mode: String) {
        val clean = mode.takeIf { it in setOf("performance", "standard", "battery") } ?: return
        _installedGames.update { list ->
            list.map { if (it.packageName == packageName) it.copy(gameMode = clean) else it }
        }
        gamePrefs.edit().putString("mode/$packageName", clean).apply()
        emitMessage("Game mode saved: $clean. It applies when the game comes to the front.")
    }
"""
new_mode = """    fun setGameMode(packageName: String, mode: String) {
        val clean = mode.takeIf { it in setOf("performance", "standard", "battery") } ?: return
        val game = _installedGames.value.firstOrNull { it.packageName == packageName } ?: return
        _installedGames.update { list ->
            list.map { if (it.packageName == packageName) it.copy(gameMode = clean) else it }
        }
        gamePrefs.edit().putString("mode/$packageName", clean).apply()
        if (!game.isOptimized) {
            emitMessage("已保存" + game.appName + "的模式偏好；加入白名单后才会应用。")
            return
        }
        if (activeProfilePackage == packageName) {
            viewModelScope.launch(Dispatchers.IO) {
                if (activeProfilePackage != packageName ||
                    !_installedGames.value.any { it.packageName == packageName && it.isOptimized }
                ) return@launch
                performanceEngine.setAndroidGameMode(packageName, clean)
                    .onSuccess { emitMessage(game.appName + "已立即切换游戏模式。") }
                    .onFailure { emitMessage("系统未接受" + game.appName + "的游戏模式请求：" + it.message) }
            }
        } else {
            emitMessage("已保存" + game.appName + "的模式偏好，下次进入游戏时应用。")
        }
    }
"""
s = once(s, old_mode, new_mode, "immediate game mode application")

# If a currently foreground game is added to the whitelist, apply it immediately rather than
# waiting for a future foreground event that may be suppressed by distinctUntilChanged.
start = s.index("    fun toggleGameOptimization(game: GameProfile) {")
end = s.index("    private fun applyGameProfile(game: GameProfile) {", start)
new_toggle = """    fun toggleGameOptimization(game: GameProfile) {
        val updatedList = _installedGames.value.map {
            if (it.packageName == game.packageName) it.copy(isOptimized = !it.isOptimized)
            else it
        }
        _installedGames.value = updatedList
        updatedList.find { it.packageName == game.packageName }?.let { updated ->
            gamePrefs.edit().putBoolean("opt/" + updated.packageName, updated.isOptimized).apply()
            if (!updated.isOptimized && activeProfilePackage == updated.packageName) {
                activeProfilePackage = null
                lastSnapdragonThermalModePackage = null
                lastSnapdragonThermalMode = null
                viewModelScope.launch(Dispatchers.IO) {
                    performanceEngine.setAndroidGameMode(updated.packageName, "standard")
                    endGameSession()
                }
                emitMessage(updated.appName + "已从白名单移除；本次游戏会话已结束。")
            } else if (updated.isOptimized && telemetryHub.foregroundPackage.value == updated.packageName) {
                viewModelScope.launch(Dispatchers.IO) {
                    onForegroundChanged(updated.packageName)
                }
            }
        }
    }

"""
s = s[:start] + new_toggle + s[end:]
s = s.replace(
    "if (!game.isOptimized) return@launch",
    "if (!game.isOptimized || activeProfilePackage != game.packageName) return@launch"
)
# Keep comments aligned with the actual package-only behaviour and explicit opt-in defaults.
s = s.replace(
    "// Android Game Mode and the doze allowlist below are scoped to this game package.",
    "// Android Game Mode requests are scoped to this game package; Doze standby allowlisting is intentionally excluded."
)
s = s.replace(
    "// Remembered per game; new games default to auto-boost on.\n                        // Strict opt-in whitelist: newly discovered games are OFF by default.",
    "// Saved per game; newly discovered games remain OFF until the user explicitly opts in."
)
vm_path.write_text(s, encoding="utf-8")

policy_path = root / "core/Snapdragon7Gen3Policy.kt"
policy = policy_path.read_text(encoding="utf-8")
policy = once(
    policy,
    """    fun recommendedGameMode(thermalStatus: Int?): String = when {
        thermalStatus == null -> "performance" // No thermal signal: honor the user's explicit game-performance choice.
        thermalStatus >= 4 -> "battery"
        thermalStatus == 3 -> "standard"
        else -> "performance"
    }
""",
    """    fun recommendedGameMode(thermalStatus: Int?, preferredMode: String = "performance"): String {
        val preferred = preferredMode.takeIf { it in setOf("performance", "standard", "battery") } ?: "performance"
        return when (thermalStatus) {
            null, 0, 1, 2 -> preferred
            3 -> "standard"
            else -> "battery"
        }
    }
""",
    "preserve preferred game mode"
)
policy = policy.replace(
    "        jankPercentage: Float?\n    ): Assessment {",
    "        jankPercentage: Float?,\n        preferredGameMode: String = \"performance\"\n    ): Assessment {",
    1
)
policy = policy.replace(
    "recommendedGameMode = recommendedGameMode(thermalStatus)",
    "recommendedGameMode = recommendedGameMode(thermalStatus, preferredGameMode)",
    1
)
policy_path.write_text(policy, encoding="utf-8")

page_path = root / "ui/Snapdragon7Gen3PerformancePage.kt"
page = page_path.read_text(encoding="utf-8")
page = page.replace("games.take(16).forEach", "games.forEach")
page = page.replace("推荐的本游戏 Game Mode：", "建议此游戏的运行模式：")
page = page.replace("FPS：", "帧率：").replace("1% Low：", "1%低帧率：").replace("Jank：", "卡顿率：")
page = page.replace("SM7550 系列识别成功", "芯片型号识别成功")
page = page.replace("当前设备：$chipsetName · 未匹配 SM7550", "当前设备：$chipsetName · 未匹配支持的芯片型号")
page = page.replace("CPU：1×Prime 最高 2.63 GHz · 3×性能核最高 2.4 GHz · 4×能效核最高 1.8 GHz", "中央处理器：1 个超大核最高 2.63 GHz · 3 个性能核最高 2.4 GHz · 4 个能效核最高 1.8 GHz")
page = page.replace("GPU：Qualcomm Adreno · Vulkan 1.3 / OpenCL 2.0 FP · 实际频率由设备固件动态调度", "图形处理器：高通 Adreno · 支持 Vulkan 1.3 / OpenCL 2.0 FP · 实际频率由设备固件动态调度")
page = page.replace("注意：这里展示的是平台规格上限，不代表实时频率，也不会强制锁定最高频率。", "注意：以上为平台规格，不是实时频率；本页面不会强制锁定最高频率。")
page = page.replace("编译", "预编译")
page = page.replace(
    '    val whitelisted = games.count { it.isOptimized }',
    '''    val displayChipsetName = when (chipsetName) {
        "Qualcomm Snapdragon 7 Gen 3" -> "高通骁龙 7 Gen 3"
        "SoC 未知" -> "芯片型号未知"
        else -> chipsetName
    }
    val whitelisted = games.count { it.isOptimized }'''
)
page = page.replace('$chipsetName · 芯片型号识别成功', '$displayChipsetName · 芯片型号识别成功')
page = page.replace('当前设备：$chipsetName · 未匹配支持的芯片型号', '当前设备：$displayChipsetName · 未匹配支持的芯片型号')
page = page.replace('建议此游戏的运行模式：\${modeLabel}', '\${modeAdvice}')
page_path.write_text(page, encoding="utf-8")

detector_path = root / "core/ChipsetProfileDetector.kt"
detector = detector_path.read_text(encoding="utf-8")
detector_path.write_text(detector, encoding="utf-8")

print("Applied Snapdragon import repair and game-profile audit corrections.")
