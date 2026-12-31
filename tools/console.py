#!/usr/bin/env python3
"""Fetches what the developer console holds, as JSON or Markdown. Needs psql and the address of the database in MIZAN_DB_URL.

    python3 tools/console.py --markdown --version 2.7.0 --days 30 > reports.md
    python3 tools/console.py --person somebody@example.com > reports.json
"""
import argparse
import os
import subprocess
import sys
from urllib.parse import unquote, urlparse

p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
p.add_argument("--markdown", action="store_true")
p.add_argument("--version", default="")
p.add_argument("--person", default="")
p.add_argument("--days", type=int, default=30)
a = p.parse_args()
url = os.environ.get("MIZAN_DB_URL")
if not url:
    sys.exit("MIZAN_DB_URL is not set. It is under Connect in the Supabase project.")
u = urlparse(url)
query = f"select mizan.export_{'markdown' if a.markdown else 'json'}(nullif(:'version', ''), nullif(:'person', ''), :days)"
# The address goes through the environment, so that it is in no list of processes. The values are quoted by psql itself.
sys.exit(subprocess.run(["psql", "-X", "-At", "-v", "ON_ERROR_STOP=1", "-v", f"version={a.version}", "-v", f"person={a.person}", "-v", f"days={a.days}"], input=query, text=True, env={**os.environ, "PGHOST": u.hostname or "", "PGPORT": str(u.port or 5432), "PGUSER": unquote(u.username or "postgres"), "PGPASSWORD": unquote(u.password or ""), "PGDATABASE": u.path.strip("/") or "postgres"}).returncode)
