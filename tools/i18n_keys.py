#!/usr/bin/env python3
"""Collects every user-facing English sentence into assets/i18n/en.json and reports gaps.

    python3 tools/i18n_keys.py          rewrite en.json
    python3 tools/i18n_keys.py --check  exit 1 when en.json is stale or a language misses a key
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "app/src/main/assets/i18n"
APP = ROOT / "app/src/main/kotlin/app/mizan/budget"
DOMAIN = ROOT / "core/domain/src/commonMain/kotlin/app/mizan/core/domain"

LITERAL = re.compile(r'"((?:[^"\\\n]|\\.)*)"')
# Raw strings, plain strings and comments in one pass, so "*/*" is not taken for a comment.
TOKENS = re.compile(r'"""[\s\S]*?"""|"(?:[^"\\\n]|\\.)*"|//[^\n]*|/\*[\s\S]*?\*/')
# Files whose strings are labels or sentences shown through t(), Msg(), Messages.show() or an exception key.
FILES = [*sorted((APP / "ui").rglob("*.kt")), *sorted((APP / "platform").glob("*.kt")), *sorted((APP / "backup").glob("*.kt")), *sorted((APP / "account").glob("*.kt")),
         *sorted((APP / "data").glob("Room*.kt")), APP / "data/ChangeExecutor.kt", APP / "data/Together.kt", APP / "data/Demo.kt", APP / "data/ShareRepository.kt", APP / "data/PeopleRepository.kt", APP / "data/PaydayRepository.kt", APP / "data/DebtRepository.kt", APP / "data/Wealth.kt", APP / "vault/IdVault.kt", APP / "ai/Capture.kt", *sorted((APP / "scan").glob("*.kt")), *sorted((APP / "family").glob("*.kt")), APP / "data/FamilyRepository.kt", *(DOMAIN / f for f in ("Copilot.kt", "Commands.kt", "Explorer.kt", "Planner.kt", "ChartMaker.kt", "Analytics.kt", "Starter.kt", "Everyday.kt", "Outlook.kt", "Recap.kt", "Together.kt", "Bills.kt", "Presets.kt", "Voice.kt"))]
THEME = ROOT / "core/theme/src/commonMain/kotlin/app/mizan/core/theme"
FILES += [THEME / "Themes.kt", THEME / "ThemeTokens.kt", THEME / "ThemeCode.kt"]
CALLS = re.compile(r'(?:\bt|\.t|Msg|show|Exception|Failed|get|MathLine|chip|named|subtitle)\(\s*(?:if \([^"]*\)\s*)?$')
NOT_TEXT = re.compile(r'^(?:0x[0-9a-fA-F]+|X-[A-Z-]+|OK-ACCESS-[A-Z]+|[A-Z]+_[0-9]+|[A-Za-z0-9]{30,}|[a-z_/{}$.:?&=0-9%-]+|https?:.*|.*\$\{?.*|SELECT .*|UPDATE .*|PRAGMA .*|DELETE .*|[A-Z_]+|[A-Z]{3}|\W*)$')
SKIP = {
    "GC=F", "SI=F",
    "258EAFA5-E914-47DA-95CA-C5AB0DC85B11", "42P01", "Invalid API key", "No API key", "PGRST106", "PGRST202", "PGRST205", "Prefer", "SHA-1", "header too long", "message too long", "seq taken", "wrong host",
    "NativeCrash", "NotResponding", "Names of screens and lines of code only. No amounts, names, notes or accounts.",
    "50 30 20", "too large", "unreadable image",
    "UNCHECKED_CAST", "UTF-8", "DEPRECATION", "StartActivityAndCollapseDeprecated", "Alerts", "Summary and reminders", "Helvetica", "Rates By Exchange Rate API",
    "Aa", "MainActivity", "IconOledGold", "IconPhantom", "IconAurora", "IconLight", "IconRose", "Mizan ", "Date", "HmacSha256", "Authorization", "Content-Type", "Bearer ", "Drive access has to be approved first", "Color.", "Range", "Location",
    "Only HTTPS is allowed", "HmacSHA256", "SHA-256", "Accept", "User-Agent", "Excel", "PDF", "DD/MM/YYYY", "MM/DD/YYYY", "YYYY-MM-DD", "YYYY", "DD", "MM", "HH:mm", "TLSv1.3", "no file", "Arabic", "Central Kurdish", "Tax deductible", "Amount in main currency", "Google Drive", "Google", "Binance", "Bybit", "GBp", "price", "value", "usd", "regularMarketPrice",
}
EXTRA = ["Crash or freeze", "Wrong math", "Sync or cloud", "Look and theme", "Assistant or scanner", "Something else", "online", "offline", "Last page", "Theme", "24 hours", "7 days", "30 days", "1 year", "All time", "days", "weeks", "months", "Watchlist changed", "Debt changed", "For your safety, locks and passwords are only changed in Settings.", "Sulaymaniyah", "Baghdad", "Erbil", "K", "M", "B", "km", "pcs", "kg", "g", "L", "pack", "box", "bunch", "dozen", "New bank alerts to review", "Open Mizan to confirm them.", "OK", "Undo", "Date", "Mizan", "Amount", "Category", "Account", "Payee", "Note", "Status"]


def domain_queries(text):
    """Copilot trigger words are matched, not shown."""
    start, end = text.find("private val words"), text.find("fun classify")
    return text[:start] + text[end:] if start >= 0 else text


def commands(text):
    """The words of requests are matched, not shown. What a step is called is shown."""
    start, end = text.find("    companion object {"), text.find("/** What each step means")
    return "\n".join(l if "Msg(" in l else re.sub(r"(?:has|hits|listOf|setOf|any)\([^)]*\)", "", l) for l in text[:start].split("\n")) + text[end:]


def explorer(text):
    text = text[:text.find("    internal companion object {")]
    return re.sub(r"(?:has\(q, listOf|&& !?has|setOf)\([^)]*\)", "", text)


def main():
    keys = set(EXTRA)
    for path in FILES:
        text = path.read_text(encoding="utf-8")
        if path.name == "Commands.kt":
            text = commands(text)
        if path.name == "Explorer.kt":
            text = explorer(text)
        if path.name == "Copilot.kt":
            text = domain_queries(text)
            text = re.sub(r"fun any\(vararg.*?else -> c\.period", "", text, flags=re.S)
        text = TOKENS.sub(lambda m: m.group(0) if m.group(0).startswith('"') and not m.group(0).startswith('"""') else " ", text)
        for m in LITERAL.finditer(text):
            s = m.group(1).replace('\\"', '"').replace("\\n", "\n")
            before = text[max(0, m.start() - 60):m.start()]
            shown = bool(CALLS.search(before))
            looks_like_text = bool(re.match(r"^[A-Z0-9%][^{}$<>|\\]*$", s)) and len(s) > 1
            if path.name == "Starter.kt" and re.search(r":[a-z_]+(?:,|$)", s):
                keys |= {part.split(":")[0].strip() for part in s.split(",")}
                continue
            if re.match(r"^(?:0x[0-9a-fA-F]+|X-[A-Z-]+|OK-ACCESS-[A-Z]+|[A-Z]+_[0-9]+|[A-Za-z0-9]{30,})$", s) or s in SKIP or (s not in EXTRA and NOT_TEXT.match(s)) and not (shown and re.search("[a-z]", s) and "$" not in s and "/" not in s and len(s) > 2):
                continue
            if any(x in before for x in ("testTag(", "Regex(", "getQueryParameter(", "PreferencesKey(", "Channel(", "file(", "File(", "mapOf(\"⌫\"")) and not shown:
                continue
            if shown or looks_like_text:
                keys.add(s)
    # The words of the tools are matched. Shown are only the answers and the names of the colours.
    tools = (DOMAIN / "AssistantTools.kt").read_text(encoding="utf-8")
    keys |= {m.replace('\\"', '"') for m in re.findall(r'(?:Msg\((?:if \([^"]*\) )?|h\.shown\(|(?<=else ))"((?:[^"\\\n]|\\.)*)"', tools) if m and " " in m or m in ("Me", "Expense")}
    keys |= set(re.findall(r'"([A-Z][a-z ]+)" to 0x', tools))
    names = "Saturday Sunday Monday Tuesday Wednesday Thursday Friday".split()
    keys |= set(names) | {n[:3] for n in names} | {"Expense", "Income", "Transfer", "Adjustment"}
    data = {k: k for k in sorted(keys)}
    target = OUT / "en.json"
    rendered = json.dumps(data, ensure_ascii=False, indent=0) + "\n"
    if "--check" not in sys.argv:
        target.write_text(rendered, encoding="utf-8")
        print(f"{len(data)} keys")
    problems = []
    if target.read_text(encoding="utf-8") != rendered:
        problems.append("en.json is stale, run tools/i18n_keys.py")
    for lang in sorted(p.stem for p in OUT.glob("*.json") if p.stem != "en"):
        table = json.loads((OUT / f"{lang}.json").read_text(encoding="utf-8"))
        missing = [k for k in data if not table.get(k)]
        broken = [k for k in data if table.get(k) and sorted(re.findall(r"%\d", k)) != sorted(re.findall(r"%\d", table[k]))]
        if missing:
            problems.append(f"{lang}: {len(missing)} missing, e.g. {missing[:5]}")
        if broken:
            problems.append(f"{lang}: placeholders differ in {broken[:5]}")
    print("\n".join(problems) or "all languages complete")
    if "--check" in sys.argv and problems:
        sys.exit(1)


if __name__ == "__main__":
    main()
