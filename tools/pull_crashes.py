#!/usr/bin/env python3
"""Fetches the crash summaries that phones have reported and turns them into work.

    python3 tools/pull_crashes.py            shows them
    python3 tools/pull_crashes.py --log      adds new ones to ITERATION_LOG.md
    python3 tools/pull_crashes.py --issues   opens or updates GitHub issues (needs `gh` with permission to write issues)

The summaries come from strangers' phones, so nothing in them is trusted: only names of code pass, and only problems that
point at a line that exists in this repository become an issue. Text that could talk to a reader, person or AI, cannot get in.
"""
import argparse
import gzip
import json
import os
import re
import shutil
import subprocess
import tempfile
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TYPE = re.compile(r"(?:[A-Za-z_$][A-Za-z0-9_$]*\.)+[A-Za-z_$][A-Za-z0-9_$]*")
FRAME = re.compile(r"((?:[A-Za-z_$][A-Za-z0-9_$]*\.)+[A-Za-z_$<][A-Za-z0-9_$<>-]*)\((SourceFile|Native|[A-Za-z_$][A-Za-z0-9_$]*\.(?:kt|java))(?::(\d{1,6}))?\)")
STEP = re.compile(r"(?:screen|action):[a-z_]{2,48}")
KIND = re.compile(r"[a-z_]{2,40}")
MODEL = re.compile(r"[A-Za-z0-9 ._()+-]{0,40}")
MOST_NEW = 5
FOLLOW = """1. Find the cause at the lines above. The report holds no data of the person, so the state has to be worked out from the steps.
2. Write a test that fails for this reason, then the fix.
3. Run `./gradlew test` and `./gradlew assembleRelease`, add a row to `ITERATION_LOG.md`, raise the version.
4. Close this issue with the commit. It comes back by itself if a newer version still has the problem."""


def setting(name):
    """The address and the public key the app itself uses."""
    text = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    m = re.search(name + r'", "([^"]+)"', text)
    return os.environ.get(name) or (m.group(1) if m else "")


def fetch(days):
    request = urllib.request.Request(setting("MIZAN_ACCOUNT_URL") + "/rest/v1/rpc/mizan_problems", json.dumps({"days": days}).encode(), {"apikey": setting("MIZAN_ACCOUNT_KEY"), "Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=30) as r:
        return json.loads(r.read(2_000_000))


def clean(p):
    """The same check once more on this side. None when anything does not look like code."""
    lists = [(p.get("types"), TYPE, 5), (p.get("frames"), FRAME, 24), (p.get("steps"), STEP, 12), (p.get("models"), MODEL, 12)]
    if any(not isinstance(l, list) or len(l) > most or not all(isinstance(x, str) and len(x) <= 180 and form.fullmatch(x) for x in l) for l, form, most in lists):
        return None
    if not (isinstance(p.get("mark"), str) and re.fullmatch(r"[0-9a-f]{32}", p["mark"]) and isinstance(p.get("kind"), str) and KIND.fullmatch(p["kind"])):
        return None
    if not all(isinstance(p.get(k), int) for k in ("version", "count")) or not all(isinstance(x, int) for x in p.get("sdks", [])):
        return None
    if not all(re.fullmatch(r"\d{4}-\d{2}-\d{2}", str(p.get(k))) for k in ("first_on", "last_on")):
        return None
    return p


def readable(frames, version):
    """R8 shortens names and moves lines. The mapping of that version turns them back."""
    mapping = ROOT / f"tools/mappings/{version}.txt.gz"
    tool = shutil.which("retrace") or next((str(x) for x in sorted(Path(os.environ.get("ANDROID_HOME", "/none")).glob("cmdline-tools/*/bin/retrace"))), None)
    if not mapping.exists() or not tool:
        return frames
    with tempfile.TemporaryDirectory() as d:
        (Path(d) / "map.txt").write_bytes(gzip.decompress(mapping.read_bytes()))
        (Path(d) / "stack.txt").write_text("java.lang.Exception\n" + "".join(f"\tat {f.replace('(Native)', '(Native Method)')}\n" for f in frames))
        done = subprocess.run([tool, f"{d}/map.txt", f"{d}/stack.txt"], capture_output=True, text=True, timeout=300)
    out = [l.strip().removeprefix("at ").replace("(Native Method)", "(Native)") for l in done.stdout.splitlines() if l.strip().startswith("at ")]
    out = [l for l in out if FRAME.fullmatch(l)]
    return out[:40] or frames


def place(frames):
    """The first line of our own code, if this repository really has it."""
    for f in frames:
        m = FRAME.fullmatch(f)
        if not m or not m.group(1).startswith("app.mizan.") or not m.group(3):
            continue
        path = m.group(1).rsplit(".", 1)[0]
        package, name = path.rsplit(".", 1)
        name = name.split("$")[0]
        for file in ROOT.glob(f"**/src/*/kotlin/**/{m.group(2)}"):
            text = file.read_text(encoding="utf-8")
            # The class has to be in that file, not just any name of a file with any name of a class.
            known = name == file.stem + "Kt" or re.search(rf"\b(?:class|object|interface)\s+{re.escape(name)}\b", text)
            if known and f"package {package}" in text and int(m.group(3)) <= len(text.splitlines()) + 1:
                return f"{file.relative_to(ROOT)}:{m.group(3)}"
    return None


def body(p):
    steps = " → ".join(f"`{s}`" for s in p["steps"]) or "unknown"
    rows = [("Kind", f"`{p['kind']}`"), ("Place", f"`{p['place']}`"), ("Times", p["count"]), ("Version", p["version"]), ("Android", ", ".join(map(str, sorted(p["sdks"])))), ("Phones", ", ".join(f"`{m}`" for m in p["models"] if m)), ("Seen", f"{p['first_on']} to {p['last_on']}"), ("Last steps", steps)]
    return "\n".join([f"<!-- mark:{p['mark']} -->", "Reported by phones whose owner allowed it. Names of code only, no data.", "", "| | |", "| --- | --- |", *[f"| {a} | {b} |" for a, b in rows], "", "```", *p["types"], *("  at " + f for f in p["frames"]), "```", "", "### What to do", FOLLOW, ""])


def title(p):
    return f"{p['kind']}: {(p['types'] or ['unknown'])[-1].split('.')[-1]} in {p['place'].split('/')[-1]}"[:120]


def gh(*args, text=None):
    return subprocess.run(["gh", *args], input=text, capture_output=True, text=True, check=True).stdout


def issues(problems):
    gh("label", "create", "crash", "--color", "B5545C", "--description", "Reported by the app itself", "--force")
    known = {}
    for i in json.loads(gh("issue", "list", "--label", "crash", "--state", "all", "--limit", "500", "--json", "number,state,body")):
        m = re.search(r"<!-- mark:([0-9a-f]{32}) -->", i["body"] or "")
        if m:
            known[m.group(1)] = i
    new = 0
    for p in problems:
        old = known.get(p["mark"])
        if old is None:
            if new < MOST_NEW:
                print(gh("issue", "create", "--title", title(p), "--label", "crash", "--body-file", "-", text=body(p)).strip())
                new += 1
        elif old["state"] == "OPEN":
            if old["body"].strip() != body(p).strip():
                gh("issue", "edit", str(old["number"]), "--body-file", "-", text=body(p))
        else:
            before = re.search(r"\| Version \| (\d+) \|", old["body"] or "")
            # Closed as fixed, but a newer version still has it.
            if before and p["version"] > int(before.group(1)):
                gh("issue", "edit", str(old["number"]), "--body-file", "-", text=body(p))
                gh("issue", "reopen", str(old["number"]))


def log(problems):
    file = ROOT / "ITERATION_LOG.md"
    text = file.read_text(encoding="utf-8")
    last = max([int(x) for x in re.findall(r"^\| (\d+) \|", text, re.M)] or [0])
    rows = []
    for p in problems:
        if p["mark"][:12] in text:
            continue
        last += 1
        rows.append(f"| {last} | Report from phones (`{p['mark'][:12]}`), {p['count']} times | `{title(p)}` | Open | Open |")
    if rows:
        file.write_text(text.rstrip("\n") + "\n" + "\n".join(rows) + "\n", encoding="utf-8")
    print(f"{len(rows)} new rows")


def main():
    a = argparse.ArgumentParser()
    a.add_argument("--days", type=int, default=30)
    a.add_argument("--issues", action="store_true")
    a.add_argument("--log", action="store_true")
    a.add_argument("--file", help="read the summaries from a file instead of the server")
    o = a.parse_args()
    raw = json.loads(Path(o.file).read_text()) if o.file else fetch(o.days)
    problems, dropped, nowhere = [], 0, 0
    for p in raw if isinstance(raw, list) else []:
        p = clean(p) if isinstance(p, dict) else None
        if p is None:
            dropped += 1
            continue
        p["frames"] = readable(p["frames"], p["version"])
        p["place"] = place(p["frames"])
        if p["place"] is None:
            nowhere += 1
            continue
        problems.append(p)
    # The same line in several versions is one problem; the newest version speaks for it.
    newest = {}
    for p in sorted(problems, key=lambda x: x["version"]):
        newest[p["mark"]] = p
    problems = sorted(newest.values(), key=lambda x: -x["count"])
    print(f"{len(problems)} problems, {nowhere} without a line of this code, {dropped} refused")
    for p in problems:
        print(f"{p['count']:>6} × {title(p)}  (version {p['version']})")
    if o.log:
        log(problems)
    if o.issues:
        issues(problems)


if __name__ == "__main__":
    main()
