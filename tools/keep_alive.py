"""Asks the account server one small question, so that a free project is not paused. Fails loudly when it is paused already."""
import sys
import time
import urllib.error
import urllib.request

from pull_crashes import setting

url, key = setting("MIZAN_ACCOUNT_URL"), setting("MIZAN_ACCOUNT_KEY")
if not url:
    sys.exit("No account server is set.")
for attempt in range(5):
    try:
        ask = urllib.request.Request(url.rstrip("/") + "/rest/v1/rpc/mizan_phone_bot", b"{}", {"apikey": key, "Content-Type": "application/json"})
        with urllib.request.urlopen(ask, timeout=30) as answer:
            print("The database answered:", answer.status)
            sys.exit(0)
    except (urllib.error.URLError, TimeoutError) as problem:
        print("No answer yet:", problem)
        time.sleep(20)
sys.exit("The project does not answer. Open supabase.com and choose Restore project. Nothing is lost on the phones.")
