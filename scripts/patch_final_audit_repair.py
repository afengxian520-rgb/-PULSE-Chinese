#!/usr/bin/env python3
from pathlib import Path
import argparse, re

p = argparse.ArgumentParser()
p.add_argument("project_dir", type=Path)
root = p.parse_args().project_dir / "app/src/main/java/com/hyperboost/engine"

def file(rel):
    path = root / rel
    return path, path.read_text(encoding="utf-8")

# Fix the Kotlin self-reference that caused compileDebugKotlin to fail.
path, s = file("ui/Snapdragon7Gen3PerformancePage.kt")
s = s.replace('frameSourceLabel.contains("surface"', 'telemetry.frameSource.contains("surface"')
s = s.replace('frameSourceLabel.contains("gfx"', 'telemetry.frameSource.contains("gfx"')
s = s.replace('frameSourceLabel.contains("none"', 'telemetry.frameSource.contains("none"')
s = s.replace("重新预预编译", "重新预编译").replace("预预编译", "预编译")
s = s.replace("AOT", "ART")
path.write_text(s, encoding="utf-8")

# Package-scoped Game Mode: record only successful changes.
path, s = file("core/PerformanceEngine.kt")
old = '''                trackPackage("gamemode", packageName)
                exec("cmd game mode $mode $packageName", "Android Game Mode set to $mode for $packageName", "Game Mode unsupported or failed")'''
new = '''                exec(
                    "cmd game mode $mode $packageName",
                    "已为 $packageName 请求 $mode 游戏模式。",
                    "系统不支持或未接受该游戏模式请求"
                ).onSuccess { trackPackage("gamemode", packageName) }'''
if old in s:
    s = s.replace(old, new, 1)
elif new not in s:
    raise SystemExit("Could not find setAndroidGameMode tracking block")

# The game reset subcommand clears intervention overrides; it does not select STANDARD mode.
start = s.index("    /** Reset a package's Game Mode")
end = s.index("    /** Put a non-essential background package", start)
s = s[:start] + '''    /** Restore this package to standard Game Mode and stop tracking our override. */
    suspend fun resetAndroidGameMode(packageName: String): Result<String> {
        val validation = runCatching { requirePackage(packageName) }
        if (validation.isFailure) {
            return Result.failure(validation.exceptionOrNull() ?: IllegalArgumentException("Invalid package name"))
        }
        if (packageName !in trackedPackages("gamemode")) {
            return Result.success("$packageName 没有 XZ 留下的游戏模式覆写。")
        }
        return exec(
            "cmd game mode standard $packageName",
            "$packageName 的游戏模式已恢复为标准模式。",
            "恢复该游戏的标准模式失败"
        ).onSuccess { untrackPackage("gamemode", packageName) }
    }

''' + s[end:]

# Restore All must reset the selected package mode to STANDARD and preserve failed entries for retry.
pattern = r'        for \(pkg in trackedPackages\("gamemode"\)\) \{.*?        clearTracked\("gamemode"\)\n'
replacement = '''        for (pkg in trackedPackages("gamemode")) {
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
s2, n = re.subn(pattern, replacement, s, count=1, flags=re.DOTALL)
if n == 0 and replacement not in s:
    raise SystemExit("Could not find restoreAllDefaults Game Mode loop")
s = s2
path.write_text(s, encoding="utf-8")

# MainViewModel: cache a Game Mode only after the package command succeeds.
path, s = file("ui/MainViewModel.kt")
old = '''            if (_isSnapdragonProfileActive.value && isSnapdragon7Gen3) {
                lastSnapdragonThermalModePackage = game.packageName
                lastSnapdragonThermalMode = requestedGameMode
            }
            performanceEngine.setAndroidGameMode(game.packageName, requestedGameMode)
                .onFailure { results += "game mode: ${it.message}" }
'''
new = '''            performanceEngine.setAndroidGameMode(game.packageName, requestedGameMode)
                .onSuccess {
                    if (_isSnapdragonProfileActive.value && isSnapdragon7Gen3) {
                        lastSnapdragonThermalModePackage = game.packageName
                        lastSnapdragonThermalMode = requestedGameMode
                    }
                }
                .onFailure { results += "游戏模式：${it.message}" }
'''
if old in s:
    s = s.replace(old, new, 1)
elif new not in s:
    raise SystemExit("Could not locate applyGameProfile Game Mode cache block")

# Rebuild foreground transitions so leaving/switching a game resets the prior package's Game Mode.
start = s.index("    private suspend fun onForegroundChanged(pkg: String) {")
end = s.index("    fun requestShizukuPermission() {", start)
method = '''    private suspend fun onForegroundChanged(pkg: String) {
        if (pkg == context.packageName) {
            val previousGamePackage = activeProfilePackage
            if (previousGamePackage != null) {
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

'''
s = s[:start] + method + s[end:]

# endGameSession now also restores the package-specific Game Mode.
old = '''    /** Undoes only what the session itself switched on; tweaks you enabled by hand stay as they are. */
    private suspend fun endGameSession() {
        for (key in sessionApplied.toList()) {'''
new = '''    /** Restores the previous game's package mode and only this session's own switches. */
    private suspend fun endGameSession(gamePackage: String? = null) {
        if (gamePackage != null) {
            performanceEngine.resetAndroidGameMode(gamePackage).onFailure {
                Log.w(TAG, "Could not restore Game Mode for $gamePackage: ${it.message}")
                _userFeedbackMessage.emit("未能将该游戏恢复为标准模式：${it.message}")
            }
        }
        for (key in sessionApplied.toList()) {'''
if old in s:
    s = s.replace(old, new, 1)
elif new not in s:
    raise SystemExit("Could not find endGameSession declaration")

# Manual mode changes on the active game update the thermal cache only after success.
old = '''                performanceEngine.setAndroidGameMode(packageName, clean)
                    .onSuccess { emitMessage(game.appName + "已立即切换游戏模式。") }
                    .onFailure { emitMessage("系统未接受" + game.appName + "的游戏模式请求：" + it.message) }'''
new = '''                performanceEngine.setAndroidGameMode(packageName, clean)
                    .onSuccess {
                        if (_isSnapdragonProfileActive.value && isSnapdragon7Gen3) {
                            lastSnapdragonThermalModePackage = packageName
                            lastSnapdragonThermalMode = clean
                        }
                        emitMessage(game.appName + "已立即切换游戏模式。")
                    }
                    .onFailure { emitMessage("系统未接受" + game.appName + "的游戏模式请求：" + it.message) }'''
if old in s:
    s = s.replace(old, new, 1)
elif new not in s:
    raise SystemExit("Could not find active-game Game Mode handler")

# ART speed-profile is app code compilation, not a GPU shader operation or Game Mode setter.
old = '''    fun compileGameShaders(game: GameProfile) {
        viewModelScope.launch {
            if (!_installedGames.value.any { it.packageName == game.packageName && it.isOptimized }) {
                _userFeedbackMessage.emit("请先将 ${game.appName} 加入游戏白名单，再执行该游戏的代码编译。")
                return@launch
            }
            _isBusy.value = true
            try {
                val res = performanceEngine.compileAppSpeedProfile(game.packageName).getOrThrow()
performanceEngine.setAndroidGameMode(game.packageName, game.gameMode)

                val updated = _installedGames.value.map {
                    if (it.packageName == game.packageName) it.copy(isCompiled = true)
                    else it
                }
                _installedGames.value = updated
                gamePrefs.edit().putBoolean("compiled/${game.packageName}", true).apply()
                _userFeedbackMessage.emit("应用代码预编译已完成：${game.appName}.")'''
new = '''    fun compileGameShaders(game: GameProfile) {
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
                val result = performanceEngine.compileAppSpeedProfile(game.packageName).getOrThrow()
                val updated = _installedGames.value.map {
                    if (it.packageName == game.packageName) it.copy(isCompiled = true)
                    else it
                }
                _installedGames.value = updated
                gamePrefs.edit().putBoolean("compiled/${game.packageName}", true).apply()
                _userFeedbackMessage.emit("$result 此操作针对该游戏的 ART 应用代码；不保证提高平均帧率。")'''
if old in s:
    s = s.replace(old, new, 1)
elif new not in s:
    raise SystemExit("Could not locate compileGameShaders block")
for old, new in {
    '"$label couldn\\'t be enabled. Your phone may not support this feature, or Android may be blocking it. Check the required permission or Shizuku connection, then try again."':
    '"$label暂时无法启用。设备可能不支持此功能，或安卓系统限制了该操作。请检查所需权限和 Shizuku 连接状态后重试。"',
    '"$label error: ${e.message}"': '"$label执行失败：${e.message}"',
    '"Freeze error: ${e.message}"': '"冻结应用失败：${e.message}"',
    '"Background limit error: ${e.message}"': '"后台限制设置失败：${e.message}"',
    '"Auto tap needs Shizuku. Start it and allow Hyperboost first."': '"自动点击需要 Shizuku，请先启动 Shizuku 并授权 XZ 模式。"',
    '"Overlay permission is needed for the auto tap button."': '"自动点击需要悬浮窗权限，请前往系统设置授权。"',
    '"Touch boost error: ${e.message}"': '"触控优化失败：${e.message}"',
    '"Animation error: ${e.message}"': '"动画设置失败：${e.message}"',
    '"Wi-Fi boost error: ${e.message}"': '"Wi-Fi 优化失败：${e.message}"',
    '"Could not launch ${game.appName}"': '"无法启动${game.appName}。请确认游戏仍已安装。"',
    '"${game.appName}: ${results.size} tweak(s) unsupported on this device"': '"${game.appName}有${results.size}项设置不受此设备支持，其他已执行项目不受影响。"',
    '"Stability Guard: temperatures are normal again, refresh rate restored."': '"设备温度已恢复正常，稳定性保护已解除刷新率限制。"',
}.items():
    s = s.replace(old, new)
vm_path.write_text(s.replace("$", "$"), encoding="utf-8")

# 4) Localize remaining update dialogs and dashboard game labels.
path, s = file("MainActivity.kt")
for old, new in {
    '"HyperBoost Engine Pro $currentName is the latest version."': '"当前安装的 XZ 模式版本 $currentName 已是最新版本。"',
    '"HyperBoost Engine Pro ${update.version} is available."': '"XZ 模式发现新版本 ${update.version}。"',
    '"Your installed version is no longer supported. Update to continue."': '"当前安装的版本已停止支持，请更新后继续使用。"',
    '"To install updates, please enable \\'Install unknown apps\\' for HyperBoost."': '"要安装更新，请在系统设置中允许 XZ 模式安装未知应用。"',
    '"Open this address manually:\\\\n\\\\n$downloadPage"': '"请在浏览器中手动打开以下地址：\\\\n\\\\n$downloadPage"',
    '"Unable to download or verify the update."': '"无法下载或验证更新文件。"',
    '"Android\\'s package installer could not be opened (${e.message}). "': '"无法打开安卓安装程序（${e.message}）。"',
    '"Share the APK and install it manually."': '"请分享安装包，并在系统文件管理器中手动安装。"',
    '"The update is in app storage."': '"更新文件仍保存在应用存储空间。"',
    '"Sharing the APK does not install it."': '"分享安装包不会自动完成安装。"',
}.items():
    s = s.replace(old, new)
path.write_text(s.replace("$", "$"), encoding="utf-8")

path, s = file("ui/DashboardScreen.kt")
for old, new in {
    '"AOT shaders ready"': '"应用代码预编译完成"',
    '"Pre-compile AOT"': '"预编译 ART 应用代码"',
    '"Game profiles"': '"游戏档案"',
    '"Game mode"': '"游戏性能模式"',
    '"Performance"': '"性能优先"',
    '"Standard"': '"标准"',
    '"Battery"': '"省电"',
    '"Launch"': '"启动游戏"',
    '"No games detected on this device"': '"此设备尚未识别到游戏。"',
    '"Game Detection"': '"游戏识别服务"',
    '"Check for updates"': '"检查更新"',
    '"More actions"': '"更多操作"',
    '"Refresh status"': '"刷新授权状态"',
    '"Setup guide"': '"设置指南"',
}.items():
    s = s.replace(old, new)
path.write_text(s, encoding="utf-8")

print("Final audit repair applied.")
