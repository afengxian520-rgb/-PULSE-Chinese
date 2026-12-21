#!/usr/bin/env python3
"""Normalize every Game Mode callsite to one explicit, named in-lock guard."""
from pathlib import Path
import argparse

p=argparse.ArgumentParser()
p.add_argument("project_dir",type=Path)
root=p.parse_args().project_dir/"app/src/main/java/com/hyperboost/engine"
vm_path=root/"ui/MainViewModel.kt"
s=vm_path.read_text(encoding="utf-8")

def region_replace(source, begin, end, old_call, new_call, label):
    start=source.index(begin)
    finish=source.index(end,start)
    region=source[start:finish]
    if new_call in region:
        return source
    pos=region.find(old_call)
    if pos<0:
        raise SystemExit(label+": original call not found")
    tail=pos+len(old_call)
    # Consume any existing Kotlin trailing lambda(s), including nested lambdas.
    while True:
        while tail<len(region) and region[tail].isspace():
            tail+=1
        if tail>=len(region) or region[tail]!="{":
            break
        depth=0
        in_string=False
        escaped=False
        closed=False
        for i in range(tail,len(region)):
            ch=region[i]
            if in_string:
                if escaped:
                    escaped=False
                elif ch=="\\":
                    escaped=True
                elif ch=='"':
                    in_string=False
                continue
            if ch=='"':
                in_string=True
            elif ch=="{":
                depth+=1
            elif ch=="}":
                depth-=1
                if depth==0:
                    tail=i+1
                    closed=True
                    break
        if not closed:
            raise SystemExit(label+": unbalanced trailing lambda")
    region=region[:pos]+new_call+region[tail:]
    return source[:start]+region+source[finish:]

calls=[
(
"private fun updateSnapdragonThermalGameMode(thermalStatus: Int?) {",
"private fun observeForegroundAppChanges()",
"performanceEngine.setAndroidGameMode(packageName, targetMode)",
"""performanceEngine.setAndroidGameMode(packageName, targetMode, shouldApply = {
                activeProfilePackage == packageName &&
                    _isSnapdragonProfileActive.value &&
                    telemetryHub.foregroundPackage.value == packageName &&
                    _installedGames.value.any { it.packageName == packageName && it.isOptimized }
            })""",
"thermal mode"
),
(
"fun activateOneTapBoost() = launchBoostTask {",
"/** Enables the Snapdragon 7 Gen 3 policy for explicitly whitelisted games only. */",
"performanceEngine.setAndroidGameMode(game.packageName, mode)",
"""performanceEngine.setAndroidGameMode(game.packageName, mode, shouldApply = {
            telemetryHub.foregroundPackage.value == game.packageName &&
                _installedGames.value.any { it.packageName == game.packageName && it.isOptimized }
        })""",
"one-tap mode"
),
(
"fun applySnapdragon7Gen3Profile() {",
"/** Turns the chip policy off and returns the active whitelisted game to its saved mode. */",
"performanceEngine.setAndroidGameMode(game.packageName, mode)",
"""performanceEngine.setAndroidGameMode(game.packageName, mode, shouldApply = {
                    _isSnapdragonProfileActive.value &&
                        telemetryHub.foregroundPackage.value == game.packageName &&
                        _installedGames.value.any { it.packageName == game.packageName && it.isOptimized }
                })""",
"enable Snapdragon mode"
),
(
"fun disableSnapdragon7Gen3Profile() = launchBoostTask {",
"private fun launchBoostTask(block: suspend () -> Unit) {",
"performanceEngine.setAndroidGameMode(active.packageName, active.gameMode)",
"""performanceEngine.setAndroidGameMode(active.packageName, active.gameMode, shouldApply = {
                activeProfilePackage == active.packageName &&
                    telemetryHub.foregroundPackage.value == active.packageName &&
                    _installedGames.value.any { it.packageName == active.packageName && it.isOptimized }
            })""",
"disable Snapdragon mode"
),
(
"fun setGameMode(packageName: String, mode: String) {",
"fun toggleGameOptimization(game: GameProfile) {",
"performanceEngine.setAndroidGameMode(packageName, clean)",
"""performanceEngine.setAndroidGameMode(packageName, clean, shouldApply = {
                    activeProfilePackage == packageName &&
                        telemetryHub.foregroundPackage.value == packageName &&
                        _installedGames.value.any { it.packageName == packageName && it.isOptimized }
                })""",
"manual game mode"
),
(
"private fun applyGameProfile(game: GameProfile) {",
"fun refreshDisplayConfig() {",
"performanceEngine.setAndroidGameMode(game.packageName, requestedGameMode)",
"""performanceEngine.setAndroidGameMode(game.packageName, requestedGameMode, shouldApply = {
                activeProfilePackage == game.packageName &&
                    telemetryHub.foregroundPackage.value == game.packageName &&
                    _installedGames.value.any { it.packageName == game.packageName && it.isOptimized }
            })""",
"automatic game profile"
)
]
for args in calls:
    s=region_replace(s,*args)

# Restore operations are also guarded inside the engine mutex, so an old restore
# cannot undo a package that has quickly re-entered the foreground whitelist.
s=s.replace(
    "performanceEngine.resetAndroidGameMode(updated.packageName) { activeProfilePackage != updated.packageName }",
    "performanceEngine.resetAndroidGameMode(updated.packageName, shouldReset = { activeProfilePackage != updated.packageName })"
)
s=s.replace(
    "performanceEngine.resetAndroidGameMode(gamePackage) { activeProfilePackage != gamePackage }",
    "performanceEngine.resetAndroidGameMode(gamePackage, shouldReset = { activeProfilePackage != gamePackage })"
)
if "resetAndroidGameMode(gamePackage, shouldReset =" not in s:
    raise SystemExit("end-game restore did not receive an in-lock lifecycle guard")

# A per-game command may only be issued from the six guarded code paths above.
unguarded=[]
for line_no,line in enumerate(s.splitlines(),1):
    if "performanceEngine.setAndroidGameMode(" in line and "shouldApply =" not in line:
        # The invocation is on the same line as shouldApply for all normalized callsites.
        unguarded.append((line_no,line.strip()))
if unguarded:
    raise SystemExit("Unverified Game Mode callsites remain: "+repr(unguarded))

vm_path.write_text(s,encoding="utf-8")
print("All Game Mode write callsites use one explicit shouldApply guard; restores use shouldReset.")
