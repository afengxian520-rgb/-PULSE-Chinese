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
already = "not auto-run by game-only profiles." in source
if old in source:
    source = source.replace(old, new, 1)
elif already:
    print("Game-session system automations already isolated by the Snapdragon patch.")
else:
    raise SystemExit("Could not locate the expected game-session automation block.")
vm_path.write_text(source, encoding="utf-8")
print("Game-only whitelist sessions do not trigger system-wide session automations.")
