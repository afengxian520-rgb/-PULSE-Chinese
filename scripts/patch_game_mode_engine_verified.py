#!/usr/bin/env python3
"""Fail-closed package-scoped Game Mode and ART operations."""
from pathlib import Path
import argparse

p = argparse.ArgumentParser()
p.add_argument("project_dir", type=Path)
project = p.parse_args().project_dir
core = project / "app/src/main/java/com/hyperboost/engine/core"
engine_path = core / "PerformanceEngine.kt"
engine = engine_path.read_text(encoding="utf-8")

parser_path = core / "GameModeOutputParser.kt"
parser_path.write_text(r'''package com.hyperboost.engine.core

/** Read-only result of Android's per-package game-mode listing command. */
internal data class GameModeInfo(
    val currentMode: String,
    val availableModes: Set<String>
)

internal object GameModeOutputParser {
    private val currentPattern = Regex(
        """current mode:\s*(standard|performance|battery|custom|unsupported)""",
        RegexOption.IGNORE_CASE
    )
    private val availablePattern = Regex(
        """available game modes:\s*\[([^\]]*)\]""",
        RegexOption.IGNORE_CASE
    )

    fun parse(output: String): GameModeInfo? {
        val current = currentPattern.find(output)?.groupValues?.getOrNull(1)?.lowercase()
            ?: return null
        val modesText = availablePattern.find(output)?.groupValues?.getOrNull(1)
            ?: return null
        val available = modesText.split(',')
            .map { it.trim().lowercase() }
            .filter { it in setOf("standard", "performance", "battery", "custom", "unsupported") }
            .toSet()
        if (available.isEmpty()) return null
        return GameModeInfo(current, available)
    }
}
''', encoding="utf-8")

def replace_region(source, start, end, replacement, label):
    a = source.find(start)
    if a < 0:
        raise SystemExit(label + ": start anchor missing")
    b = source.find(end, a + len(start))
    if b < 0:
        raise SystemExit(label + ": end anchor missing")
    return source[:a] + replacement + source[b:]

game_methods = r'''    /** Read supported modes for one package. Read-only and never changes another application. */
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

'''
engine = replace_region(
    engine,
    "    /**\n     * Set Android Game Mode for one package.",
    "    /** Put a non-essential background package",
    game_methods,
    "replace Game Mode API"
)

old_sig = "suspend fun compileAppSpeedProfile(packageName: String): Result<String> = withContext(Dispatchers.IO) {"
new_sig = "suspend fun compileAppSpeedProfile(packageName: String, shouldCompile: () -> Boolean): Result<String> = withContext(Dispatchers.IO) {"
if old_sig in engine:
    engine = engine.replace(old_sig, new_sig, 1)
elif new_sig not in engine:
    raise SystemExit("ART method signature missing")
old_gate = '''        val validation = runCatching { requirePackage(packageName) }
        if (validation.isFailure) {
            return@withContext Result.failure(validation.exceptionOrNull() ?: IllegalArgumentException("Invalid package name"))
        }
        val command = "cmd package compile -m speed-profile -f -v $packageName"'''
new_gate = '''        if (!shouldCompile()) {
            return@withContext Result.failure(IllegalStateException("该游戏已不在有效白名单状态，或当前正在运行；已跳过预编译。"))
        }
        val validation = runCatching { requirePackage(packageName) }
        if (validation.isFailure) {
            return@withContext Result.failure(validation.exceptionOrNull() ?: IllegalArgumentException("应用包名无效"))
        }
        val command = "cmd package compile -m speed-profile -f -v $packageName"'''
if old_gate in engine:
    engine = engine.replace(old_gate, new_gate, 1)
elif "if (!shouldCompile())" not in engine:
    raise SystemExit("ART gate insertion point missing")

old_restore = '''                    val originalMode = prefs.getString("gamemode/original/$pkg", null) ?: "standard"
                    val restored = shell.execute("cmd game mode $originalMode $pkg")
                        .getOrNull()?.exitCode == 0
                    if (restored) {
                        untrackPackage("gamemode", pkg)
                        prefs.edit().remove("gamemode/original/$pkg").apply()
                    } else {
                        problems += "未能将 $pkg 恢复为原来的游戏模式"
                    }'''
new_restore = '''                    val originalMode = prefs.getString("gamemode/original/$pkg", null)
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
                    }'''

if old_restore in engine:
    engine = engine.replace(old_restore, new_restore, 1)
elif new_restore not in engine:
    raise SystemExit("Restore All Game Mode block missing")

engine_path.write_text(engine, encoding="utf-8")

test_path = project / "app/src/test/java/com/hyperboost/engine/core/GameModeOutputParserTest.kt"
test_path.parent.mkdir(parents=True, exist_ok=True)
test_path.write_text(r'''package com.hyperboost.engine.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameModeOutputParserTest {
    @Test
    fun parsesAospSupportedModesOutput() {
        val parsed = GameModeOutputParser.parse(
            "com.example.game current mode: standard, available game modes: [standard,performance,battery]"
        )
        assertEquals("standard", parsed?.currentMode)
        assertEquals(setOf("standard", "performance", "battery"), parsed?.availableModes)
    }

    @Test
    fun unsupportedPackageIsNotMistakenForPerformanceSupport() {
        val parsed = GameModeOutputParser.parse(
            "com.example.app current mode: unsupported, available game modes: [unsupported]"
        )
        assertEquals("unsupported", parsed?.currentMode)
        assertEquals(setOf("unsupported"), parsed?.availableModes)
    }

    @Test
    fun malformedOutputFailsClosed() {
        assertNull(GameModeOutputParser.parse("Game modes unavailable"))
        assertNull(GameModeOutputParser.parse(
            "com.example.game current mode: performance, available game modes: []"
        ))
    }
}
''', encoding="utf-8")

# Patch ViewModel ART call with a second eligibility check at the engine boundary.
vm_path = project / "app/src/main/java/com/hyperboost/engine/ui/MainViewModel.kt"
vm = vm_path.read_text(encoding="utf-8")
old_compile = "val result = performanceEngine.compileAppSpeedProfile(game.packageName).getOrThrow()"
new_compile = '''val result = performanceEngine.compileAppSpeedProfile(game.packageName) {
                    _installedGames.value.any { it.packageName == game.packageName && it.isOptimized } &&
                        activeProfilePackage != game.packageName &&
                        telemetryHub.foregroundPackage.value != game.packageName
                }.getOrThrow()'''
if old_compile in vm:
    vm = vm.replace(old_compile, new_compile, 1)
elif "compileAppSpeedProfile(game.packageName) {" not in vm:
    raise SystemExit("ART callsite not found")
vm_path.write_text(vm, encoding="utf-8")

print("Package-only Game Mode now checks supported modes and verifies read-back; ART requires a live whitelist/idle predicate.")
