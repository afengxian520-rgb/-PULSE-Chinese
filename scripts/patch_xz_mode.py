#!/usr/bin/env python3
"""Apply the narrowly scoped XZ Mode source, branding, and launcher-icon patch."""
from __future__ import annotations

import argparse
import re
import shutil
from pathlib import Path


def replace_once(text: str, old: str, new: str, label: str) -> str:
    count = text.count(old)
    if count != 1:
        raise SystemExit(f"{label}: expected exactly one target block, found {count}")
    return text.replace(old, new, 1)


def set_string(xml: str, name: str, value: str) -> str:
    pattern = rf'(<string name="{re.escape(name)}">).*?(</string>)'
    updated, count = re.subn(pattern, lambda m: m.group(1) + value + m.group(2), xml, count=1, flags=re.S)
    if count != 1:
        raise SystemExit(f"Could not find string resource: {name}")
    return updated


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("project_dir", type=Path)
    parser.add_argument("icon_file", type=Path)
    args = parser.parse_args()

    project = args.project_dir.resolve()
    icon_source = args.icon_file.resolve()
    if not icon_source.is_file():
        raise SystemExit(f"Icon asset not found: {icon_source}")

    # Fix restoreAllDefaults: bucket/original/<package> holds a user's saved standby-bucket
    # value. It is metadata, not an Android Settings namespace/key, and must only be consumed
    # by the dedicated per-app restore block later in this method.
    engine = project / "app/src/main/java/com/hyperboost/engine/core/PerformanceEngine.kt"
    source = engine.read_text(encoding="utf-8")
    old_block = '''                id.startsWith("applied/") || id.startsWith("pkgs/") || id == "dnd_orig" -> continue
                id.contains('/') -> restoreSetting(id.substringBefore('/'), id.substringAfter('/'), deleteIfNoSnapshot = false)
'''
    new_block = '''                id.startsWith("applied/") ||
                    id.startsWith("pkgs/") ||
                    id.startsWith("bucket/original/") ||
                    id == "dnd_orig" -> continue
                // Only these prefixes are real Android Settings namespaces. Other slash-delimited
                // keys are engine metadata / backup values and must never be sent to settings put.
                id.startsWith("global/") || id.startsWith("system/") || id.startsWith("secure/") ->
                    restoreSetting(id.substringBefore('/'), id.substringAfter('/'), deleteIfNoSnapshot = false)
'''
    engine.write_text(replace_once(source, old_block, new_block, "restoreAllDefaults backup-key guard"), encoding="utf-8")

    # Rename the launcher/app labels while preserving package ID and upgrade compatibility.
    strings = project / "app/src/main/res/values/strings.xml"
    xml = strings.read_text(encoding="utf-8")
    for key, value in (
        ("app_name", "XZ模式"),
        ("app_full_title", "XZ模式"),
        ("quick_settings_tile_label", "XZ模式"),
        ("accessibility_service_name", "XZ模式游戏检测"),
    ):
        xml = set_string(xml, key, value)
    strings.write_text(xml, encoding="utf-8")

    # Use the user's uploaded character image for both adaptive launcher icon variants.
    res = project / "app/src/main/res"
    icon_dir = res / "drawable-nodpi"
    icon_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(icon_source, icon_dir / "xz_mode_icon.webp")
    icon_xml_dir = res / "mipmap-anydpi-v26"
    for name in ("ic_launcher.xml", "ic_launcher_round.xml"):
        path = icon_xml_dir / name
        xml = path.read_text(encoding="utf-8")
        xml = replace_once(
            xml,
            '@drawable/ic_launcher_foreground',
            '@drawable/xz_mode_icon',
            f"{name} foreground",
        )
        path.write_text(xml, encoding="utf-8")

    print("XZ Mode patch applied:")
    print("- restoreAllDefaults now skips bucket/original backup metadata")
    print("- launcher, quick settings, and accessibility labels renamed to XZ模式")
    print("- adaptive launcher icon updated from the supplied image")


if __name__ == "__main__":
    main()
