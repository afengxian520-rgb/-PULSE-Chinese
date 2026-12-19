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

    # The hosted Android runner exposes the stable API 36 platform, while this source
    # declares compileSdk 37. Compile against API 36 in CI; targetSdk remains 36 and the
    # app remains installable/runnable on newer Android releases (including API 37).
    gradle_file = project / "app/build.gradle.kts"
    gradle_source = gradle_file.read_text(encoding="utf-8")
    old_sdk_block = '''  // Android 17 is API 37. Keep targetSdk at 36 until the API 37 runtime behavior
  // changes have been exercised on physical devices.
  compileSdk = 37
'''
    new_sdk_block = '''  // Use the stable API 36 platform available in hosted CI. targetSdk remains 36;
  // the app continues to run on newer Android releases.
  compileSdk = 36
'''
    gradle_file.write_text(
        replace_once(gradle_source, old_sdk_block, new_sdk_block, "compile SDK compatibility"),
        encoding="utf-8",
    )

    # MainActivity uses rememberSaveable for Compose UI state. The original source omitted
    # its saveable-package import, which causes unresolved-reference errors and cascading
    # lambda-parameter inference errors during Kotlin compilation.
    activity = project / "app/src/main/java/com/hyperboost/engine/MainActivity.kt"
    activity_source = activity.read_text(encoding="utf-8")
    saveable_import = "import androidx.compose.runtime.saveable.rememberSaveable"
    wrong_saveable_import = "import androidx.compose.runtime.rememberSaveable"
    if re.search(r"\\brememberSaveable\\b", activity_source):
        if wrong_saveable_import in activity_source:
            activity_source = activity_source.replace(wrong_saveable_import, saveable_import)
        elif saveable_import not in activity_source:
            import_lines = [i for i, line in enumerate(activity_source.splitlines()) if line.startswith("import ")]
            if not import_lines:
                raise SystemExit("MainActivity.kt: expected imports but found none")
            activity_lines = activity_source.splitlines()
            activity_lines.insert(import_lines[-1] + 1, saveable_import)
            activity_source = "\n".join(activity_lines) + "\n"
        if wrong_saveable_import in activity_source:
            raise SystemExit("MainActivity.kt: incorrect rememberSaveable import remains")
        activity.write_text(activity_source, encoding="utf-8")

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
        old_foreground = '@drawable/ic_launcher_foreground'
        count = xml.count(old_foreground)
        if count < 1:
            raise SystemExit(f"{name}: launcher foreground reference not found")
        # Both the adaptive foreground and monochrome layer intentionally use the new image.
        xml = xml.replace(old_foreground, '@drawable/xz_mode_icon')
        path.write_text(xml, encoding="utf-8")

    print("XZ Mode patch applied:")
    print("- restoreAllDefaults now skips bucket/original backup metadata")
    print("- launcher, quick settings, and accessibility labels renamed to XZ模式")
    print("- adaptive launcher icon updated from the supplied image")


if __name__ == "__main__":
    main()
