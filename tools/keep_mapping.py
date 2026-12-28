#!/usr/bin/env python3
"""Keeps the names of our own code from the mapping of a release: keep_mapping.py mapping.txt VERSION_CODE"""
import gzip
import pathlib
import re
import sys

source, version = pathlib.Path(sys.argv[1]), int(sys.argv[2])
out, keep = [], False
for line in source.read_text(encoding="utf-8").splitlines():
    if line.startswith("#"):
        if not out or keep:
            out.append(line)
        continue
    if not line.startswith(" "):
        # Classes of libraries are only needed as the frame around ours, so they are left out.
        keep = bool(re.match(r"(?:app\.mizan\.|R8\$\$)", line))
    # Names of fields never appear in a stack trace.
    if keep and "residualsignature" not in line and ("(" in line or not line.startswith(" ") or line.lstrip().startswith("#")):
        out.append(line)
target = pathlib.Path(__file__).resolve().parent / "mappings" / f"{version}.txt.gz"
target.parent.mkdir(exist_ok=True)
with gzip.GzipFile(target, "wb", 9, mtime=0) as f:
    f.write(("\n".join(out) + "\n").encode())
print(target, target.stat().st_size, "bytes")
