#!/usr/bin/env python3
"""Snapshot and restore each game's original Android Game Mode exactly."""
from pathlib import Path
import argparse, re

p=argparse.ArgumentParser()
p.add_argument("project_dir",type=Path)
engine=p.parse_args().project_dir/"app/src/main/java/com/hyperboost/engine/core/PerformanceEngine.kt"
s=engine.read_text(encoding="utf-8")

start=s.index("    /** Set Android OS Game Mode")
end=s.index("    /** Put a non-essential background package", start)
methods = r'''    /**
     * Set Android Game Mode for one package. Before the first override, read and save that
     * package's current mode. If the original mode cannot be read, do not risk changing it.
     */
    suspend fun setAndroidGameMode(packageName: String, mode: String = "performance"): Result<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return Result.failure(UnsupportedOperationException("安卓游戏模式需要 Android 12 或更新版本"))
        }
        val validation = runCatching {
            requirePackage(packageName)
            require(mode in setOf("standard", "performance", "battery", "custom")) { "Invalid game mode" }
        }
        if (validation.isFailure) {
            return Result.failure(validation.exceptionOrNull() ?: IllegalArgumentException("Invalid package or game mode"))
        }

        val originalKey = "gamemode/original/$packageName"
        val alreadyTracked = packageName in trackedPackages("gamemode")
        if (!prefs.contains(originalKey)) {
            // Builds before this snapshot feature tracked only whether XZ changed a game.
            // Their documented exit behaviour restored STANDARD, so migrate legacy tracked entries
            // to STANDARD instead of accidentally snapshotting the already-overridden mode.
            val modeOutput = if (alreadyTracked) null else readOut("cmd game list-modes $packageName")
            val originalMode = if (alreadyTracked) "standard" else modeOutput?.let {
                Regex("current mode:\\s*(standard|performance|battery|custom|unsupported)", RegexOption.IGNORE_CASE)
                    .find(it)?.groupValues?.get(1)?.lowercase()
            }
            if (originalMode == null || originalMode == "unsupported") {
                return Result.failure(UnsupportedOperationException(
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
        return result
    }

    /** Restore the exact mode captured before XZ first changed this package. */
    suspend fun resetAndroidGameMode(packageName: String): Result<String> {
        val validation = runCatching { requirePackage(packageName) }
        if (validation.isFailure) {
            return Result.failure(validation.exceptionOrNull() ?: IllegalArgumentException("Invalid package name"))
        }
        if (packageName !in trackedPackages("gamemode")) {
            return Result.success("$packageName 没有 XZ 留下的游戏模式覆写。")
        }
        val originalMode = prefs.getString("gamemode/original/$packageName", null)
            ?: "standard"
        return exec(
            "cmd game mode $originalMode $packageName",
            "$packageName 已恢复原来的 $originalMode 游戏模式。",
            "恢复该游戏原有模式失败"
        ).onSuccess {
            untrackPackage("gamemode", packageName)
            prefs.edit().remove("gamemode/original/$packageName").apply()
        }
    }

'''
s=s[:start]+methods+s[end:]

# Restore All must use the captured mode; legacy entries without a snapshot fall back to standard.
old='''        for (pkg in trackedPackages("gamemode")) {
            if (!SAFE_PACKAGE.matches(pkg)) {
                problems += "游戏包名无效，未能恢复游戏模式"
                continue
            }
            val restored = shell.execute("cmd game mode standard $pkg")
                .getOrNull()?.exitCode == 0
            if (restored) untrackPackage("gamemode", pkg)
            else problems += "未能将 $pkg 恢复为标准游戏模式"
        }
'''
new='''        for (pkg in trackedPackages("gamemode")) {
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
if old in s:
    s=s.replace(old,new,1)
elif new not in s:
    raise SystemExit("Could not find Restore All Game Mode loop to add original-mode restore")
engine.write_text(s,encoding="utf-8")
print("Original per-game Game Mode is now snapshotted and restored.")
