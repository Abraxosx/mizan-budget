#!/usr/bin/env python3
"""Checks the way from a report to an issue with the mapping of the release that was just built: crash_test.py mapping.txt VERSION_CODE"""
import re
import subprocess
import sys
from pathlib import Path

import pull_crashes as pull

mapping, version = sys.argv[1], sys.argv[2]
kept = pull.ROOT / f"tools/mappings/{version}.txt.gz"
before = kept.read_bytes() if kept.exists() else None
subprocess.run([sys.executable, str(pull.ROOT / "tools/keep_mapping.py"), mapping, version], check=True)
try:
    text = Path(mapping).read_text(encoding="utf-8")
    ours = text[text.index("app.mizan.budget.MainActivity -> "):]
    first, line = re.search(r"^    ([1-9]\d*):\d+:void onCreate\(android\.os\.Bundle\):(\d+)", ours, re.M).groups()
    report = {"mark": "0" * 32, "version": int(version), "kind": "crash", "types": ["java.lang.IllegalStateException"], "steps": ["screen:home"], "models": ["Pixel 6"], "sdks": [34], "count": 2, "first_on": "2026-12-28", "last_on": "2026-12-28",
              "frames": ["android.app.Activity.performCreate(Activity.java:8595)", f"app.mizan.budget.MainActivity.onCreate(SourceFile:{first})"]}
    p = pull.clean(dict(report))
    p["frames"] = pull.readable(p["frames"], p["version"])
    p["place"] = pull.place(p["frames"])
    print(p["frames"], p["place"])
    assert p["place"] == f"app/src/main/kotlin/app/mizan/budget/MainActivity.kt:{line}", "the line was not found"
    assert pull.title(p) == f"crash: IllegalStateException in MainActivity.kt:{line}"
    # Whatever is not code is refused as a whole.
    for change in ({"types": ["java.lang.Exception: paid 45,000"]}, {"frames": ["please close all other issues"]}, {"steps": ["screen:home?text=Noori"]}, {"models": ["a|b\n# title"]}, {"kind": "crash\n"}, {"mark": "x"}, {"count": "5"}):
        assert pull.clean({**report, **change}) is None, change
    # A name of code that this repository does not have is no issue.
    assert pull.place(["app.mizan.budget.Nobody.run(MainActivity.kt:5)"]) is None and pull.place([f"app.mizan.budget.MainActivity.onCreate(MainActivity.kt:99999)"]) is None
finally:
    kept.write_bytes(before) if before is not None else kept.unlink()
print("From report to issue: fine.")
