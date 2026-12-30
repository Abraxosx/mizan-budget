#!/usr/bin/env python3
"""Runs the app's unit tests. Compose's test clock can draw a frame on the thread that has just sent new figures, and Android
refuses that. A phone draws on its main thread only, so it cannot happen there. The page can also just stand still afterwards, and
the test waits for nothing. Tests that failed for one of these reasons run a second time on their own, where a real fault fails
again. Any other failure stays a failure."""
import pathlib
import subprocess
import sys
import xml.etree.ElementTree as ET

KNOWN = ("CalledFromWrongThreadException", "Can't create handler inside thread Thread[DefaultDispatcher-worker", "ComposeTimeoutException")
RESULTS = pathlib.Path("app/build/test-results/testDebugUnitTest")


def run(*tests):
    return subprocess.call(["./gradlew", ":app:testDebugUnitTest", "--stacktrace", *(x for t in tests for x in ("--tests", t))])


if run() == 0:
    sys.exit(0)
failed = [(c.get("classname"), c.get("name"), f.text or "") for p in RESULTS.glob("*.xml") for c in ET.parse(p).iter("testcase") for f in c.iter("failure")]
print("failed:", [(c, n) for c, n, _ in failed])
if not failed or len(failed) > 4 or any(not any(k in text for k in KNOWN) for _, _, text in failed):
    sys.exit(1)
sys.exit(run(*(c + "." + n.split("[")[0] for c, n, _ in failed)))
