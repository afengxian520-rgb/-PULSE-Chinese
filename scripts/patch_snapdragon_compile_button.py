#!/usr/bin/env python3
"""Expose the existing package-scoped ART speed profile action on the Snapdragon page."""
from pathlib import Path
import argparse

p = argparse.ArgumentParser()
p.add_argument("project_dir", type=Path)
args = p.parse_args()
src = args.project_dir / "app/src/main/java/com/hyperboost/engine"

vm = src / "ui/MainViewModel.kt"
s = vm.read_text(encoding="utf-8")
old_guard = """    fun compileGameShaders(game: GameProfile) {
        viewModelScope.launch {
            _isBusy.value = true
"""
new_guard = """    fun compileGameShaders(game: GameProfile) {
        viewModelScope.launch {
            if (!_installedGames.value.any { it.packageName == game.packageName && it.isOptimized }) {
                _userFeedbackMessage.emit("请先将 ${game.appName} 加入游戏白名单，再执行该游戏的代码编译。")
                return@launch
            }
            _isBusy.value = true
"""
old_copy = "it.copy(isCompiled = true, isOptimized = true)"
new_copy = "it.copy(isCompiled = true)"
if old_guard in s:
    s = s.replace(old_guard, new_guard, 1)
elif new_guard not in s:
    raise SystemExit("compileGameShaders whitelist guard anchor not found")
if old_copy in s:
    s = s.replace(old_copy, new_copy, 1)
elif new_copy not in s:
    raise SystemExit("compileGameShaders must not auto-enroll apps into whitelist")
vm.write_text(s, encoding="utf-8")

page = src / "ui/Snapdragon7Gen3PerformancePage.kt"
s = page.read_text(encoding="utf-8")
s = s.replace(
    "    onSetPerformanceMode: (MainViewModel.GameProfile) -> Unit\n",
    "    onSetPerformanceMode: (MainViewModel.GameProfile) -> Unit,\n    onCompileAppProfile: (MainViewModel.GameProfile) -> Unit\n",
    1
)
button = """                        OutlinedButton(onClick = { onSetPerformanceMode(game) }, modifier = Modifier.fillMaxWidth(), enabled = isSupported && !isBusy) {
                            Text("为 ${game.appName} 设为性能模式")
                        }
"""
added = button + """                        OutlinedButton(onClick = { onCompileAppProfile(game) }, modifier = Modifier.fillMaxWidth(), enabled = isSupported && !isBusy) {
                            Text(if (game.isCompiled) "重新编译 ${game.appName} 应用代码" else "编译 ${game.appName} 应用代码（AOT）")
                        }
"""
if button in s:
    s = s.replace(button, added, 1)
elif "onCompileAppProfile(game)" not in s:
    raise SystemExit("Snapdragon page game action button anchor not found")
page.write_text(s, encoding="utf-8")

dash = src / "ui/DashboardScreen.kt"
s = dash.read_text(encoding="utf-8")
old = "                            onSetPerformanceMode = { viewModel.setGameMode(it.packageName, \"performance\") }\n"
new = "                            onSetPerformanceMode = { viewModel.setGameMode(it.packageName, \"performance\") },\n                            onCompileAppProfile = { viewModel.compileGameShaders(it) }\n"
if old in s:
    s = s.replace(old, new, 1)
elif "onCompileAppProfile = { viewModel.compileGameShaders(it) }" not in s:
    raise SystemExit("Dashboard Snapdragon callback anchor not found")
dash.write_text(s, encoding="utf-8")
print("Added opt-in, package-scoped AOT profile compilation to Snapdragon whitelist games.")
