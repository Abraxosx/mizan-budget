#!/usr/bin/env python3
"""An independent second opinion on every figure the app shows.

Simulates one year (payday periods, 25 December 2025 to 24 December 2026) of a salaried person in
Iraq and works out what the app should show. It is written from the product brief and from the
formulas the app explains to its users (app/src/main/assets/kb/en.md), not from the Kotlin code, so
a mistake in the app is not repeated here. Money is always an int of minor units; fractions are exact.

    tools/year_oracle.py            print the script of the year and every expected figure
    tools/year_oracle.py --write    put both into YearTest.kt
    tools/year_oracle.py --check    fail when the tests do not hold the current figures
"""
import calendar
import random
import re
import sys
from collections import defaultdict
from datetime import date, timedelta
from fractions import Fraction
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TESTS = [ROOT / "core/domain/src/commonTest/kotlin/app/mizan/core/domain/YearTest.kt"]
FIRST, LAST = date(2025, 12, 25), date(2026, 12, 24)
PAYDAY = 25
DAY = timedelta(days=1)
RUNWAY_TARGET = 6
EXTRA_FOR_DEBTS = 150_000


# ---------------------------------------------------------------- exact arithmetic

def near(x):
    """Nearest whole number, ties to even: the rounding the app documents for money."""
    return round(Fraction(x))


def bps(part, whole):
    return None if whole == 0 else near(Fraction(part * 10_000, whole))


def change(now, before):
    """Change against the previous period in basis points; nothing to compare with when that was zero."""
    return None if before == 0 else near(Fraction((now - before) * 10_000, abs(before)))


def cents_to_dinars(cents, rate):
    return near(Fraction(cents, 100) * Fraction(rate))


# ---------------------------------------------------------------- calendar

def add_months(d, n):
    y, m = divmod(d.year * 12 + d.month - 1 + n, 12)
    return date(y, m + 1, min(d.day, calendar.monthrange(y, m + 1)[1]))


def period_of(d):
    start = d.replace(day=PAYDAY) if d.day >= PAYDAY else add_months(d.replace(day=PAYDAY), -1)
    return start, add_months(start, 1) - DAY


def days(a, b):
    return [a + timedelta(days=i) for i in range((b - a).days + 1)]


def months_left(today, due):
    """Set-asides still possible before the month of the due date, this month's included; at least one."""
    return max(1, due.year * 12 + due.month - today.year * 12 - today.month)


def occurrences(bill, a, b):
    """Dates of a bill between a and b. Every date is counted from the first one, so the 31st never drifts."""
    out, n = [], 0
    while True:
        k = n * bill["every"]
        d = bill["anchor"] + timedelta(days=7 * k) if bill["freq"] == "WEEKLY" else add_months(bill["anchor"], k * (12 if bill["freq"] == "YEARLY" else 1))
        if d > b:
            return out
        if d >= a:
            out.append(d)
        n += 1


# ---------------------------------------------------------------- the year, as things happen

SETUP = """
account|cash|CASH|IQD|400000|nw,safe,stats
account|bank|BANK|IQD|1850000|nw,safe,stats
account|box|SAVINGS|IQD|1000000|nw,safe,stats
account|usd|SAVINGS|USD|240000|nw,safe,stats
account|old|BANK|IQD|40000|nw,safe,stats
account|gold|INVESTMENT|IQD|3000000|nw,safe,stats
account|car|LOAN|IQD|-6000000|nw,safe,stats
account|float|EWALLET|IQD|500000|
category|salary||INCOME|SAVINGS|safe,stats
category|side||INCOME|SAVINGS|safe,stats
category|other||INCOME|SAVINGS|safe,stats
category|groceries||EXPENSE|NEEDS|safe,stats
category|rent||EXPENSE|NEEDS|safe,stats
category|utilities||EXPENSE|NEEDS|safe,stats
category|electricity|utilities|EXPENSE|NEEDS|safe,stats
category|internet|utilities|EXPENSE|NEEDS|safe,stats
category|transport||EXPENSE|NEEDS|safe,stats
category|health||EXPENSE|NEEDS|safe,stats
category|household||EXPENSE|NEEDS|safe,stats
category|dining||EXPENSE|WANTS|safe,stats
category|coffee|dining|EXPENSE|WANTS|safe,stats
category|shopping||EXPENSE|WANTS|safe,stats
category|fun||EXPENSE|WANTS|safe,stats
category|gifts||EXPENSE|WANTS|safe,stats
category|debt||EXPENSE|SAVINGS|safe,stats
category|worktrip||EXPENSE|WANTS|stats
category|parents||EXPENSE|WANTS|safe
fx|1450
budget|food|groceries|330000|FULL|2025-12-25
budget|out|dining|170000|UNUSED_ONLY|2025-12-25
budget|treats|shopping,fun|90000|NONE|2025-12-25
budget|home|utilities|75000|NONE|2025-12-25
budget|rides|transport|95000|FULL|2026-03-10
budget|all||1650000|NONE|2026-07-25
goal|reserve|EMERGENCY|9000000|1000000|200000|
goal|laptop|SAVINGS|900000|0|150000|
goal|insurance|SINKING_FUND|650000|0|0|2027-01-20
goal|feast|SINKING_FUND|120000|30000|0|2026-03-20
debt|family|1400000|400|100000
debt|car|6000000|1400|250000
bill|salary|INCOME|2100000|bank||salary|MONTHLY|1|2025-12-25|ask
bill|side|INCOME|150000|cash||side|MONTHLY|1|2026-01-05|auto
bill|rent|EXPENSE|550000|bank||rent|MONTHLY|1|2025-12-27|auto
bill|internet|EXPENSE|45000|bank||internet|MONTHLY|1|2025-12-31|auto
bill|streaming|EXPENSE|10000|bank||fun|MONTHLY|1|2025-12-28|auto
bill|cloud|EXPENSE|999|usd||fun|MONTHLY|1|2026-01-15|auto
bill|cleaner|EXPENSE|15000|cash||household|WEEKLY|2|2026-01-03|auto
bill|family loan|EXPENSE|100000|bank||debt|MONTHLY|1|2026-01-02|auto
bill|car payment|TRANSFER|250000|bank|car||MONTHLY|1|2026-01-02|auto
bill|car tax|EXPENSE|80000|bank||transport|YEARLY|1|2026-02-18|auto
bill|work licence|EXPENSE|60000|bank||worktrip|YEARLY|1|2026-05-12|auto
"""

EVENTS = """
2026-01-07|spend|cash|transport|12000|Work taxi|X
2026-01-08|spend|float|dining|64000|Client lunch
2026-01-09|share|dinner|cash|dining|55000|3|Corner Grill
2026-01-10|snap|january
2026-01-21|settle|cash|18333|Karwan
2026-01-25|fx|1465
2026-01-25|snap|payday
2026-01-26|transfer|usd-1|bank|usd|293000|19900
2026-02-01|archive|old
2026-02-10|split|shop-1|cash|86250|Hypermarket|groceries:61500,household:18750,gifts:6000
2026-02-14|spend|bank|gifts|65000|Flower shop
2026-02-19|settle|cash|18333|Dana
2026-02-20|goal|feast|90000
2026-03-01|fx|1482.5
2026-03-09|transfer|usd-2|usd|cash|20000|297500
2026-03-18|pending|dentist|bank|health|120000|Dentist
2026-03-19|spend|cash|gifts|90000|Nawroz gifts
2026-03-24|snap|lastday
2026-03-30|clear|dentist
2026-04-16|spend|bank|shopping|78000|Online order
2026-04-20|refund|refund|bank|other|45000|Online order
2026-04-24|move|out|reserve|20000
2026-04-26|fx|1497
2026-04-27|price|streaming|12500
2026-04-28|pending|course|bank|shopping|60000|Online course|2026-05-10
2026-04-30|spend|cash|dining|23500|Corner Grill
2026-04-30|snap|april
2026-05-06|clear|refund
2026-05-10|clear|course
2026-05-14|reconcile|cash|-3500
2026-05-20|price|cloud|1299
2026-05-28|spend|bank|parents|250000|Help for my parents
2026-06-03|spend|cash|worktrip|110000|Work trip
2026-06-10|snap|june
2026-07-01|fx|1511
2026-07-02|transfer|usd-3|bank|usd|604400|
2026-07-10|snap|july
2026-07-18|reconcile|gold|250000
2026-08-05|spend|cash||17250|Bazaar
2026-08-09|split|shop-2|usd|4999|Hypermarket|household:2001,shopping:2998
2026-08-20|spend|bank|health|185000|Clinic
2026-09-01|fx|1503.5
2026-09-26|snap|latesalary
2026-10-17|spend|bank|shopping|210000|Winter clothes
2026-11-05|fx|1522
2026-11-08|spend|bank|transport|1150000|Garage
2026-11-12|snap|broke
2026-12-04|spend|bank|fun|75000|Concert
2026-12-22|pending|boots|bank|shopping|35000|Online order
2026-12-23|spend|cash|transport|9000|Work taxi|X
2026-12-24|snap|yearend
"""
# The day on which each salary really arrived, when that was not the 25th.
LATE = {date(2026, 1, 25): date(2026, 1, 26), date(2026, 9, 25): date(2026, 9, 27)}


def everyday():
    """Ordinary shopping: the same every run, in amounts that exist as banknotes."""
    r = random.Random(2026)
    for d in days(FIRST, LAST):
        wd = d.weekday()
        if wd in (0, 4):
            yield d, "cash", "groceries", 250 * r.randint(100, 210), r.choice(["City Market", "City Market", "Corner Shop"])
        if wd == 3 and r.random() < 0.8:
            yield d, "cash", "dining", 500 * r.randint(24, 70), r.choice(["Corner Grill", "Pizza House", "Kebab Corner"])
        if wd in (1, 6) and r.random() < 0.6:
            yield d, "cash", "coffee", 250 * r.randint(8, 18), "Corner Cafe"
        if d.day in (4, 19):
            yield d, "cash", "transport", 1000 * r.randint(28, 42), "Fuel station"
        if d.day == 11:
            yield d, "bank", "electricity", 500 * r.randint(30, 90), "Power office"
        if d.day == 13 and r.random() < 0.7:
            yield d, "bank", "shopping", 1000 * r.randint(15, 60), "Family Mall"


# ---------------------------------------------------------------- the person's money

class Year:
    def __init__(self):
        self.today = FIRST
        self.accounts, self.categories, self.budgets, self.goals, self.debts, self.bills = {}, {}, {}, {}, {}, {}
        self.rate = None
        self.entries = []       # dicts: type account amount date category payee pending excluded parts base
        self.named = {}
        self.moves = defaultdict(int)       # (budget, period start) -> money moved out
        self.set_aside = []     # (goal, date, amount)
        self.ious = {}
        self.script = []
        self.expected = []

    # --- feeding

    def add(self, kind, account, amount, category=None, payee="", pending=False, excluded=False, parts=None, when=None, bill=None):
        dollar = self.accounts[account]["cur"] == "USD"
        base = cents_to_dinars(amount, self.rate) if dollar else amount
        e = dict(kind=kind, account=account, amount=amount, category=category or None, payee=payee, pending=pending, excluded=excluded,
                 parts=parts, base=base, rate=self.rate if dollar else None, date=when or self.today, bill=bill)
        self.entries.append(e)
        return e

    def setup(self, line):
        op, *f = line.split("|")
        if op == "account":
            self.accounts[f[0]] = dict(type=f[1], cur=f[2], opening=int(f[3]), flags=set(f[4].split(",")), archived=False)
        elif op == "category":
            self.categories[f[0]] = dict(parent=f[1] or None, kind=f[2], bucket=f[3], flags=set(f[4].split(",")))
        elif op == "fx":
            self.rate = Fraction(f[0])
        elif op == "budget":
            self.budgets[f[0]] = dict(cats=[c for c in f[1].split(",") if c], limit=int(f[2]), mode=f[3], start=date.fromisoformat(f[4]))
        elif op == "goal":
            self.goals[f[0]] = dict(kind=f[1], target=int(f[2]), saved=int(f[3]), monthly=int(f[4]), due=date.fromisoformat(f[5]) if f[5] else None)
        elif op == "debt":
            self.debts[f[0]] = dict(balance=int(f[1]), apr=int(f[2]), minimum=int(f[3]))
        elif op == "bill":
            self.bills[f[0]] = dict(kind=f[1], amount=int(f[2]), account=f[3], to=f[4] or None, category=f[5] or None, freq=f[6], every=int(f[7]),
                                    anchor=date.fromisoformat(f[8]), auto=f[9] == "auto")
        self.script.append(f"{FIRST}|{line}")

    def post_bills(self):
        for name, b in self.bills.items():
            if occurrences(b, self.today, self.today):
                if b["kind"] == "TRANSFER":
                    self.add("TRANSFER", b["account"], -b["amount"])
                    self.add("TRANSFER", b["to"], b["amount"])
                else:
                    sign = 1 if b["kind"] == "INCOME" else -1
                    self.named["bill " + name] = self.add(b["kind"], b["account"], sign * b["amount"], b["category"], name, pending=not b["auto"], bill=name)

    def do(self, line):
        d, op, *f = line.split("|")
        assert date.fromisoformat(d) == self.today, line
        out = line
        if op == "spend":
            self.add("EXPENSE", f[0], -int(f[2]), f[1], f[3], excluded=f[4:] == ["X"])
        elif op == "pending":
            self.named[f[0]] = self.add("EXPENSE", f[1], -int(f[3]), f[2], f[4], pending=True, when=date.fromisoformat(f[5]) if f[5:] else None)
        elif op == "refund":
            self.named[f[0]] = self.add("INCOME", f[1], int(f[3]), f[2], f[4], pending=True)
        elif op == "clear":
            self.named[f[0]]["pending"] = False
        elif op == "share":
            # The odd dinar stays with the person who paid; everyone else owes an equal share.
            total, people = int(f[3]), int(f[4])
            owed = total // people
            mine = total - owed * (people - 1)
            self.add("EXPENSE", f[1], -total, f[2], f[5], parts=[(f[2], mine, False), (None, total - mine, True)])
            self.ious = {"Karwan": owed, "Dana": owed}
            out += f"|{mine}"
        elif op == "settle":
            assert self.ious.pop(f[2]) == int(f[1])
            self.add("INCOME", f[0], int(f[1]), None, f[2], excluded=True)
        elif op == "split":
            parts = [(c, int(a), False) for c, a in (p.split(":") for p in f[4].split(","))]
            assert sum(p[1] for p in parts) == int(f[2])
            self.add("EXPENSE", f[1], -int(f[2]), None, f[3], parts=parts)
        elif op == "transfer":
            amount = int(f[3])
            arrived = int(f[4]) if f[4] else near(Fraction(amount * 100) / self.rate)
            self.add("TRANSFER", f[1], -amount)
            self.add("TRANSFER", f[2], arrived)
        elif op == "fx":
            self.rate = Fraction(f[0])
        elif op == "price":
            self.bills[f[0]]["amount"] = int(f[1])
        elif op == "archive":
            self.accounts[f[0]]["archived"] = True
        elif op == "reconcile":
            actual = self.balance(f[0])[0] + int(f[1])
            self.add("ADJUSTMENT", f[0], int(f[1]), excluded=True)
            out = f"{d}|reconcile|{f[0]}|{actual}"
        elif op == "goal":
            self.goals[f[0]]["saved"] += int(f[1])
            self.set_aside.append((f[0], self.today, int(f[1])))
        elif op == "move":
            self.moves[f[0], period_of(self.today)[0]] += int(f[2])
            self.goals[f[1]]["saved"] += int(f[2])
        elif op == "snap":
            self.snapshot(f[0])
        else:
            raise ValueError(line)
        self.script.append(out)

    def run(self):
        for line in SETUP.split("\n"):
            if line:
                self.setup(line)
        extra = defaultdict(list)
        for line in EVENTS.split("\n"):
                extra[line[:10]].append(line)
        shopping = defaultdict(list)
        for d, account, category, amount, payee in everyday():
            shopping[d].append(f"{d}|spend|{account}|{category}|{amount}|{payee}")
        for d in days(FIRST, LAST):
            self.today = d
            self.post_bills()
            lines = list(shopping[d])
            if d.day == PAYDAY and d not in LATE or d in LATE.values():
                lines.append(f"{d}|clear|bill salary")
            if d.day == 26:
                lines += [f"{d}|transfer|save|bank|box|200000|200000", f"{d}|goal|reserve|200000"]
                if d <= date(2026, 6, 26) and d.year == 2026:
                    lines.append(f"{d}|goal|laptop|150000")
            if d.day == 24 and d.month not in (3, 12):  # those two snapshots are taken before the money is put aside
                lines.append(f"{d}|goal|insurance|50000")
            if d.day == 6:
                lines.append(f"{d}|transfer|atm|bank|cash|600000|600000")
            snaps = [x for x in extra[str(d)] if "|snap|" in x]
            for line in lines + [x for x in extra[str(d)] if x not in snaps] + snaps:
                self.do(line)
        self.today = LAST
        self.year_figures()

    # --- balances

    def balance(self, account):
        mine = [e for e in self.entries if e["account"] == account]
        opening = self.accounts[account]["opening"]
        return opening + sum(e["amount"] for e in mine if not e["pending"]), opening + sum(e["amount"] for e in mine)

    def in_dinars(self, account, amount):
        return cents_to_dinars(amount, self.rate) if self.accounts[account]["cur"] == "USD" else amount

    # --- what counts as personal income and spending

    def parts(self, respect_stats=True):
        """(entry, category, amount in dinars, is income). Transfers, adjustments, other people's shares and entries kept out of the statistics are gone."""
        for e in self.entries:
            if e["kind"] not in ("INCOME", "EXPENSE") or e["excluded"]:
                continue
            if respect_stats and "stats" not in self.accounts[e["account"]]["flags"]:
                continue
            pieces = [(e["category"], abs(e["base"]))]
            if e["parts"]:
                pieces, total = [], 0
                for c, a, not_mine in e["parts"]:
                    value = cents_to_dinars(a, e["rate"]) if e["rate"] else a
                    total += value
                    if not not_mine:
                        pieces.append((c, value))
                assert total == abs(e["base"]), "pick amounts whose parts need no rounding rule"
            for c, a in pieces:
                if respect_stats and c and "stats" not in self.categories[c]["flags"]:
                    continue
                yield e, c, a, e["kind"] == "INCOME"

    def counted(self, a, b, respect_stats=True, pending=False):
        return [p for p in self.parts(respect_stats) if a <= p[0]["date"] <= b and (pending or not p[0]["pending"])]

    def top(self, c):
        return self.categories[c]["parent"] or c if c else "none"

    def spend(self, a, b):
        return sum(x[2] for x in self.counted(a, b) if not x[3])

    def income(self, a, b):
        return sum(x[2] for x in self.counted(a, b) if x[3])

    def by_category(self, a, b, income=False):
        out = defaultdict(int)
        for _, c, v, inc in self.counted(a, b):
            if inc == income:
                out[self.top(c)] += v
        return dict(out)

    def by_bucket(self, a, b):
        out = dict(NEEDS=0, WANTS=0, SAVINGS=0)
        for _, c, v, inc in self.counted(a, b):
            if not inc:
                out[self.categories[c]["bucket"] if c else "WANTS"] += v
        return out

    def saved(self, a, b):
        """Money booked under a savings category is kept, not spent."""
        return self.by_bucket(a, b)["SAVINGS"]

    # --- plans

    def budget(self, name, start):
        """Limit, carried in, moved out, spent and what is left in the period that begins on [start]."""
        b = self.budgets[name]
        carried, p = 0, period_of(b["start"])
        while True:
            wanted = set(b["cats"])
            spent = sum(v for _, c, v, inc in self.counted(*p) if not inc and (not wanted or c in wanted or self.top(c) in wanted))
            moved = self.moves[name, p[0]]
            left = b["limit"] + carried - moved - spent
            if p[0] == start:
                return b["limit"], carried, moved, spent, left
            carried = {"NONE": 0, "UNUSED_ONLY": max(0, left), "FULL": left}[b["mode"]]
            p = period_of(p[1] + DAY)

    def goal_share(self, g, name):
        """What a goal takes out of this period. Money already put away this period cannot be spent either."""
        start = period_of(self.today)[0]
        already = sum(a for n, d, a in self.set_aside if n == name and d >= start)
        missing_at_start = max(0, g["target"] - (g["saved"] - already))
        if g["kind"] == "SINKING_FUND":
            return -(-max(0, g["target"] - g["saved"]) // months_left(self.today, g["due"])) if g["due"] else g["monthly"]
        return min(g["monthly"], missing_at_start)

    def safe(self):
        a, b = period_of(self.today)
        ok = [p for p in self.counted(a, b, respect_stats=False, pending=True)
              if "safe" in self.accounts[p[0]["account"]]["flags"] and (not p[1] or "safe" in self.categories[p[1]]["flags"])]
        coming = [(x["kind"], self.in_dinars(x["account"], x["amount"]) * len(occurrences(x, self.today + DAY, b)))
                  for x in self.bills.values() if x["kind"] != "TRANSFER" and "safe" in self.categories[x["category"]]["flags"]]
        income = sum(v for _, _, v, inc in ok if inc) + sum(v for k, v in coming if k == "INCOME")
        bills = sum(v for e, _, v, inc in ok if not inc and e["pending"]) + sum(v for k, v in coming if k == "EXPENSE")
        spent = sum(v for e, _, v, inc in ok if not inc and not e["pending"])
        spent_today = sum(v for e, _, v, inc in ok if not inc and not e["pending"] and e["date"] == self.today)
        goals = sum(self.goal_share(g, n) for n, g in self.goals.items() if g["kind"] != "SINKING_FUND")
        funds = sum(self.goal_share(g, n) for n, g in self.goals.items() if g["kind"] == "SINKING_FUND")
        # Waiting payments from before this period still have to be paid.
        late = [p for p in self.counted(a - DAY * 400, a - DAY, respect_stats=False, pending=True)
                if p[0]["pending"] and "safe" in self.accounts[p[0]["account"]]["flags"] and (not p[1] or "safe" in self.categories[p[1]]["flags"])]
        bills += sum(v for _, _, v, inc in late if not inc)
        # What is really there: the balances of the everyday accounts, however the money came in.
        there = sum(self.in_dinars(n, self.balance(n)[0]) for n, x in self.accounts.items()
                    if x["type"] in ("CASH", "BANK", "CARD", "EWALLET") and "safe" in x["flags"] and not x["archived"])
        total = there - bills - goals - funds
        # Spread over today, the payday (the first day of the next period) and the days between.
        left = (b - self.today).days + 2
        return dict(there=there, income=income, bills=bills, goals=goals, funds=funds, spent=spent, today=spent_today, total=total, days=left,
                    allowance=max(0, total // left))

    def essentials(self):
        """Average essential spending over the last three full calendar months."""
        first = self.today.replace(day=1)
        months = [add_months(first, -back) for back in (3, 2, 1)]
        assert months[0] >= FIRST
        return near(Fraction(sum(self.by_bucket(a, add_months(a, 1) - DAY)["NEEDS"] for a in months), 3))

    def pay_off(self, order):
        """Interest is added at the start of a month, then every minimum is paid and the rest goes to the first debt in [order]."""
        owed = {n: d["balance"] for n, d in self.debts.items()}
        budget = sum(d["minimum"] for d in self.debts.values()) + EXTRA_FOR_DEBTS
        month, interest, done = 0, 0, {}
        while any(owed.values()):
            month += 1
            for n in owed:
                i = near(Fraction(owed[n] * self.debts[n]["apr"], 120_000))
                owed[n] += i
                interest += i
            money = budget
            for n in owed:
                pay = min(owed[n], self.debts[n]["minimum"])
                owed[n] -= pay
                money -= pay
            for n in order:
                pay = min(owed[n], money)
                owed[n] -= pay
                money -= pay
            for n in owed:
                if owed[n] == 0:
                    done.setdefault(n, month)
        return month, interest, done

    # --- figures

    def out(self, key, value):
        self.expected.append(f"{key}={'-' if value is None else value}")

    def day_figures(self, key, a, b):
        """Average and median day count every day of the period so far, also the ones without spending."""
        per_day = defaultdict(int)
        for e, _, v, inc in self.counted(a, b):
            if not inc:
                per_day[e["date"]] += v
        values = sorted(per_day[d] for d in days(a, b))
        n = len(values)
        self.out(f"{key}.day.mean", near(Fraction(sum(values), n)))
        self.out(f"{key}.day.median", near(Fraction(values[(n - 1) // 2] + values[n // 2], 2)))
        self.out(f"{key}.day.nospend", values.count(0))

    def snapshot(self, name):
        k = f"@{name}"
        a, b = period_of(self.today)
        self.out(f"{k}.date", self.today)
        total = 0
        for acc, info in self.accounts.items():
            current, projected = self.balance(acc)
            value = self.in_dinars(acc, current)
            self.out(f"{k}.balance.{acc}", f"{current},{projected},{value}")
            total += value if "nw" in info["flags"] else 0
        self.out(f"{k}.networth", total)
        liquid = sum(self.in_dinars(n, self.balance(n)[0]) for n, x in self.accounts.items() if x["type"] in ("CASH", "BANK", "CARD", "EWALLET", "SAVINGS") and not x["archived"])
        self.out(f"{k}.liquid", liquid)
        # Before April one of the last three months is December, of which only a week was recorded.
        if self.today >= date(2026, 4, 1):
            essential = self.essentials()
            self.out(f"{k}.essential", essential)
            self.out(f"{k}.runway", near(Fraction(liquid * 100, essential)))
            self.out(f"{k}.runway.target", essential * RUNWAY_TARGET)
            self.out(f"{k}.runway.shortfall", max(0, essential * RUNWAY_TARGET - liquid))
        for part, value in self.safe().items():
            self.out(f"{k}.safe.{part}", value)
        self.out(f"{k}.owed", sum(self.ious.values()))
        self.out(f"{k}.income", self.income(a, self.today))
        self.out(f"{k}.spend", self.spend(a, self.today))
        self.day_figures(k, a, self.today)
        streak, d = 0, self.today
        while d >= FIRST and not any(e["date"] == d and not inc for e, _, _, inc in self.counted(d, d)):
            streak += 1
            d -= DAY
        self.out(f"{k}.streak", streak)
        for n, x in self.budgets.items():
            if period_of(x["start"])[0] <= a:
                self.budget_line(f"{k}.budget.{n}", n, a)

    def budget_line(self, key, name, start):
        limit, carried, moved, spent, left = self.budget(name, start)
        self.out(key, f"{limit},{carried},{-moved},{spent},{left}")

    def year_figures(self):
        periods = []
        p = period_of(FIRST)
        while p[0] <= LAST:
            periods.append(p)
            p = period_of(p[1] + DAY)
        assert len(periods) == 12 and periods[-1][1] == LAST
        for i, (a, b) in enumerate(periods):
            k = f"#{a}"
            before = periods[i - 1] if i else None
            income, spend = self.income(a, b), self.spend(a, b)
            self.out(f"{k}.income", income)
            self.out(f"{k}.spend", spend)
            self.out(f"{k}.savingsrate", bps(income - spend + self.saved(a, b), income))
            if before:
                self.out(f"{k}.income.change", change(income, self.income(*before)))
                self.out(f"{k}.spend.change", change(spend, self.spend(*before)))
            bucket = self.by_bucket(a, b)
            for n, share in (("NEEDS", 5000), ("WANTS", 3000), ("SAVINGS", 2000)):
                self.out(f"{k}.bucket.{n}", f"{bucket[n]},{bps(bucket[n], income)},{near(Fraction(income * share, 10_000))}")
            now, old = self.by_category(a, b), self.by_category(*before) if before else {}
            for c in sorted(now):
                self.out(f"{k}.category.{c}", f"{now[c]},{old.get(c, 0)},{'-' if change(now[c], old.get(c, 0)) is None else change(now[c], old.get(c, 0))}")
            shops = defaultdict(lambda: [0, set()])
            for e, _, v, inc in self.counted(a, b):
                if not inc and e["payee"]:
                    shops[e["payee"]][0] += v
                    shops[e["payee"]][1].add(id(e))
            ranked = sorted(shops.items(), key=lambda s: -s[1][0])[:6]
            assert len({s[1][0] for s in ranked}) == len(ranked), "a tie would make the order a matter of taste"
            for r, (payee, (total, visits)) in enumerate(ranked[:5], 1):
                self.out(f"{k}.merchant.{r}", f"{payee},{total},{len(visits)},{near(Fraction(total, len(visits)))}")
            self.day_figures(k, a, b)
            for n, x in self.budgets.items():
                if period_of(x["start"])[0] <= a:
                    self.budget_line(f"{k}.budget.{n}", n, a)
        income, spend = self.income(FIRST, LAST), self.spend(FIRST, LAST)
        self.out("year.income", income)
        self.out("year.spend", spend)
        self.out("year.savingsrate", bps(income - spend + self.saved(FIRST, LAST), income))
        for c, v in sorted(self.by_category(FIRST, LAST).items()):
            self.out(f"year.category.{c}", v)
        snow = self.pay_off(sorted(self.debts, key=lambda n: self.debts[n]["balance"]))
        ava = self.pay_off(sorted(self.debts, key=lambda n: -self.debts[n]["apr"]))
        for n, (months, interest, done) in (("snowball", snow), ("avalanche", ava)):
            self.out(f"debt.{n}", f"{months},{interest}")
            for debt, month in done.items():
                self.out(f"debt.{n}.{debt}", month)
        self.out("debt.extra", EXTRA_FOR_DEBTS)


def fill(text, name, lines):
    body = "\n".join(lines)
    pattern = re.compile(rf'(private const val {name} = """\n).*?(""")', re.S)
    assert pattern.search(text), name
    return pattern.sub(lambda m: m.group(1) + body + "\n" + m.group(2), text)


def main():
    y = Year()
    y.run()
    if "--write" in sys.argv or "--check" in sys.argv:
        for path in TESTS:
            old = path.read_text()
            new = fill(fill(old, "SCRIPT", y.script), "EXPECTED", y.expected)
            if "--write" in sys.argv:
                path.write_text(new)
            elif new != old:
                sys.exit(f"{path.name} does not hold the current figures; run with --write")
        print(f"{len(y.script)} events, {len(y.expected)} expected lines")
    else:
        print("\n".join(y.script + [""] + y.expected))


if __name__ == "__main__":
    main()
