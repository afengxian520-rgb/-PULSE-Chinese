#!/usr/bin/env python3
from pathlib import Path
import argparse
p = argparse.ArgumentParser()
p.add_argument('project_dir', type=Path)
args = p.parse_args()
vm = args.project_dir / 'app/src/main/java/com/hyperboost/engine/ui/MainViewModel.kt'
s = vm.read_text(encoding='utf-8')
needle = 'import com.hyperboost.engine.core.ChipsetProfileDetector\n'
replacement = needle + 'import com.hyperboost.engine.core.Snapdragon7Gen3Policy\n'
if replacement not in s:
    if s.count(needle) != 1:
        raise SystemExit('Could not find unique chipset detector import')
    s = s.replace(needle, replacement, 1)
    vm.write_text(s, encoding='utf-8')
print('Snapdragon7Gen3Policy import verified.')
