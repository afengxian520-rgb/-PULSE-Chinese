#!/usr/bin/env python3
"""Ensure the localized chipset display name is declared after telemetry block replacement."""
from pathlib import Path
import argparse

p=argparse.ArgumentParser()
p.add_argument("project_dir",type=Path)
page=p.parse_args().project_dir/"app/src/main/java/com/hyperboost/engine/ui/Snapdragon7Gen3PerformancePage.kt"
s=page.read_text(encoding="utf-8")
used = "$displayChipsetName" in s
if not used:
    print("No localized chipset name reference found; no change needed.")
else:
    declaration='''    val displayChipsetName = when (chipsetName) {
        "Qualcomm Snapdragon 7 Gen 3" -> "高通骁龙 7 Gen 3"
        "SoC 未知" -> "芯片型号未知"
        else -> chipsetName
    }
'''
    if "val displayChipsetName =" not in s:
        anchor="    val whitelisted = games.count { it.isOptimized }\n"
        if s.count(anchor) != 1:
            raise SystemExit("Cannot find unique chipset display mapping insertion point")
        s=s.replace(anchor, declaration+anchor, 1)
    if "val displayChipsetName =" not in s or "$displayChipsetName" not in s:
        raise SystemExit("Chipset display mapping verification failed")
page.write_text(s,encoding="utf-8")
print("Chipset display mapping is declared and verified.")
