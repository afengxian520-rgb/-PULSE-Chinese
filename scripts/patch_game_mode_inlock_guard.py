#!/usr/bin/env python3
"""Re-check foreground whitelist/session state inside the Game Mode mutex."""
from pathlib import Path
import argparse

p=argparse.ArgumentParser()
p.add_argument("project_dir",type=Path)
project=p.parse_args().project_dir
engine=project/"app/src/main/java/com/hyperboost/engine/core/PerformanceEngine.kt"
vm=project/"app/src/main/java/com/hyperboost/engine/ui/MainViewModel.kt"

s=engine.read_text(encoding="utf-8")
old='suspend fun setAndroidGameMode(packageName: String, mode: String = "performance"): Result<String> ='
new='suspend fun setAndroidGameMode(packageName: String, mode: String = "performance", shouldApply: () -> Boolean = { true }): Result<String> ='
if old in s:
    s=s.replace(old,new,1)
guard='''        gameModeMutex.withLock {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {'''
guarded='''        gameModeMutex.withLock {
            if (!shouldApply()) {
                return@withLock Result.failure(IllegalStateException("游戏会话已结束或应用已退出白名单，已跳过过期模式请求。"))
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {'''
if guard in s:
    s=s.replace(guard,guarded,1)
if "shouldApply: () -> Boolean" not in s or "已跳过过期模式请求" not in s:
    raise SystemExit("Failed to add in-lock Game Mode apply guard")

old='suspend fun resetAndroidGameMode(packageName: String): Result<String> ='
new='suspend fun resetAndroidGameMode(packageName: String, shouldReset: () -> Boolean = { true }): Result<String> ='
if old in s:
    s=s.replace(old,new,1)
guard='''    suspend fun resetAndroidGameMode(packageName: String, shouldReset: () -> Boolean = { true }): Result<String> =
        gameModeMutex.withLock {
            val validation = runCatching { requirePackage(packageName) }'''
guarded='''    suspend fun resetAndroidGameMode(packageName: String, shouldReset: () -> Boolean = { true }): Result<String> =
        gameModeMutex.withLock {
            if (!shouldReset()) {
                return@withLock Result.success("游戏已重新进入有效会话，已跳过过期恢复请求。")
            }
            val validation = runCatching { requirePackage(packageName) }'''
if guard in s:
    s=s.replace(guard,guarded,1)
if "shouldReset: () -> Boolean" not in s or "已跳过过期恢复请求" not in s:
    raise SystemExit("Failed to add in-lock Game Mode reset guard")
engine.write_text(s,encoding="utf-8")

m=vm.read_text(encoding="utf-8")
field='    private var activeProfilePackage: String? = null'
if field in m:
    m=m.replace(field,'    @Volatile private var activeProfilePackage: String? = null',1)

# Thermal adjustments: predicate is evaluated only after acquiring the engine mutex.
old='performanceEngine.setAndroidGameMode(packageName, targetMode)'
new='''performanceEngine.setAndroidGameMode(packageName, targetMode) {
                activeProfilePackage == packageName &&
                    _isSnapdragonProfileActive.value &&
                    telemetryHub.foregroundPackage.value == packageName &&
                    _installedGames.value.any { it.packageName == packageName && it.isOptimized }
            }'''
if old in m: m=m.replace(old,new,1)

# One-tap action is valid only while the same whitelisted package remains foreground.
old='performanceEngine.setAndroidGameMode(game.packageName, mode)'
new='''performanceEngine.setAndroidGameMode(game.packageName, mode) {
            telemetryHub.foregroundPackage.value == game.packageName &&
                _installedGames.value.any { it.packageName == game.packageName && it.isOptimized }
        }'''
if old in m: m=m.replace(old,new,1)

# Enabling chip policy must still target the same live foreground whitelist game.
old='performanceEngine.setAndroidGameMode(game.packageName, mode)'
new='''performanceEngine.setAndroidGameMode(game.packageName, mode) {
                    _isSnapdragonProfileActive.value &&
                        activeProfilePackage == game.packageName &&
                        telemetryHub.foregroundPackage.value == game.packageName &&
                        _installedGames.value.any { it.packageName == game.packageName && it.isOptimized }
                }'''
if old in m: m=m.replace(old,new,1)

# Disabling the thermal layer restores the user's saved game mode only for the still-active game.
old='performanceEngine.setAndroidGameMode(active.packageName, active.gameMode)'
new='''performanceEngine.setAndroidGameMode(active.packageName, active.gameMode) {
                activeProfilePackage == active.packageName &&
                    telemetryHub.foregroundPackage.value == active.packageName &&
                    _installedGames.value.any { it.packageName == active.packageName && it.isOptimized }
            }'''
if old in m: m=m.replace(old,new,1)

# Manual saved-mode changes must not be applied after the foreground session has changed.
old='performanceEngine.setAndroidGameMode(packageName, clean)'
new='''performanceEngine.setAndroidGameMode(packageName, clean) {
                    activeProfilePackage == packageName &&
                        telemetryHub.foregroundPackage.value == packageName &&
                        _installedGames.value.any { it.packageName == packageName && it.isOptimized }
                }'''
if old in m: m=m.replace(old,new,1)

# Profile application receives an in-lock session guard as a second line of defence.
old='performanceEngine.setAndroidGameMode(game.packageName, requestedGameMode)'
new='''performanceEngine.setAndroidGameMode(game.packageName, requestedGameMode) {
                activeProfilePackage == game.packageName &&
                    telemetryHub.foregroundPackage.value == game.packageName &&
                    _installedGames.value.any { it.packageName == game.packageName && it.isOptimized }
            }'''
if old in m: m=m.replace(old,new,1)

# The explicit Snapdragon enable button also needs an in-lock foreground check.
old='''performanceEngine.setAndroidGameMode(game.packageName, mode)
                    .onSuccess { _userFeedbackMessage.emit("\${game.appName}：已应用该游戏专属 $mode 模式。") }'''
new='''performanceEngine.setAndroidGameMode(game.packageName, mode) {
                    _isSnapdragonProfileActive.value &&
                        telemetryHub.foregroundPackage.value == game.packageName &&
                        _installedGames.value.any { it.packageName == game.packageName && it.isOptimized }
                }
                    .onSuccess { _userFeedbackMessage.emit("\${game.appName}：已应用该游戏专属 $mode 模式。") }'''
if old in m:
    m=m.replace(old,new,1)

# Turning off the Snapdragon policy returns the active package to its manually saved game preference,
# but must not write to a package that stopped being foreground while the request waited for the lock.
old='''performanceEngine.setAndroidGameMode(active.packageName, active.gameMode)
                .onFailure { _userFeedbackMessage.emit("\${active.appName}：恢复已保存游戏模式失败：\${it.message}") }'''
new='''performanceEngine.setAndroidGameMode(active.packageName, active.gameMode) {
                activeProfilePackage == active.packageName &&
                    telemetryHub.foregroundPackage.value == active.packageName &&
                    _installedGames.value.any { it.packageName == active.packageName && it.isOptimized }
            }
                .onFailure { _userFeedbackMessage.emit("\${active.appName}：恢复已保存游戏模式失败：\${it.message}") }'''
if old in m:
    m=m.replace(old,new,1)

if "已应用该游戏专属 $mode 模式。" in m:
    block=m[m.index("已应用该游戏专属 $mode 模式。")-360:m.index("已应用该游戏专属 $mode 模式。")+100]
    if ") {\n                    _isSnapdragonProfileActive.value" not in block:
        raise SystemExit("Snapdragon enable action was not guarded")
if "恢复已保存游戏模式失败" in m:
    block=m[m.index("恢复已保存游戏模式失败")-360:m.index("恢复已保存游戏模式失败")+100]
    if ") {\n                activeProfilePackage ==" not in block:
        raise SystemExit("Snapdragon disable action was not guarded")

# If a game is quickly re-enabled/re-entered, do not let an old async reset undo the new session.
old='performanceEngine.resetAndroidGameMode(updated.packageName)'
new='performanceEngine.resetAndroidGameMode(updated.packageName) { activeProfilePackage != updated.packageName }'
if old in m: m=m.replace(old,new,1)
old='performanceEngine.resetAndroidGameMode(gamePackage)'
new='performanceEngine.resetAndroidGameMode(gamePackage) { activeProfilePackage != gamePackage }'
if old in m: m=m.replace(old,new,1)

if m.count("setAndroidGameMode(") < 6 or "resetAndroidGameMode(gamePackage) { activeProfilePackage != gamePackage }" not in m:
    raise SystemExit("MainViewModel in-lock session guard insertion did not complete")
vm.write_text(m,encoding="utf-8")
print("Game Mode writes and resets now re-check foreground/whitelist state after acquiring the mutex.")
