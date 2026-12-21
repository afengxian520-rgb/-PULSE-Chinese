#!/usr/bin/env python3
"""Keep game-only whitelist sessions from triggering legacy system-wide automations."""
from pathlib import Path
import argparse

parser = argparse.ArgumentParser()
parser.add_argument("project_dir", type=Path)
args = parser.parse_args()

vm_path = args.project_dir / "app/src/main/java/com/hyperboost/engine/ui/MainViewModel.kt"
source = vm_path.read_text(encoding="utf-8")
old = """            applyGameProfile(game)
            startGameSession()
"""
new = """            applyGameProfile(game)
            // Legacy DND, rotation, keep-awake and background cleanup remain available
            // as separate user-controlled tools, but are not auto-run by game-only profiles.
"""
count = source.count(old)
if count != 1:
    raise SystemExit(f"expected exactly one game-session automation call, found {count}")
vm_path.write_text(source.replace(old, new, 1), encoding="utf-8")
print("Game-only whitelist sessions no longer trigger system-wide session automations.")
