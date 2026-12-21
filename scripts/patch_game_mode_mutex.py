#!/usr/bin/env python3
"""Serialize package Game Mode changes and restores to prevent foreground-transition races."""
from pathlib import Path
import argparse

parser = argparse.ArgumentParser()
parser.add_argument("project_dir", type=Path)
engine_path = parser.parse_args().project_dir / "app/src/main/java/com/hyperboost/engine/core/PerformanceEngine.kt"
s = engine_path.read_text(encoding="utf-8")

if "import kotlinx.coroutines.sync.Mutex" not in s:
    anchor = "import kotlinx.coroutines.withContext\n"
    if s.count(anchor) != 1:
        raise SystemExit("Could not find unique coroutine import anchor")
    s = s.replace(
        anchor,
        anchor + "import kotlinx.coroutines.sync.Mutex\nimport kotlinx.coroutines.sync.withLock\n",
        1
    )

if "private val gameModeMutex = Mutex()" not in s:
    anchor = "    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)\n"
    if s.count(anchor) != 1:
        raise SystemExit("Could not find unique preferences field")
    s = s.replace(
        anchor,
        anchor + "\n    // All per-package Game Mode changes and restores share this lock.\n    private val gameModeMutex = Mutex()\n",
        1
    )

start = s.index("    /**\n     * Set Android Game Mode for one package.")
end = s.index("    /** Put a non-essential background package", start)
methods = r'''    /**
     * Set Android Game Mode for one package. Snapshot the current OEM mode before the first
     * override. Serialize all changes so a delayed thermal request cannot overtake an exit restore.
     */
    suspend fun setAndroidGameMode(packageName: String, mode: String = "performance"): Result<String> =
        gameModeMutex.withLock {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                return@withLock Result.failure(UnsupportedOperationException("安卓游戏模式需要 Android 12 或更新版本"))
            }
            val validation = runCatching {
                requirePackage(packageName)
                require(mode in setOf("standard", "performance", "battery", "custom")) { "Invalid game mode" }
            }
            if (validation.isFailure) {
                return@withLock Result.failure(
                    validation.exceptionOrNull() ?: IllegalArgumentException("Invalid package or game mode")
                )
            }

            val originalKey = "gamemode/original/$packageName"
            val alreadyTracked = packageName in trackedPackages("gamemode")
            if (!prefs.contains(originalKey)) {
                val modeOutput = readOut("cmd game list-modes $packageName")
                val originalMode = modeOutput?.let {
                    Regex("current mode:\\s*(standard|performance|battery|custom|unsupported)", RegexOption.IGNORE_CASE)
                        .find(it)?.groupValues?.get(1)?.lowercase()
                }
                if (originalMode == null || originalMode == "unsupported") {
                    return@withLock Result.failure(UnsupportedOperationException(
                        "系统无法读取 $packageName 原来的游戏模式；为保护原设置，本次不修改。"
                    ))
                }
                prefs.edit().putString(originalKey, originalMode).apply()
            }

            val result = exec(
                "cmd game mode $mode $packageName",
                "已为 $packageName 请求 $mode 游戏模式。",
                "系统不支持或未接受该游戏模式请求"
            ).onSuccess {
                trackPackage("gamemode", packageName)
            }
            if (result.isFailure && !alreadyTracked) {
                prefs.edit().remove(originalKey).apply()
            }
            result
        }

    /** Restore the exact Game Mode captured before XZ first changed this package. */
    suspend fun resetAndroidGameMode(packageName: String): Result<String> =
        gameModeMutex.withLock {
            val validation = runCatching { requirePackage(packageName) }
            if (validation.isFailure) {
                return@withLock Result.failure(
                    validation.exceptionOrNull() ?: IllegalArgumentException("Invalid package name")
                )
            }
            if (packageName !in trackedPackages("gamemode")) {
                return@withLock Result.success("$packageName 没有 XZ 留下的游戏模式覆写。")
            }
            val originalMode = prefs.getString("gamemode/original/$packageName", null) ?: "standard"
            exec(
                "cmd game mode $originalMode $packageName",
                "$packageName 已恢复原来的 $originalMode 游戏模式。",
                "恢复该游戏原有模式失败"
            ).onSuccess {
                untrackPackage("gamemode", packageName)
                prefs.edit().remove("gamemode/original/$packageName").apply()
            }
        }

'''
s = s[:start] + methods + s[end:]

old_loop = '''        for (pkg in trackedPackages("gamemode")) {
            if (!SAFE_PACKAGE.matches(pkg)) {
                problems += "游戏包名无效，未能恢复游戏模式"
                continue
            }
            val originalMode = prefs.getString("gamemode/original/$pkg", null) ?: "standard"
            val restored = shell.execute("cmd game mode $originalMode $pkg")
                .getOrNull()?.exitCode == 0
            if (restored) {
                untrackPackage("gamemode", pkg)
                prefs.edit().remove("gamemode/original/$pkg").apply()
            } else {
                problems += "未能将 $pkg 恢复为原来的游戏模式"
            }
        }
'''
new_loop = '''        gameModeMutex.withLock {
            for (pkg in trackedPackages("gamemode")) {
                if (!SAFE_PACKAGE.matches(pkg)) {
                    problems += "游戏包名无效，未能恢复游戏模式"
                } else {
                    val originalMode = prefs.getString("gamemode/original/$pkg", null) ?: "standard"
                    val restored = shell.execute("cmd game mode $originalMode $pkg")
                        .getOrNull()?.exitCode == 0
                    if (restored) {
                        untrackPackage("gamemode", pkg)
                        prefs.edit().remove("gamemode/original/$pkg").apply()
                    } else {
                        problems += "未能将 $pkg 恢复为原来的游戏模式"
                    }
                }
            }
        }
'''
if old_loop in s:
    s = s.replace(old_loop, new_loop, 1)
elif new_loop not in s:
    raise SystemExit("Could not locate Game Mode restore loop for serialization")

engine_path.write_text(s, encoding="utf-8")
print("Per-package Game Mode apply/reset/restore operations are serialized.")
