#!/usr/bin/env python3
"""Pin the major 7.3 app version and artifact labels."""
from pathlib import Path
import argparse
import re

p=argparse.ArgumentParser()
p.add_argument("project_dir",type=Path)
project=p.parse_args().project_dir

gradle=project/"app/build.gradle.kts"
s=gradle.read_text(encoding="utf-8")
s,n1=re.subn(
    r'versionCode\s*=\s*System\.getenv\("VERSION_CODE"\)\?\.toIntOrNull\(\)\s*\?:\s*\d+',
    'versionCode = maxOf(System.getenv("VERSION_CODE")?.toIntOrNull() ?: 100073, 100073)',
    s,count=1
)
if n1!=1: raise SystemExit("Cannot uniquely set versionCode to 100073")
s,n2=re.subn(
    r'versionName\s*=\s*System\.getenv\("VERSION_NAME"\)\s*\?:\s*"[^"]+"',
    'versionName = "7.3"',
    s,count=1
)
if n2!=1: raise SystemExit("Cannot uniquely set versionName to 7.3")
gradle.write_text(s,encoding="utf-8")

strings=project/"app/src/main/res/values/strings.xml"
xml=strings.read_text(encoding="utf-8")
xml,n3=re.subn(
    r'(<string\s+name="app_full_title"[^>]*>).*?(</string>)',
    r'\1XZ 模式 7.3\2',
    xml,count=1,flags=re.S
)
if n3!=1: raise SystemExit("Cannot find app_full_title resource")
strings.write_text(xml,encoding="utf-8")

# App bar uses a literal title in the Compose root.
dashboard=project/"app/src/main/java/com/hyperboost/engine/ui/DashboardScreen.kt"
d=dashboard.read_text(encoding="utf-8")
d=d.replace('text = "HyperBoost",','text = "XZ 模式 7.3",',1)
dashboard.write_text(d,encoding="utf-8")

print("App version pinned to 7.3 (versionCode floor 100073); applicationId retained for update continuity.")
