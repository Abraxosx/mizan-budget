"""Drives the installed app through its screens with adb, saves a picture of each, and fails if the app crashes.

    pip install uiautomator2
    python3 tools/device_tour.py app-release.apk out_folder [screens] [data] [modules] [family] [locked] [random]

Used on the optimized release build, because code shrinking can break what works in a debug build.
"""
import os
import pathlib
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

import uiautomator2

PKG = "app.mizan.budget"
APK, OUT = sys.argv[1], pathlib.Path(sys.argv[2])
PARTS = sys.argv[3:] or ["screens", "data", "modules"]
# The family part has a second person with an app of their own, in a work profile on the same phone.
USER = 0
OUT.mkdir(parents=True, exist_ok=True)
DEADLINE = time.time() + 15 * 60
START = time.time()
device = uiautomator2.connect()
problems = []


def adb(*args, binary=False):
    r = subprocess.run(["adb", *args], capture_output=True, timeout=120)
    return r.stdout if binary else r.stdout.decode(errors="replace")


def shell(cmd):
    return adb("shell", cmd)


def nodes():
    if time.time() > DEADLINE:
        sys.exit("::error::The tour ran out of time.")
    try:
        return list(ET.fromstring(device.dump_hierarchy()).iter("node"))
    except Exception as e:  # the screen changed while it was being read
        print("retry:", type(e).__name__)
        time.sleep(1)
        return []


def box(n):
    return list(map(int, re.findall(r"-?\d+", n.get("bounds"))))


def plain(text):
    """Without the invisible direction marks around amounts."""
    return text.replace("\u2066", "").replace("\u2069", "").replace("\u00a0", " ")


def fill(label, text, in_sheet=False):
    tap(label)
    shell(f"input text '{text}'")
    time.sleep(0.8)
    if not in_sheet:  # Escape hides the keyboard on a screen, but closes a sheet
        shell("input keyevent 111")
        time.sleep(0.8)


def count(amount):
    """Types what was counted. A slow machine loses digits, and then it is typed again."""
    for _ in range(4):
        fill("#counted_1" if find("#counted_1") is not None else "Counted", str(amount))
        if find(f"{amount:,}", exact=False) is not None:
            return
        tap("#counted_1" if find("#counted_1") is not None else "Counted")
        shell("input keyevent 123")
        for _ in range(9):
            shell("input keyevent 67")
    problems.append(f"the machine did not type {amount}")


def find(want, exact=True):
    """[want] is `#tag`, or visible text or a spoken label."""
    for n in nodes():
        if want.startswith("#"):
            if n.get("resource-id", "").split("/")[-1] == want[1:]:
                return n
        elif any((v == want) if exact else (want in v) for v in (plain(n.get("text", "")), plain(n.get("content-desc", "")))):
            return n
    return None


def tap(want, scroll=0, exact=True, wait=12):
    if want.startswith("#tool_") and scroll:
        scroll = max(scroll, 12)  # the page of the tools is long
    end = time.time() + wait
    while time.time() < end or scroll > 0:
        n = find(want, exact)
        if n is None and scroll == 0 and want.startswith(("#add", "#page_add")):  # hidden while the page was moved down; a move back brings it again
            shell("input swipe 540 900 540 1200 200")
            time.sleep(0.7)
            n = find(want, exact)
        if n is not None:
            x1, y1, x2, y2 = box(n)
            if y2 - y1 > 8:
                shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
                time.sleep(0.4)
                return True
        if scroll > 0:
            swipe_up()
            scroll -= 1
        else:
            time.sleep(0.3)
    problems.append(f"not found: {want}")
    if len(problems) > 6:
        print(adb("logcat", "-d", "-b", "crash")[-6000:])
        sys.exit("::error::Too many problems: " + "; ".join(problems))
    print("NOT FOUND", want, "| on screen:", [n.get("text") for n in nodes() if n.get("text")][:25])
    shot("missing_" + re.sub(r"\W+", "_", want))
    return False


def open_tab(tab):
    """Limits are a tool; the other three stand on the bar."""
    if find("#tab_home") is None:
        home()
    if tab == "budgets":
        tap("#tab_tools")
        time.sleep(0.8)
        tap("#tool_budgets", scroll=6)
    else:
        tap(f"#tab_{tab}")
    time.sleep(1)


def check_bar(tabs=("home", "transactions", "insights", "tools")):
    """The + stands in the exact middle, and the four tabs are equally wide and equally far from both sides."""
    width = int(re.findall(r"(\d+)x\d+", shell("wm size"))[-1])
    b = {t: box(find(f"#tab_{t}")) for t in tabs}
    plus = box(find("#add"))
    order = sorted(b.values())
    wide = [x[2] - x[0] for x in order]
    print("bar:", width, order, "plus:", plus)
    if abs(plus[0] + plus[2] - width) > 2:
        problems.append(f"the + is {(plus[0] + plus[2] - width) / 2} pixels beside the middle")
    if max(wide) - min(wide) > 1 or abs(order[0][0] - (width - order[-1][2])) > 1:
        problems.append(f"the tabs are uneven: {order}")
    if len({(x[1], x[3]) for x in order}) != 1:
        problems.append("the tabs are not at the same height")


def swipe_up(times=1):
    for _ in range(times):
        shell("input swipe 540 1700 540 800 250")
        time.sleep(0.7)


def up():
    # Edit Home is the longest page. It needs eleven swipes from the end to the top.
    for _ in range(11):
        shell("input swipe 540 800 540 1900 150")
    time.sleep(0.5)


def down_to(tag):
    """From the top of the page to [tag], which is then tapped."""
    up()
    for _ in range(16):
        if find(tag) is not None:
            break
        swipe_up()
    # A tap on a list that is still rolling only stops it.
    last = None
    for _ in range(12):
        n = find(tag)
        place = None if n is None else box(n)
        if place is not None and place == last:
            break
        last = place
        time.sleep(0.3)
    tap(tag)


def shot(name):
    time.sleep(0.6)
    (OUT / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))
    if (OUT / f"{name}.png").stat().st_size == 0:  # pages with secrets allow no picture
        (OUT / f"{name}.png").unlink()
    if not shell(f"pidof {PKG}").strip():
        problems.append(f"the app was not running at: {name}")
    print(f"seen {name} at {time.time() - START:.0f} s", flush=True)


def hide_keyboard():
    if "mInputShown=true" in shell("dumpsys input_method"):
        shell("input keyevent 111")
        time.sleep(0.8)


def keyboard_down():
    """Escape would close a sheet. Back only takes the keyboard away as long as there is one."""
    if "mInputShown=true" in shell("dumpsys input_method"):
        shell("input keyevent 4")
        time.sleep(0.8)


def back():
    hide_keyboard()
    shell("input keyevent 4")
    time.sleep(0.5)


def add(amount, category, income=False):
    tap("#add")
    if income:
        for _ in range(3):  # a tap on a sheet that is still moving can miss
            tap("#type_income")
            time.sleep(0.8)
            if find(category) is not None:
                break
    for k in re.findall("000|00|.", amount):
        tap(f"#key_{k}")
    *parents, last = category.split(" > ")
    if parents:  # the list drops down every category, and a category its subcategories
        tap("#category_box")
        time.sleep(0.8)
        for name in parents:
            tap(f"#pick_{name}", scroll=7)
            time.sleep(0.8)
        shot("quick_add_" + parents[0].lower())
        tap(f"#pick_{last}", scroll=4)
        time.sleep(0.5)
    else:
        tap(last)
    if last == "Groceries":
        shot("quick_add")
    tap("#quick_save")
    if income:
        tap("#offer_later", wait=8)
        time.sleep(0.8)


def first_start(pictures=False):
    """Through the pages of the first start with everything as it is offered."""
    for i in range(30):
        if find("#onboarding_start") is not None:
            if pictures:
                shot("onboarding_last")
            tap("#onboarding_start")
            for _ in range(20):  # three cards welcome somebody new
                if find("#tour_skip") is not None:
                    break
                time.sleep(0.5)
            time.sleep(0.8)
            if pictures:
                shot("tour_1")
                tap("#tour_next")
                time.sleep(1)
                shot("tour_2")
            tap("#tour_skip")
            time.sleep(0.8)
            return True
        if pictures and i < 8:
            shot(f"onboarding_{i + 1}")
        tap("#onboarding_next")
        time.sleep(0.9)
    problems.append("the first start did not end")


def calm():
    # On a slow emulator the system's own apps can freeze and cover everything with an error box. Crashes of this app
    # are read from the log at the end instead.
    shell("settings put global hide_error_dialogs 1; am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS")
    if (stuck := find("Wait")) is not None:
        x1, y1, x2, y2 = box(stuck)
        shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")


def prepare():
    calm()
    print(adb("install", "-r", APK))
    shell(f"pm clear {PKG}")
    adb("logcat", "-c")
    begin(pictures=True)


def begin(pictures=False):
    """Opens the app of the current person and goes through its first start if there is one."""
    print(shell(f"am start --user {USER} -W -n {PKG}/.AppActivity"))
    for _ in range(20):
        if find("#add") is not None or find("#onboarding_next") is not None:
            break
        time.sleep(1)
    if find("#add") is None:
        shot("onboarding")
        tap("#onboarding_account", scroll=2)
        for _ in range(20):  # "back" before the page is there would leave the app
            if find("#onboarding_account") is None:
                break
            time.sleep(0.5)
        shot("onboarding_account")
        if find("#onboarding_account") is None:  # the account is optional, and skipping it goes on with the next page
            tap("#account_skip", scroll=2)
        for _ in range(20):
            if find("#onboarding_next") is not None:
                break
            time.sleep(0.5)
        else:
            problems.append("skipping the account did not lead on")
        first_start(pictures)
    time.sleep(1)


def type_in(tag, text):
    tap(tag)
    shell(f"input text '{text}'")
    time.sleep(0.8)


def plus(choice):
    """Holding the + offers what else can be added."""
    x1, y1, x2, y2 = box(find("#add"))
    shell(f"input swipe {(x1 + x2) // 2} {(y1 + y2) // 2} {(x1 + x2) // 2} {(y1 + y2) // 2} 900")
    time.sleep(1)
    tap(f"#menu_{choice}")


def core():
    """What a person does in the first five minutes: salary, dividing it, savings, a category with its limit, and help."""
    plus("salary")
    time.sleep(1)
    expect("Salary", "the salary category is not chosen")
    for k in ("1", "5", "00", "000"):
        tap(f"#key_{k}")
    shot("core_salary")
    tap("#quick_save")
    time.sleep(1.5)
    shot("core_offer")
    tap("#offer_divide")
    time.sleep(1.5)
    expect("1,500,000", "the salary is not there to be divided")
    tap("#divide_502030")
    time.sleep(1)
    shot("core_divide")
    tap("#divide_save")
    time.sleep(1.5)
    home()
    expect("1,500,000", "the salary is not on Home")

    plus("savings")
    time.sleep(1)
    for k in ("4", "00", "000"):
        tap(f"#key_{k}")
    shot("core_savings")
    tap("#quick_save")
    time.sleep(2)
    # 300,000 were planned as savings, so putting 400,000 aside lowers what is safe to spend by another 100,000.
    expect("400,000", "the savings are not on Home")
    expect("1,100,000", "what remains is wrong after saving")
    shot("core_home")

    if find("#act_expense") is not None:
        problems.append("the quick buttons are still on Home by default")
    tap("#tab_tools")
    time.sleep(1)
    tap("#tool_categories", scroll=8)
    time.sleep(1.5)
    shot("core_categories")
    tap("#add_category")
    time.sleep(1)
    type_in("#category_name", "Transportation")
    shot("core_category_form")
    tap("#form_save", scroll=1)
    time.sleep(1.5)
    tap("#help")
    time.sleep(1)
    tap("#help_limit")
    time.sleep(1)
    shot("core_help")
    tap("#help_do", scroll=1)
    time.sleep(1.5)
    for _ in range(20):
        if find("Transportation") is not None:
            break
        swipe_up()
    expect("Transportation", "the new category is not in the list")
    shot("core_new_category")
    home()


def order_of(*tags):
    """Where these stand on the page, from top to bottom."""
    seen = {t: find("#" + t) for t in tags}
    return sorted((t for t in tags if seen[t] is not None), key=lambda t: box(seen[t])[1])


def edit_home():
    """Widgets are added, moved, made small and taken away, and all of it is still there after the app was closed."""
    up()
    tap("#edit_home")
    time.sleep(1)
    shot("edit_home")
    tap("#reset_home", scroll=14)
    time.sleep(1)
    down_to("#add_SHOPPING")
    time.sleep(1)
    down_to("#remove_PILLS")
    time.sleep(1)
    if find("#remove_PILLS") is not None:
        problems.append("the widget is still in the list after it was removed")
    up()
    tap("#widget_SAFE")
    time.sleep(1)
    tap("#down_SAFE")
    time.sleep(1)
    if order_of("widget_SAFE", "widget_LOOKS")[:1] != ["widget_LOOKS"]:
        problems.append("the widget did not move down")
    tap("#size_SAFE")
    time.sleep(1)
    shot("edit_home_changed")
    shell(f"am force-stop {PKG}")
    shell(f"am start -W -n {PKG}/.AppActivity")
    time.sleep(3)
    shot("home_restarted")
    if find("#pill_income") is not None:
        problems.append("a removed widget came back after a restart")
    a, b = find("Safe to spend"), find("#home_insights")
    if a is None or b is None or box(a)[1] < box(b)[1]:
        problems.append("the order of Home was lost after a restart")
    for _ in range(8):
        if find("Make a list") is not None or find("Shopping lists") is not None:
            break
        swipe_up()
    else:
        problems.append("the added widget is not on Home after a restart")
    shot("home_added")
    up()
    tap("#edit_home")
    time.sleep(1)
    tap("#reset_home", scroll=14)
    time.sleep(1)
    home()
    time.sleep(1)
    up()
    order = ["accounts_rail", "safe_total", "home_insights", "pill_income"]
    if order_of(*order) != order:
        problems.append("Home is not back to the default")
    shot("home_reset")


def screens():
    shot("home_empty")
    core()

    for amount, category in (("85000", "Groceries"), ("12500", "Food > Coffee"), ("40000", "Vehicle > Fuel")):
        add(amount, category)
    shot("home")
    if find("Hide") is not None:
        tap("Hide")
        time.sleep(1)
    shot("home_plain")
    # A card is held and dragged below the next one, and stays there.
    safe = find("Safe to spend")
    if safe is None:
        problems.append("no cards to drag")
    else:
        y = box(safe)[1] + 20
        shell(f"input draganddrop 300 {y} 300 {y + 800} 1500")
        time.sleep(1.5)
        shot("home_dragged")
        a, b = find("Safe to spend"), find("#home_insights")
        if a is not None and b is not None and box(a)[1] < box(b)[1]:
            problems.append("the card did not move")
    edit_home()
    swipe_up(2)
    shot("home_lower")

    check_bar()
    for tab in ("transactions", "budgets", "insights"):
        open_tab(tab)
        shot(f"tab_{tab}")
    swipe_up(2)
    shot("insights_lower")
    for _ in range(3):
        shell("input swipe 540 800 540 1900 150")
    for view in ("habits", "trends"):
        tap(f"#view_{view}")
        time.sleep(1)
        shot(f"insights_{view}")
    back()
    time.sleep(1)
    tap("#tab_transactions")
    bar = find("#month_bar")
    if bar is None:
        problems.append("no month bar")
    else:
        x1, y1, x2, y2 = box(bar)
        shell(f"input swipe 300 {(y1 + y2) // 2} 850 {(y1 + y2) // 2} 200")
        time.sleep(1)
        shot("one_month")
        if find("All months") is not None:
            problems.append("the month did not change")
        shell(f"input swipe 850 {(y1 + y2) // 2} 300 {(y1 + y2) // 2} 200")
        time.sleep(1)
    tap("Coffee")
    shot("entry_details")
    back()
    tap("#tab_home")

    shell(f"am start -a android.intent.action.VIEW -d 'mizan://add?amount=5000&payee=Tea' {PKG}")
    time.sleep(2)
    shot("link_add")
    back()
    shell(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'Paid 18,000 for dinner with friends, split 3 ways' -n {PKG}/.QuickAddActivity")
    time.sleep(2)
    shot("shared_text")
    back()
    shell(f"am start -n {PKG}/.AppActivity")
    time.sleep(1)

    tap("#tab_tools")
    time.sleep(1)
    shot("tools")
    type_in("#tools_search", "gold")
    expect("Investments", "the search on Tools does not find gold")
    shot("tools_search")
    tap("Clear")
    hide_keyboard()
    for row in TOOLS:
        if row in ("Exchange rates", "Shopping lists", "Family budget", "Cash check"):
            continue  # the other parts look at these with something in them
        if tap("#tool_" + TOOLS[row], scroll=2, wait=4):
            shot("screen_" + re.sub(r"\W+", "_", row).lower())
            back()
    swipe_up(2)
    shot("tools_end")
    up()
    tap("#open_settings")
    shot("settings")
    # The link a browser sends after a Google login. Without a login that began here it must do nothing but explain itself.
    if tap("Log in or create an account", wait=4):
        shot("account")
        back()
    shell(f"am start -a android.intent.action.VIEW -d 'mizan://login?code=1' {PKG}")
    time.sleep(2)
    shot("account_link")
    back()
    if tap("Starting setup", scroll=3, wait=4):
        tap("#start_zero_based")
        swipe_up()
        shot("setup")
        if tap("#setup_apply", scroll=2):
            time.sleep(2)
            shot("setup_changed")
        else:
            back()
    for row in ("Categories", "Automatic rules", "Bank alerts", "Assistant", "Appearance", "Language and formats", "Security and privacy"):
        if tap(row, scroll=3, wait=4):
            shot("screen_" + re.sub(r"\W+", "_", row).lower())
            back()
    swipe_up(3)
    shell("input swipe 540 900 540 1200 400")  # the first of the rows would be half under the title
    time.sleep(0.8)
    shot("settings_end")
    labels = [n.get("text") for n in nodes() if n.get("text")]
    print("settings end:", labels)
    for row in ("Import", "Export", "Backup and restore", "Check the ledger", "Trash"):
        if tap(row, scroll=1, wait=4):
            shot("screen_" + re.sub(r"\W+", "_", row).lower())
            back()
    back()


def look():
    shell("cmd uimode night yes")
    time.sleep(3)
    shell(f"am start -n {PKG}/.AppActivity")
    home()
    up()
    shot("home_dark")
    tap("#tab_tools", wait=10)
    tap("#tool_copilot", scroll=12)
    tap("#copilot_input")
    shell("input text 'how%smuch%sdid%sI%sspend%son%sgroceries'")
    tap("Send")
    time.sleep(2)
    shell("input keyevent 111")
    shot("assistant_dark")
    if find("IQD 85,000", exact=False) is None:
        problems.append("the assistant did not answer with the groceries total")
    tap("#copilot_input")
    shell("input text 'pie%schart%sof%smy%sspending%sby%scategory'")
    tap("Send")
    time.sleep(2)
    shell("input keyevent 111")
    shot("assistant_chart")
    if find("#keep_chart") is None:
        problems.append("the assistant did not draw the chart")
    back()
    back()
    # Black instead of dark gray, for screens that switch such pixels off.
    setting("Appearance")
    tap("OLED", scroll=3)
    time.sleep(1.5)
    home()
    up()
    shot("home_oled")
    tap("#tab_tools")
    time.sleep(1)
    shot("tools_oled")
    home()
    shell("settings put system font_scale 1.6")
    time.sleep(3)
    shell(f"am start -n {PKG}/.AppActivity")
    time.sleep(2)
    shot("home_large_text")
    open_tab("budgets")
    shot("budgets_large_text")
    tap("#open_divide")
    time.sleep(1.5)
    shot("divide_large_text")
    home()
    tap("#tab_tools")
    time.sleep(1)
    shot("tools_large_text")
    home()
    tap("#edit_home")
    time.sleep(1)
    shot("edit_home_large_text")
    back()
    home()
    tap("#add")
    time.sleep(1)
    shot("quick_add_large_text")
    back()
    shell("settings put system font_scale 1.0")
    shell("cmd uimode night no")
    time.sleep(2)


def data():
    """Backup, export, restore on a wiped app, and the PIN lock."""
    add("1500000", "Salary", income=True)
    add("12500", "Food > Coffee")
    # Save an encrypted backup, start again as on a new phone, restore it, and look for the old figures.
    setting("Backup and restore")
    fill("Backup password, at least 8 characters", "tour-pass-1")
    fill("Repeat the password", "tour-pass-1")
    tap("Save backup")
    time.sleep(3)
    shot("backup_save_dialog")
    tap("SAVE") if find("SAVE") is not None else tap("Save")
    for _ in range(60):  # stretching the password is slow on an emulator, on purpose
        if find("Last backup", exact=False) is not None:
            break
        time.sleep(1)
    else:
        problems.append("the backup was not saved")
    shot("backup_saved")
    back()
    tap("Export", scroll=2, wait=3)
    for _ in range(2):  # the lowest one: the button, then the one in the warning
        x1, y1, x2, y2 = max((box(n) for n in nodes() if n.get("text") == "Export"), key=lambda b: b[3], default=[0, 0, 0, 0])
        shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
        time.sleep(2)
    tap("SAVE") if find("SAVE") is not None else tap("Save")
    time.sleep(4)
    shot("export_done")
    shell(f"pm clear {PKG}")
    time.sleep(2)
    # Not -W: on a busy emulator it can wait for a window that has long been drawn.
    print(shell(f"am start -n {PKG}/.AppActivity"))
    for _ in range(40):
        if find("#onboarding_next") is not None:
            break
        time.sleep(1)
    else:
        print("on screen:", [n.get("text") for n in nodes() if n.get("text")][:20])
        print(adb("logcat", "-d", "-t", "400")[-20000:])
        problems.append("the app did not start again after it was wiped")
    shot("onboarding")
    tap("I have a backup", scroll=4, wait=3)
    tap("Choose backup file")
    time.sleep(4)
    shot("restore_picker")
    file = next((n for n in nodes() if n.get("text", "").endswith(".bak")), None)  # not the preview icon, which only names it
    if file is None:
        problems.append("the backup is not in the file picker")
    else:
        x1, y1, x2, y2 = box(file)
        shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
        time.sleep(3)
    fill("Backup password", "tour-pass-1", in_sheet=True)
    shot("restore_password")
    tap("Restore")
    time.sleep(6)
    # Somebody who is back after a new installation is welcomed with the short tour.
    if wait_for("#tour_skip", 10) is None:
        problems.append("the short tour does not greet somebody who is back")
    else:
        tap("#tour_skip")
        time.sleep(1)
    shot("restored")
    if find("IQD 1,487,500") is None:
        problems.append("the restored total is not on Home")

    setting("Security and privacy")
    tap("Lock with a PIN")
    fill("PIN, at least 4 digits", "4821", in_sheet=True)
    fill("Repeat the PIN", "4821", in_sheet=True)
    shot("pin_form")
    tap("Save")
    time.sleep(3)
    shell(f"am force-stop {PKG}")
    shell(f"am start -W -n {PKG}/.AppActivity")
    time.sleep(3)
    shot("locked")
    if find("IQD 1,487,500") is not None:
        problems.append("the locked app shows the balance")
    for k in "4821":
        tap(k)
    tap("Unlock")
    time.sleep(3)
    if find("IQD 1,487,500") is None:
        problems.append("the right PIN did not open the app")


def home():
    for _ in range(6):
        # A sheet that is still closing hides the tabs for a moment, and one "back" too many leaves the app.
        end = time.time() + 2.5
        while time.time() < end and find("#tab_home") is None:
            time.sleep(0.3)
        if find("#tab_home") is not None:
            break
        back()
        if PKG not in shell("dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'"):
            shell(f"am start --user {USER} -n {PKG}/.AppActivity")
            time.sleep(1.5)
    tap("#tab_home")


TOOLS = {  # in the order of the page, so that one way down passes all of them
    "Shopping lists": "lists", "Savings": "savings", "Family budget": "family", "Accounts": "accounts", "Subscriptions": "subscriptions", "Bills and income": "recurring", "Installments and circles": "commitments", "Debts": "debts", "Goals and saving for bills": "goals",
    "Outlook": "outlook", "What a month costs": "monthcost", "Wait-first list": "planned", "1-tap shortcuts": "shortcuts", "Compare futures": "scenarios", "Cash check": "cash",
    "Reports": "reports", "Year in review": "year", "Receipts and warranties": "receipts", "Investments": "assets", "Zakat": "zakat", "Exchange rates": "rates",
    "My outings": "outings", "Group costs": "groups", "Shared bills and IOUs": "ious", "Expense claim": "claims", "Business and tax": "business", "Loyalty & gift cards": "cards", "IDs Vault": "vault", "Files and voice notes": "attachments", "Undo history": "undo", "On your computer": "desktop", "Ask Mizan": "copilot", "Report a bug": "report",
}


def setting(row):
    home()
    for _ in range(3):
        shell("input swipe 540 800 540 1900 150")
    tap("#tab_tools")
    time.sleep(0.6)
    up()
    if row not in TOOLS:
        tap("#open_settings", wait=3)
        time.sleep(0.6)
    tap("#tool_" + TOOLS[row] if row in TOOLS else row, scroll=4, wait=3)


def expect(text, problem):
    if find(text, exact=False) is None:
        problems.append(problem)
        print("on screen:", [n.get("text") for n in nodes() if n.get("text")][:30])


def everyday():
    """What was added in 1.1: dollar price, generator, cash check and the year."""
    setting("Exchange rates")
    tap("Today's rate", scroll=1, wait=3)
    fill("100 dollars cost", "150000", in_sheet=True)
    tap("#form_save", scroll=1)
    time.sleep(1.5)
    expect("150,000", "the typed dollar price is not on the rates page")
    shot("dollar_rate")
    home()
    if find("Hide") is not None:
        tap("Hide")
        time.sleep(1)

    # The real channel, over the network of the test machine. Live prices are on by themselves, but a typed rate stays in use.
    setting("Exchange rates")
    tap("#use_street", scroll=2, wait=20)
    for i in range(20):
        if find("Market in Sulaymaniyah", exact=False) is not None:
            break
        time.sleep(1)
    expect("Sulaymaniyah", "the market price did not arrive")
    shot("dollar_live")
    setting("Exchange rates")
    expect("USD", "no dollar on the rates screen")
    shot("rates_live")
    home()
    setting("Categories")
    time.sleep(1)
    shot("categories")
    tap("Ready categories", scroll=22)
    time.sleep(1)
    shot("category_library")
    setting("Bills and income")
    tap("#preset_generator" if find("#preset_generator") is not None else "Generator bill", scroll=3)
    fill("Amperes", "5", in_sheet=True)
    fill("Price of 1 ampere", "12000", in_sheet=True)
    expect("60,000", "five amperes at 12,000 are not 60,000")
    shot("generator_form")
    tap("#form_save", scroll=3)
    time.sleep(1.5)
    shot("generator_bill")
    expect("60,000", "the generator bill was not saved")

    setting("Cash check")
    count(1400000)
    hide_keyboard()
    shot("cash_check")
    expect("less than expected", "the gap is not shown")
    tap("#cash_done", scroll=1)
    time.sleep(1.5)
    home()
    expect("1,400,000", "the counted cash is not the balance")

    setting("Year in review")
    shot("year_review")
    swipe_up(2)
    shot("year_review_lower")


def wealth():
    """What was added in 1.2: accounts, live prices, linked wallets, outlook, reports, groups and cards."""
    setting("Accounts")
    shot("accounts")
    tap("#add_account")
    tap("#type_loan", scroll=1)
    fill("#account_opening", "250000", in_sheet=True)
    tap("#form_save", scroll=1)
    time.sleep(2)
    expect("Loans", "the loan has no group")
    shot("accounts_loan")

    # Real prices over the network of the test machine.
    setting("Investments")
    tap("#add_asset")
    fill("#coin_search", "btc", in_sheet=True)
    fill("#asset_quantity", "0.01", in_sheet=True)
    tap("#form_save", scroll=1)
    for _ in range(25):
        if find("#assets_total") is not None and find("no price yet") is None and find("%", exact=False) is not None:
            break
        time.sleep(1)
    expect("0.01 BTC", "the coin was not added")
    expect("%", "the coin has no live price")
    tap("#add_asset")
    tap("#kind_gold")
    fill("#asset_quantity", "10", in_sheet=True)
    tap("#form_save", scroll=2)
    time.sleep(6)
    for _ in range(4):
        if find("21 karat", exact=False) is not None:
            break
        swipe_up()
    expect("21 karat", "the gold was not added")
    tap("Link a wallet or an exchange", scroll=6)
    fill("#wallet_address", "TJRabPrwbZy45sbavfcjinPJC18kjpRTv8", in_sheet=True)
    shot("link_wallet")
    tap("#form_save", scroll=1)
    for _ in range(25):
        if find("linked", exact=False) is not None:
            break
        time.sleep(1)
    up()
    for _ in range(5):
        if find("TRX", exact=False) is not None:
            break
        swipe_up()
    expect("TRX", "the wallet was not linked")
    shot("investments")

    setting("Outlook")
    time.sleep(1)
    shot("outlook")
    setting("Reports")
    time.sleep(1)
    shot("reports")
    setting("Group costs")
    tap("#add_group")
    fill("#group_name", "Trip", in_sheet=True)
    fill("#group_person", "Sara", in_sheet=True)
    tap("#form_save", scroll=1)
    time.sleep(1.5)
    tap("#add_cost")
    fill("#cost_title", "Hotel", in_sheet=True)
    fill("#cost_amount", "90000", in_sheet=True)
    tap("#form_save", scroll=2)
    time.sleep(1.5)
    expect("45,000", "half of the hotel is not owed")
    shot("group")
    setting("Loyalty & gift cards")
    tap("#add_card")
    fill("#card_name", "Carrefour", in_sheet=True)
    fill("#card_number", "4006381333931", in_sheet=True)
    tap("#form_save", scroll=1)
    time.sleep(1.5)
    tap("Carrefour")
    time.sleep(1)
    shot("shop_card")
    back()
    home()


def arabic():
    """The same app from right to left."""
    setting("Language and formats")
    tap("العربية")
    time.sleep(2)
    shot("ar_appearance")
    home()
    time.sleep(1)
    shot("ar_home")
    expect("المتاح للصرف", "Home is not in Arabic")
    if any("..." in (n.get("text") or "") or "…" in (n.get("text") or "") for n in nodes()):
        problems.append("a text is cut off in Arabic")
    swipe_up()
    shot("ar_home_lower")
    check_bar()
    for tab in ("transactions", "budgets", "insights"):
        open_tab(tab)
        shot(f"ar_{tab}")
        if tab == "budgets":
            if find("#mode_limits") is not None:
                tap("#mode_limits")
                time.sleep(1)
            tap("#open_divide")
            time.sleep(1.5)
            shot("ar_divide")
            back()
            time.sleep(0.8)
            tap("#help")
            time.sleep(1)
            shot("ar_help")
            back()
    swipe_up(2)
    shot("ar_insights_lower")
    back()
    time.sleep(1)
    tap("#add")
    for k in ("2", "5"):
        tap(f"#key_{k}")
    shot("ar_quick_add")
    tap("#thousands")
    expect("25,000", "25 did not become 25,000")
    back()
    home()
    tap("#tab_tools")
    time.sleep(1)
    shot("ar_tools")
    tap("#open_settings")
    shot("ar_settings")
    home()
    tap("#edit_home")
    time.sleep(1)
    shot("ar_edit_home")
    tap("#widget_SAFE")
    time.sleep(1)
    shot("ar_edit_home_row")
    home()


def modules():
    """Shopping lists, buckets, savings and the family space."""
    add("1500000", "Salary", income=True)
    setting("Shopping lists")
    tap("#add_list")
    tap("Weekly bazaar")
    tap("#form_save")
    tap("#add_item")
    shell("input text '2%skg%srice,bread'")
    tap("#add_item_button")
    time.sleep(1)
    hide_keyboard()
    time.sleep(1.5)  # the rows move down while the keyboard leaves
    tap("Rice")
    time.sleep(1.5)
    fill("Price of one (kg)", "1500", in_sheet=True)
    shot("item_form")
    tap("#form_save", scroll=2)
    time.sleep(1)
    hide_keyboard()
    shot("shopping_list")
    if find("IQD 3,000", exact=False) is None:
        problems.append("the list does not add up to 3,000")
    tap("#finish_shopping", scroll=1)
    shot("shopping_finish")
    tap("#form_save", scroll=2)
    time.sleep(1)
    # A sentence for the list, shared from another app, must not open an expense.
    shell(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'Add 2 kg tomatoes and milk to Bazaar list' -n {PKG}/.QuickAddActivity")
    time.sleep(3)
    shot("shared_shopping")
    shell(f"am start -n {PKG}/.AppActivity")
    time.sleep(2)
    hide_keyboard()
    shot("shared_shopping_after")
    if wait_for("Tomatoes", 10) is None:
        print("on screen:", [n.get("text") for n in nodes()][:60], shell("dumpsys activity activities | grep -m3 Resumed"))
        problems.append("the shared sentence did not reach the list")
    home()

    open_tab("budgets")
    tap("#mode_buckets", scroll=22)
    tap("#divide")
    time.sleep(1)
    fill("Groceries", "20000", in_sheet=True)
    shot("fill_buckets")
    tap("#form_save", scroll=8, wait=2)
    time.sleep(1)
    shot("buckets")
    home()
    tap("#add")
    for k in ("2", "5", "000"):
        tap(f"#key_{k}")
    tap("Groceries", exact=False)
    if find("#deduction") is None:
        problems.append("the bucket was not shown before saving")
    shot("bucket_warning")
    tap("#quick_save")
    time.sleep(1)
    shot("bucket_over")

    setting("Savings")
    shot("savings")
    swipe_up(2)
    shot("savings_projection")

    everyday()
    wealth()

    setting("Family budget")
    shot("family_welcome")
    tap("#family_demo", scroll=2)
    time.sleep(3)
    shot("family_owner")
    tap("#family_expense")
    fill("Amount", "15000", in_sheet=True)
    shot("family_expense")
    tap("#form_save", scroll=3)
    time.sleep(2)
    if find("IQD 525,000") is None:
        problems.append("the family expense is not in the total")
    swipe_up(3)
    shot("family_charts")
    tap("#family_members")
    shot("family_members")
    back()
    arabic()


def ask(text):
    """Types a sentence for the assistant and sends it."""
    tap("#copilot_input")
    shell("input text '" + text.replace(" ", "%s") + "'")
    before, still = "", 0
    for _ in range(40):  # letters still arrive on a slow machine
        time.sleep(0.6)
        n = find("#copilot_input")
        now = plain(n.get("text", "")) if n is not None else ""
        if now.strip() == text:
            break
        still = still + 1 if now == before else 0
        before = now
        if still == 4 and now and text.startswith(now):  # adb gave up in the middle of the sentence
            print("typed again from:", now)
            shell("input text '" + text[len(now):].replace(" ", "%s") + "'")
            still = 0
    else:
        problems.append(f"the machine did not type: {text}")
    tap("Send")
    hide_keyboard()
    time.sleep(2.5)


def approve(expected, picture):
    """What was said in plain words is done at once, and the card shows before and after."""
    for text in expected:
        expect(text, f"the card does not show {text}")
    shot(picture)
    expect("Done", "the change was not carried out: " + picture)
    if find("#change_apply") is not None:
        problems.append("a plain order was not carried out by itself: " + picture)


def smart():
    """What was added in 1.6: one tap in the app and on the launcher, notes, an assistant that edits, and the private log."""
    add("1000000", "Salary", income=True)
    tap("#add")
    for k in ("4", "2", "000"):
        tap(f"#key_{k}")
    tap("Transport")
    tap("#note_chip")
    time.sleep(1)
    for _ in range(3):  # letters typed before the field has the focus are lost on a slow machine
        fill("#quick_note", "late%sbus", in_sheet=True)
        if find("late bus", exact=False) is not None:
            break
        for _ in range(12):
            shell("input keyevent 67")
    shot("note_on_the_first_page")
    hide_keyboard()
    tap("#quick_save", scroll=1)
    time.sleep(1.5)
    expect("958,000", "the expense with a note was not saved")

    setting("1-tap shortcuts")
    tap("Add shortcut")
    fill("Name", "Noori%sFood", in_sheet=True)
    fill("Amount", "7000", in_sheet=True)
    shot("shortcut_form")
    tap("#form_save", scroll=3)
    time.sleep(1.5)
    shot("shortcuts")
    home()
    down_to("#shortcut_Noori Food")
    time.sleep(0.4)
    shot("one_tap_message")
    expect("Undo", "no way back after a tap on a shortcut")
    up()
    expect("951,000", "one tap in the app did not save 7,000")

    # The same button on the launcher, with the app closed.
    setting("1-tap shortcuts")
    tap("#pin_widget", scroll=2)
    time.sleep(2)
    shot("pin_widget")
    for name in ("Add to home screen", "Add automatically", "Add to Home screen", "ADD AUTOMATICALLY"):
        if find(name) is not None:
            tap(name)
            break
    else:
        problems.append("the launcher did not offer to add the widget")
        print("on screen:", [n.get("text") for n in nodes() if n.get("text")][:20])
    time.sleep(2)
    shell("input keyevent 3")
    time.sleep(1)
    shell(f"am kill {PKG}")
    tile = None
    for _ in range(4):
        tile = find("Noori Food", exact=False)
        if tile is not None:
            break
        shell("input swipe 900 1200 150 1200 200")
        time.sleep(1.5)
    shot("launcher_widget")
    if tile is None:
        problems.append("the shortcut is not on the launcher")
        print("on screen:", [(n.get("text"), n.get("content-desc")) for n in nodes()][:40])
    else:
        x1, y1, x2, y2 = box(tile)
        shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
        for _ in range(12):
            if find("Saved: Noori Food", exact=False) is not None:
                break
            time.sleep(1)
        shot("launcher_saved")
        expect("Saved: Noori Food", "the widget did not say that it saved")
    shell(f"am start -n {PKG}/.AppActivity")
    time.sleep(2.5)
    home()
    up()
    expect("944,000", "one tap on the launcher did not save 7,000")

    setting("Ask Mizan")
    ask('Change my Noori Food shortcut to 8,000 IQD and add note "lunch meal"')
    approve(["8,000", "lunch meal"], "assistant_shortcut")
    ask('Edit the last Noori Food expense note to "with friends" and move it to Groceries')
    approve(["with friends", "Groceries"], "assistant_entry")
    ask("Raise my Food limit to 18%")
    approve(["180,000"], "assistant_limit")
    shot("assistant_done")
    # The newest card is the lowest one.
    x1, y1, x2, y2 = max((box(n) for n in nodes() if n.get("resource-id", "").endswith("change_undo")), key=lambda b: b[3], default=[0, 0, 0, 0])
    shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
    time.sleep(1.5)
    expect("Taken back", "the change was not taken back")
    ask("bar chart of my spending by category")
    shot("assistant_bars")
    tap("Transport")
    time.sleep(1.5)
    shot("assistant_bar_opened")
    expect("late bus", "a tap on a bar did not open its entries")
    back()
    ask("Burn-down pace of this month")
    shot("assistant_pace")
    ask("find notes about friends")
    shot("assistant_notes")
    expect("with friends", "the assistant did not find the note")
    setting("1-tap shortcuts")
    expect("8,000", "the assistant did not change the shortcut")

    # A crash on purpose. The next start asks, and the log holds nothing private.
    home()
    shell(f"am crash {PKG}")
    time.sleep(2)
    adb("logcat", "-b", "crash", "-c")
    shell(f"am start -W -n {PKG}/.AppActivity")
    time.sleep(3)
    shot("crash_question")
    expect("closed by itself", "nobody asked after the crash")
    # Sending was tried once against the real server. Every build doing it would only fill the list with crashes on purpose.
    tap("No, thanks")
    time.sleep(2)
    setting("Security and privacy")
    down_to("#export_log")
    time.sleep(2)
    shot("export_log")
    back()
    print(adb("root"))
    time.sleep(3)
    log = shell(f"cat /data/data/{PKG}/files/diagnostic_log.json")
    print(log[-3000:])
    if '"crash"' not in log or "shortcut_logged" not in log or "assistant_applied" not in log or "widget_logged" not in log:
        problems.append("the log does not hold what happened")
    for private in ("Noori", "lunch", "friends", "late bus", "7000", "8000", "8,000", "944,000", "944000", "Food", "Groceries"):
        if private in re.sub(r'"at": *\d+', "", log):  # a time can hold any digits
            problems.append(f"the log holds {private}")
    if shell(f"ls /data/data/{PKG}/files | grep pending").strip():
        problems.append("a report still waits although the answer was no")


def tap_named(text):
    """The lowest place with this text: a chip can carry the same word as a title above it."""
    x1, y1, x2, y2 = max((box(n) for n in nodes() if plain(n.get("text", "")) == text), key=lambda b: b[3], default=[0, 0, 0, 0])
    if y2 == 0:
        problems.append(f"not found: {text}")
    shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
    time.sleep(0.6)


def tool(name, tag):
    home()
    tap("#tab_tools")
    time.sleep(0.6)
    up()
    tap("#tool_" + tag, scroll=8, wait=3)
    time.sleep(1.2)


def together():
    """What was added in 1.7: the demo, accounts at the start and on Home, several entries at once, reports, bills with friends, installments."""
    shell(f"pm clear {PKG}")
    shell(f"am start -W -n {PKG}/.AppActivity")
    for _ in range(30):
        if find("#onboarding_demo") is not None:
            break
        time.sleep(1)
    shot("welcome")
    tap("#onboarding_demo")
    for _ in range(40):
        if find("#demo_banner") is not None:
            break
        time.sleep(1)
    expect("Demo: changes are not saved", "the demo did not open")
    shot("demo_home")
    swipe_up()
    shot("demo_accounts")
    tool("Reports", "reports")
    shot("demo_reports")
    for text, name in (("Last 30 days", "30"), ("All time", "all")):
        for sweep in ("150 {y} 950 {y}", "150 {y} 950 {y}", "950 {y} 150 {y}", "950 {y} 150 {y}", "950 {y} 150 {y}", "950 {y} 150 {y}"):
            if find(text) is not None:
                break
            x1, y1, x2, y2 = box(find("#report_spending"))
            shell("input swipe " + sweep.format(y=y2 + 120) + " 200")
            time.sleep(0.6)
        if find(text) is not None:
            tap(text)
            time.sleep(1)
        shot("demo_reports_" + name)
    swipe_up()
    shot("demo_reports_months")
    for _ in range(6):
        if find("#part_Housing") is not None and box(find("#part_Housing"))[3] < 2000:
            break
        swipe_up()
    tap("#part_Housing")
    time.sleep(1)
    shot("demo_reports_parts")
    tap("#sub_Rent", scroll=2)
    time.sleep(1.5)
    shot("demo_records")
    expect("650,000", "the records of the rent are missing")
    fill("#records_search", "zzz")
    expect("Nothing found", "the search in the records did nothing")
    back()
    back()
    tool("Installments and circles", "commitments")
    shot("demo_commitments")
    paid = next((int(m.group(1)) for n in nodes() if (m := re.match(r"(\d+) of 12 paid", plain(n.get("text", ""))))), -1)
    tap("#pay_Phone", scroll=2)
    time.sleep(1.5)
    tap("#form_save")
    time.sleep(1.5)
    expect(f"{paid + 1} of 12 paid", "the installment was not counted")
    tool("My outings", "outings")
    shot("demo_outings")
    home()
    # Everything pretended goes, and the real first start comes with its page for accounts.
    tap("#leave_demo")
    for _ in range(30):
        if find("#onboarding_next") is not None:
            break
        time.sleep(1)
    shot("after_demo")
    for _ in range(12):
        if find("#start_add_account") is not None:
            break
        tap("#onboarding_next")
        time.sleep(1)
    def lift(want):
        """Scrolls in the upper half, because the keyboard covers the lower one."""
        for _ in range(8):
            n = find(want)
            if n is not None and box(n)[3] - box(n)[1] > 60:
                time.sleep(0.4)
                return tap(want)
            shell("input swipe 540 1250 540 700 250")
            time.sleep(0.7)
        return tap(want)

    for i, (kind, amount) in enumerate((("cash", "250000"), ("bank", "1000000"), ("card", "120000"))):
        lift("#start_add_account")
        time.sleep(1.5)
        lift(f"#start_type_{i}_{kind}")
        lift(f"#start_amount_{i}")
        shell(f"input text {amount}")
        time.sleep(0.8)
        shot(f"start_accounts_{i + 1}")
    shot("start_accounts_all")
    first_start()
    home()
    up()
    down = 0
    while find("#accounts_rail") is None and down < 5:
        swipe_up()
        down += 1
    if (rail := find("#accounts_rail")) is not None and box(rail)[3] - box(rail)[1] < 150:  # only its edge looks out from below
        shell("input swipe 540 1500 540 1100 400")
        time.sleep(1)
    shot("home_accounts")
    seen = ""
    for _ in range(7):  # the accounts are one row to swipe through
        seen += " | ".join(plain(n.get("text", "")) for n in nodes())
        if find("#home_deposit") is not None:
            break
        x1, y1, x2, y2 = box(find("#accounts_rail"))
        # Not from the right edge, where the plus button floats.
        shell(f"input swipe 740 {(y1 + y2) // 2} 140 {(y1 + y2) // 2} 300")
        time.sleep(0.8)
    shot("home_accounts_end")
    for text in ("250,000", "1,000,000", "120,000", "1,130,000"):
        if text not in seen:
            problems.append(f"{text} is not among the accounts on Home")
    tap("#home_deposit")
    time.sleep(1)
    tap_named("Bank")
    for k in ("5", "0", "000"):
        tap(f"#key_{k}")
    shot("deposit")
    tap("#quick_save")
    time.sleep(1)
    tap("#offer_later", wait=3) if find("#offer_later") is not None else None
    time.sleep(1)
    tool("Accounts", "accounts")
    expect("1,050,000", "the deposit did not reach the bank account")
    home()

    # One sentence, two entries, one tap.
    tap("#add")
    time.sleep(1)
    tap("#quick_several")
    fill("#sentence", "50000%scoffee%sand%s120000%sgas", in_sheet=True)
    tap("Fill in")
    time.sleep(1.5)
    shot("several")
    expect("2 entries", "the sentence was not divided into two entries")
    tap("#batch_save")
    time.sleep(1.5)
    home()
    tap("#add")
    time.sleep(1)
    for k in ("3", "000"):
        tap(f"#key_{k}")
    tap("#category_box")
    time.sleep(1)
    fill("#category_search", "Beekeeping", in_sheet=True)
    shot("new_category")
    tap("#create_category")
    time.sleep(1.5)
    expect("Beekeeping", "the new category is not chosen")
    tap("Save and add another")
    time.sleep(1.5)
    for k in ("4", "000"):
        tap(f"#key_{k}")
    shot("add_another")
    tap("#quick_save")
    time.sleep(1.5)
    tool("Reports", "reports")
    expect("177,000", "the report does not add up")
    shot("reports")

    tool("My outings", "outings")
    tap("#add_outing")
    time.sleep(1)
    fill("#outing_name", "Dinner", in_sheet=True)
    fill("#outing_person", "Sara", in_sheet=True)
    tap("#outing_add_person")
    tap("#form_save")
    time.sleep(1.5)
    for name, price in (("Kebab", "24000"), ("Salad", "6000")):
        tap("#add_item")
        time.sleep(1)
        fill("#item_name", name, in_sheet=True)
        fill("#item_price", price, in_sheet=True)
        tap("#form_save")
        time.sleep(1.5)
    tap("#eats_0_1", scroll=2)
    tap("#eats_1_all", scroll=2)
    time.sleep(1)
    shot("outing")
    expect("27,000", "the share of the guest is wrong")
    tap("#book_outing", scroll=5)
    time.sleep(1)
    shot("outing_book")
    tap("#form_save", scroll=2)
    time.sleep(1.5)
    shot("outing_booked")
    tool("Installments and circles", "commitments")
    tap("#add_commitment")
    time.sleep(1)
    tap("#preset_own")
    time.sleep(1)
    fill("#plan_name", "Laptop", in_sheet=True)
    fill("#plan_total", "1200000", in_sheet=True)
    shot("installment_form")
    tap("#form_save")
    time.sleep(1.5)
    expect("0 of 12 paid", "the installment plan was not saved")
    shot("commitments")

    # Percentages: a savings goal out of the income, the same share in one tap, a limit in percent, and the calculator.
    home()
    add("1000000", "Salary", income=True)
    tool("Savings", "savings")
    shot("savings_rate")
    tap("#rate_15", scroll=8)
    time.sleep(1.5)
    shot("savings_goal")
    home()
    up()
    plus("savings")
    time.sleep(1.5)
    tap("#save_share_10")
    time.sleep(1)
    expect("10% of income", "the share did not become an amount")
    shot("savings_share")
    tap("#quick_save")
    time.sleep(1.5)
    home()
    up()
    shot("home_colors")
    tool("Calculator", "calculator")
    for k in ("5", "0", "000", "+", "2", "000"):
        tap(f"#key_{k}")
    expect("52,000", "the calculator is wrong")
    shot("calculator")
    tool("Accounts", "accounts")
    tap("#account_order", scroll=6)
    time.sleep(1.5)
    shot("account_order")


def random_taps():
    """Thousands of taps, swipes and keys without any plan, starting from every page in turn. The seed is printed, so a crash can be repeated."""
    add("1500000", "Salary", income=True)
    add("25000", "Groceries")
    add("8000", "Food")
    pages = ["home", "customize", "tools", "budgets", "insights", "accounts", "recurring", "settings", "lists", "family", "planned", "cash", "backup", "export", "review", "account"]
    first = int(time.time()) % 100_000
    events = rounds = 0
    while time.time() - START < 13 * 60:
        page, seed = pages[rounds % len(pages)], first + rounds
        shell(f"am start -n {PKG}/.AppActivity --es route {page}")
        time.sleep(1.5)
        # Other apps stay closed. A process that ends because "Delete everything" was hit is not a crash; those are read from the log.
        out = shell(f"monkey -p {PKG} -s {seed} --throttle 40 --pct-touch 55 --pct-motion 15 --pct-nav 5 --pct-majornav 5 --pct-syskeys 0 --pct-appswitch 5 --pct-anyevent 10 --pct-pinchzoom 5 --pct-trackball 0 --pct-rotation 0 "
                    "--ignore-crashes --ignore-timeouts --ignore-security-exceptions 1000 2>&1 | grep -E 'CRASH|NOT RESPONDING|Events injected|Long Msg' | head -5")
        events += 1000
        rounds += 1
        print(f"{page} seed {seed}: {' '.join(out.split())}", flush=True)
        if PKG in adb("logcat", "-d", "-b", "crash"):
            break
        shell("input keyevent 4; input keyevent 4")
        if find("#onboarding_next") is not None:  # everything was deleted by chance
            print("started over", flush=True)
            first_start()
    shot("random_end")
    print(f"{events} random events in {rounds} rounds")


def picture(name):
    """Puts a photo into the gallery of the phone and returns its address."""
    here = pathlib.Path(__file__).parent / "scan" / name
    if not here.exists():
        here = OUT / name
    shell("mkdir -p /sdcard/Pictures")
    adb("push", str(here), f"/sdcard/Pictures/{name}")
    print(shell(f"content call --uri content://media --method scan_volume --arg external_primary")[:200])
    for _ in range(15):
        row = shell(f"content query --uri content://media/external/images/media --projection _id --where \"_display_name='{name}'\"")
        if (m := re.search(r"_id=(\d+)", row)) is not None:
            return f"content://media/external/images/media/{m.group(1)}"
        time.sleep(1)
    problems.append(f"{name} did not reach the gallery")
    return ""


def wait_for(want, seconds=30, exact=True):
    end = time.time() + seconds
    while time.time() < end:
        if (n := find(want, exact)) is not None:
            return n
        time.sleep(0.5)
    return None


def scan():
    """What was added in 1.9: the document scanner, from a tilted photo to an encrypted page with the entry."""
    def share(address):
        # The permission to read goes with the address of the intent, so the picture stands there as well.
        print(shell(f"am start -W -a android.intent.action.SEND -t image/jpeg -d '{address}' -n {PKG}/.QuickAddActivity --grant-read-uri-permission --eu android.intent.extra.STREAM '{address}'"))
        time.sleep(1.5)
        shot("scan_reading")

    def read():
        wait_for("#scan_page_0", 40)
        for _ in range(60):
            if find("Reading the receipt on this phone…") is None:
                break
            time.sleep(1)
        time.sleep(1)

    # A tilted photo from another app.
    share(picture("page1.jpg"))
    read()
    shot("scan_choice")
    expect("44,750", "the choice does not show the total")
    tap("#receipt_manual", scroll=2)
    time.sleep(1)
    shot("scan_shared")
    expect("44,750", "the items were not added up")
    tap("#scan_edit")
    if wait_for("#scan_result", 25) is None:
        problems.append("the pages did not open for changes")
    time.sleep(1)
    shot("scan_review")
    for f in ("ORIGINAL", "GRAY", "BLACK_WHITE"):
        if find(f"#filter_{f}") is None and (n := find("#filter_ORIGINAL")) is not None:
            x1, y1, x2, y2 = box(n)
            shell(f"input swipe 900 {(y1 + y2) // 2} 250 {(y1 + y2) // 2} 300")
            time.sleep(0.6)
        tap(f"#filter_{f}")
        time.sleep(1.5)
        shot("scan_" + f.lower())
    if find("#filter_ENHANCE") is None and (n := find("#filter_GRAY")) is not None:
        x1, y1, x2, y2 = box(n)
        shell(f"input swipe 250 {(y1 + y2) // 2} 900 {(y1 + y2) // 2} 300")
        time.sleep(0.6)
    tap("#filter_ENHANCE")
    tap("#scan_corners")
    if (n := wait_for("#corner_0", 15)) is not None:
        x1, y1, x2, y2 = box(n)
        x, y = (x1 + x2) // 2, (y1 + y2) // 2
        shell(f"input motionevent DOWN {x} {y}; input motionevent MOVE {x + 30} {y + 30}; input motionevent MOVE {x + 60} {y + 50}")
        time.sleep(0.5)
        shot("scan_corner_held")
        shell(f"input motionevent UP {x + 60} {y + 50}")
        time.sleep(0.5)
        tap("#scan_find")
        time.sleep(1.5)
    shot("scan_corners")
    tap("#scan_look")
    # The second page comes from the gallery. The total stands on it.
    picture("page2.jpg")
    tap("Add from the gallery")
    time.sleep(4)
    shot("scan_gallery")
    photo = wait_for("Photo taken", 15, exact=False)
    if photo is None:
        problems.append("the gallery showed no photo")
    else:
        x1, y1, x2, y2 = box(photo)
        shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
        time.sleep(1.5)
        if find("#page_0") is None:
            tap("Add (", exact=False)
    if wait_for("#page_1", 30) is None:
        problems.append("the second page did not arrive")
    time.sleep(2)
    shot("scan_two_pages")
    tap("#scan_done")
    time.sleep(1)
    read()
    if find("#receipt_manual") is not None:
        tap("#receipt_manual", scroll=2)
    wait_for("#quick_save", 20)
    shot("scan_read")
    expect("57,000", "the total of the two pages was not read")
    if find("Food") is not None or find("Groceries") is not None:
        tap("Groceries")
    tap("#quick_save")
    time.sleep(2)

    # The entry has both pages, also after the app was stopped and started again.
    shell(f"am force-stop {PKG}")
    shell(f"am start -W -n {PKG}/.AppActivity")
    home()
    tap("#tab_transactions")
    time.sleep(1)
    tap("CORNER SHOP", exact=False)
    time.sleep(1)
    for _ in range(6):
        if find("#receipt_0") is not None:
            break
        swipe_up()
    if find("#receipt_1") is None:
        problems.append("the entry does not have both pages after a restart")
    shot("scan_in_details")
    tap("#receipt_0")
    time.sleep(2)
    shot("scan_viewer")
    back()

    # Arabic print with Eastern digits.
    share(picture("arabic.jpg"))
    read()
    shot("scan_arabic")
    expect("45,750", "the total of the Arabic receipt was not read")
    # The third way: kept with a warranty, without a change of any balance, and found again by a word on it.
    tap("#receipt_keep", scroll=2)
    time.sleep(1)
    tap("1 year", scroll=1)
    shot("scan_keep")
    tap("#keep_save", scroll=3)
    time.sleep(2)
    setting("Receipts and warranties")
    time.sleep(1)
    expect("kept only", "the receipt was not kept")
    shot("receipts_vault")
    fill("#receipt_search", "zzzz")
    expect("No receipt has this word on it.", "the search in the receipts did nothing")
    home()

    # The camera button: Google's scanner where the phone has it, and Mizan's own camera otherwise.
    tap("#add")
    time.sleep(1)
    tap("Scan receipt")
    time.sleep(0.6)
    tap("Scan with the camera")
    time.sleep(12)
    shot("scan_google_or_own")
    print("in front:", shell("dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'").strip())
    for _ in range(3):
        if find("#quick_save") is not None:
            break
        back()
        time.sleep(1)
    setting("Security and privacy")
    down_to("#own_scanner")
    time.sleep(0.5)
    shell(f"pm grant {PKG} android.permission.CAMERA")
    home()
    tap("#add")
    time.sleep(1)
    tap("Scan receipt")
    time.sleep(0.6)
    tap("Scan with the camera")
    if wait_for("#scan_shutter", 20) is None:
        problems.append("the app's own camera did not open")
    time.sleep(4)
    shot("scan_own_camera")
    for _ in range(4):  # the camera of a busy machine needs a while, and until then the button rests
        if find("#scan_turn") is None:
            tap("#scan_shutter")
        if wait_for("#scan_turn", 15) is not None:
            break
    else:
        problems.append("the picture of the camera did not arrive")
    time.sleep(2)
    shot("scan_own_result")


def extras():
    """The tools of version 2.2: taking back an old change, the view on a computer, an expense claim and the simple mode."""
    setting("Undo history")
    time.sleep(1.5)
    shot("new_undo")
    if not [n for n in nodes() if (n.get("resource-id") or "").startswith("undo_")]:
        problems.append("the undo history is empty")
    setting("Zakat")
    time.sleep(1.5)
    shot("new_zakat")
    setting("Compare futures")
    time.sleep(1.5)
    shot("new_scenarios")
    setting("Expense claim")
    time.sleep(1.5)
    shot("new_claim")
    tap("All expenses")
    time.sleep(1)
    if find("#claim_make") is not None:
        tap("#claim_make")
        time.sleep(3)
        shot("new_claim_made")
        back()
    setting("On your computer")
    time.sleep(2)
    shot("new_desktop")
    address = next((re.search(r"http://[\d.]+:(\d+)", n.get("text") or "") for n in nodes() if "http://" in (n.get("text") or "")), None)
    if address is None:
        problems.append("the address for the computer is not shown")
    else:
        # The phone asks itself. The page only listens on the address in the Wi-Fi, so a forwarded port does not reach it.
        host = re.search(r"http://([\d.]+):", address.string).group(1)
        page = shell(f"printf 'GET / HTTP/1.1\\r\\nHost: {host}:{address.group(1)}\\r\\nConnection: close\\r\\n\\r\\n' | nc -w 5 {host} {address.group(1)}")
        print("computer page:", len(page), "characters:", page[:60].replace("\r\n", " "))
        if "<title>Mizan" not in page:
            problems.append("the computer cannot open the page")
    home()
    tap("#tab_tools")
    up()
    tap("#open_settings")
    time.sleep(1)
    tap("Simple mode")
    time.sleep(1.5)
    shot("new_simple_message")
    home()
    up()
    shot("new_simple_home")
    open_tab("budgets")
    if find("#open_insights") is not None:
        problems.append("Insights is still there in the simple mode")
    home()
    tap("#tab_tools")
    time.sleep(1)
    up()
    shot("new_simple_tools")
    tap("#open_settings")
    time.sleep(1)
    tap("Simple mode")
    time.sleep(1)
    home()
    open_tab("budgets")
    if find("#open_insights") is None:
        problems.append("Insights did not come back")


def upgrade():
    """What was added in 2.0, page by page."""
    home()
    up()
    shot("up_home")
    tool("Subscriptions", "subscriptions")
    shot("up_subscriptions_empty")
    tap("#preset_netflix", scroll=1)
    time.sleep(1)
    fill("#sub_amount", "13000", in_sheet=True)
    expect("156,000", "the cost in a year is not shown")
    shot("up_subscription_form")
    # This one is confirmed by hand, so that it waits on payday.
    keyboard_down()
    tap("Take each payment out by itself", scroll=8)
    tap("#form_save")
    time.sleep(1.5)
    expect("This costs you", "the subscription was not saved")
    shot("up_subscriptions")
    tap("#pause_Netflix", scroll=3)
    time.sleep(1.5)
    expect("Paused", "the pause did nothing")
    tap("#pause_Netflix", scroll=1)
    time.sleep(1)
    shot("up_renew")
    tap("#renew_free")
    time.sleep(1.5)
    home()
    up()
    if wait_for("#due_strip", 5) is None:
        swipe_up()
    if find("#due_strip") is None:
        problems.append("what is due soon is not on Home")
    shot("up_home_due")
    up()
    for _ in range(4):
        if find("#start_strip") is not None:
            break
        swipe_up()
    else:
        problems.append("the first steps did not fold away")

    tool("Bills and income", "recurring")
    shot("up_bills_presets")
    tap("#preset_rent", scroll=2)
    time.sleep(1)
    fill("Amount", "400000", in_sheet=True)
    tap("#form_save", scroll=2)
    time.sleep(1.5)
    tap("#open_payday", scroll=1)
    time.sleep(1.5)
    fill("#payday_amount", "1500000", in_sheet=True)
    shot("up_payday")
    expect("787,000", "the bills of today are missing in the payday sheet")
    tap("#form_save", scroll=3)
    time.sleep(2)
    home()
    up()
    shot("up_home_after_payday")
    # Salary, a paid bill and savings came in one go, so there is nothing left to begin with.
    if find("#start_strip") is not None:
        problems.append("the first steps are still there though they are done")

    tap("#tab_tools")
    time.sleep(0.8)
    up()
    shot("up_tools")
    tap("#edit_pins")
    time.sleep(1)
    tap("#pinch_vault", scroll=2)
    time.sleep(0.8)
    shot("up_pins")
    back()

    # The vault wants a lock. There is none on this phone, so a PIN has to be made first.
    tool("IDs Vault", "vault")
    shot("up_vault_shut")
    if find("#vault_set_pin") is None:
        problems.append("the vault opened without a lock")
    home()

    tool("Loyalty & gift cards", "cards")
    tap("#add_card")
    time.sleep(1)
    tap("#card_gift")
    fill("#card_name", "Carrefour", in_sheet=True)
    fill("#card_number", "4006381333931", in_sheet=True)
    fill("#card_balance", "50000", in_sheet=True)
    shot("up_gift_form")
    tap("#form_save", scroll=2)
    time.sleep(1.5)
    tap("#card_Carrefour")
    time.sleep(1)
    fill("#gift_spend", "20000", in_sheet=True)
    tap("#gift_take", scroll=1)
    time.sleep(1.5)
    expect("30,000", "the gift card did not get emptier")
    shot("up_gift_card")
    back()
    home()

    # A table of four with everything on the bill.
    tool("My outings", "outings")
    shot("up_outings")
    tap("#add_outing")
    time.sleep(1)
    fill("#outing_name", "Dinner", in_sheet=True)
    for name in ("Sara", "Omar", "Hama"):
        fill("#outing_person", name, in_sheet=True)
        tap("#outing_add_person")
    shot("up_outing_form")
    tap("#form_save")
    time.sleep(1.5)
    for name, price, count in (("Kebab", "12000", "2"), ("Wine", "30000", "1"), ("Salad", "8000", "1")):
        tap("#add_item")
        time.sleep(1)
        fill("#item_name", name, in_sheet=True)
        fill("#item_price", price, in_sheet=True)
        tap("#item_count")
        shell("input keyevent 67")
        shell(f"input text {count}")
        time.sleep(0.5)
        tap("#form_save")
        time.sleep(1.5)
    tap("#extras", scroll=5)
    time.sleep(1)
    fill("#extra_1", "6200", in_sheet=True)
    shot("up_outing_extras")
    tap("#form_save", scroll=2)
    time.sleep(1.5)
    tap("#person_2", scroll=4)
    time.sleep(1)
    tap("#tag_NO_ALCOHOL", scroll=3)
    shot("up_outing_person")
    tap("#form_save", scroll=2)
    time.sleep(1.5)
    up()
    tap("#eats_0_0", scroll=3)
    tap("#eats_0_1", scroll=1)
    tap("#eats_1_DRINKS", scroll=2)
    tap("#eats_2_all", scroll=2)
    time.sleep(1)
    shot("up_outing_items")
    # 24,000 / 2 + 30,000 / 3 + 8,000 / 4 = 24,000, and a tenth of it for the service.
    up()
    expect("26,400", "the share with service is wrong")
    shot("up_outing")
    for _ in range(6):
        if find("#paid_1") is not None:
            break
        swipe_up()
    shot("up_outing_settle")
    tap("#paid_1", scroll=2)
    time.sleep(1.5)
    shot("up_outing_paid")

    # Speaking: this phone may have no speech service, and then the page says so.
    home()
    tap("#tab_tools")
    up()
    tap("#tool_copilot", scroll=12)
    time.sleep(1.5)
    fill("#copilot_input", "how%smuch%sdo%smy%ssubscriptions%scost")
    tap("Send")
    time.sleep(3)
    expect("a year", "the assistant does not know the subscriptions")
    shot("up_assistant")
    tap("#talk", wait=5)
    time.sleep(2)
    shot("up_talk")
    back()
    home()
    tap("#edit_home")
    time.sleep(1)
    for _ in range(12):
        if find("#add_SUBSCRIPTIONS") is not None:
            break
        swipe_up()
    shot("up_edit_home")
    for card in ("SUBSCRIPTIONS", "LOYALTY", "OUTINGS"):
        up()
        tap(f"#add_{card}", scroll=16)
        time.sleep(0.6)
    home()
    swipe_up(3)
    shot("up_home_widgets")
    extras()
    setting("Language and formats")
    tap("العربية")
    time.sleep(2)
    home()
    up()
    shot("up_ar_home")
    tool("", "outings")
    tap("#outing_Dinner")
    time.sleep(1)
    shot("up_ar_outing")
    tool("", "subscriptions")
    shot("up_ar_subscriptions")


def frames(name):
    """How long the frames took since the last reset."""
    out = shell(f"dumpsys gfxinfo {PKG}")
    print("frames", name, " ".join(l.strip() for l in out.splitlines() if re.search(r"Total frames|Janky frames:|50th|90th|95th", l)), flush=True)


def figure(tag):
    """The amount that stands on or inside [tag], whatever its currency sign is."""
    n = find(tag)
    if n is None:
        return None
    texts = [plain(x.get("text", "") or x.get("content-desc", "")) for x in ([n] + list(n.iter()))]
    for t in texts:
        m = re.search(r"\d[\d,]*", t)
        if m:
            return int(m.group(0).replace(",", ""))
    return None


def one_balance():
    """What was fixed first in 2.5: money typed as the balance of an account is there in every place."""
    home()
    up()
    before = figure("#safe_total")
    setting("Accounts")
    tap("#add_account")
    time.sleep(1)
    type_in("#account_title", "Pocket")
    keyboard_down()
    tap("#account_opening", scroll=4)
    shell("input text 250000")
    time.sleep(1)
    keyboard_down()
    shot("one_account_form")
    tap("#form_save", scroll=6)
    time.sleep(2)
    shot("one_accounts")
    expect("250,000", "the new account does not show its balance")
    home()
    up()
    shot("one_home")
    after = figure("#safe_total")
    if before is None or after != before + 250000:
        problems.append(f"Safe to spend does not follow the starting balance: {before} and then {after}")
    if find("until salary on", exact=False) is None and find("salary is due today", exact=False) is None:
        problems.append("the daily figure does not say until when it lasts")
    tap("#tab_insights")
    time.sleep(2)
    shot("one_insights")
    # The ring: one tap says what a slice is, the next one opens its entries.
    for _ in range(6):
        ring = find("#category_ring")
        if ring is not None and 300 < box(ring)[1] and box(ring)[3] < 2050:
            break
        shell("input swipe 540 1500 540 1150 300")
        time.sleep(0.8)
    if ring is None:
        problems.append("the ring of the categories is missing")
    else:
        x1, y1, x2, y2 = box(ring)
        spot = f"{(x1 + x2) // 2 + 40} {y1 + 32}"
        shell(f"input tap {spot}")
        time.sleep(1)
        shot("one_ring_picked")
        if find("#ring_picked") is None:
            problems.append("a tap on a slice does not say what it is")
        shell(f"input tap {spot}")
        time.sleep(1.5)
        shot("one_ring_opened")
        if find("#category_ring") is not None:
            problems.append("the second tap on a slice opened nothing")
        back()
    for tab in ("home", "transactions", "insights", "tools"):
        if find(f"#tab_{tab}") is not None:
            tap(f"#tab_{tab}")
            time.sleep(1)
            if find("#ask_mizan") is None:
                problems.append(f"Ask Mizan is not at the top of {tab}")
    # Hidden tools stay hidden, also after a restart.
    up()
    x1, y1, x2, y2 = box(find("#tool_lists"))
    shell(f"input swipe {(x1 + x2) // 2} {(y1 + y2) // 2} {(x1 + x2) // 2} {(y1 + y2) // 2} 900")
    time.sleep(1)
    tap("Hide")
    time.sleep(1.5)
    shell(f"am force-stop {PKG}")
    shell(f"am start -W -n {PKG}/.AppActivity")
    time.sleep(3)
    tap("#tab_tools", wait=6)
    time.sleep(1)
    up()
    shot("one_tools_hidden")
    if find("#tool_lists") is not None:
        problems.append("a hidden tool came back after a restart")
    tap("#choose_tools", scroll=25)
    time.sleep(1)
    shot("one_choose_tools")
    tap("#show_all_tools")
    time.sleep(1)
    tap("#form_save", scroll=30)
    # Asked for the price of gold, the assistant opens the page with it.
    setting("Ask Mizan")
    ask("how much is gold today")
    time.sleep(2)
    shot("one_gold")
    if find("#gold_first") is None:
        problems.append("the assistant did not open the price of gold")
    back()
    ask("what is the difference between budgets and categories")
    shot("one_difference")
    expect("A category says what the money was for", "the assistant does not know budgets from categories")
    ask("show my subscriptions")
    time.sleep(1.5)
    if find("#copilot_input") is not None:
        problems.append("the assistant did not open the subscriptions")
    home()
    # Both tours, from the question mark of Home.
    up()
    tap("#help")
    time.sleep(1)
    tap("#help_full_tour", scroll=4)
    time.sleep(1)
    shot("one_full_tour")
    tap("#tour_next")
    time.sleep(1)
    tap("#tour_skip")
    time.sleep(1)


def loans():
    """What was added in 2.6: the daily figure, orders in plain words, debts and loans, waiting bills, drafts, currencies, trials and the log of investments."""
    home()
    up()
    shot("loan_home")
    # The sheet behind Safe to spend and the assistant name the same amount.
    n = find("until salary on", exact=False)
    daily = plain(n.get("text", "") or n.get("content-desc", "")) if n is not None else ""
    figure_a_day = re.search(r"[\d,]{3,}", daily)
    setting("Ask Mizan")
    ask("how much can i spend today")
    shot("loan_daily")
    if figure_a_day is None or find(f"{figure_a_day.group(0)} today", exact=False) is None and find(figure_a_day.group(0), exact=False) is None:
        problems.append(f"the assistant and Home name different daily figures: {daily}")
    ask("make me a debt of 900000 IQD and take 100000 monthly for 9 months")
    shot("loan_asked")
    ask("i lent Sara 50000")
    shot("loan_lent_asked")
    setting("Debts")
    shot("loan_debts")
    expect("900,000", "the assistant did not write the debt down")
    tap("#debts_lent")
    time.sleep(1)
    shot("loan_owed_to_me")
    expect("Sara", "the assistant did not write down the money that was lent")
    tap("#repaid_Sara", scroll=3)
    time.sleep(1.5)
    shot("loan_repaid_sheet")
    tap("#form_save", scroll=3)
    time.sleep(2)
    shot("loan_repaid")
    if find("#repaid_Sara") is not None:
        problems.append("Mark repaid did not settle the loan")

    # A form that is left, also when the app is closed, comes back.
    setting("Installments and circles")
    tap("#add_commitment")
    time.sleep(1)
    tap("#preset_own")
    time.sleep(1)
    type_in("#plan_name", "Laptop")
    keyboard_down()
    time.sleep(2)
    shot("loan_installment_form")
    shell(f"am force-stop {PKG}")
    shell(f"am start -W -n {PKG}/.AppActivity")
    time.sleep(4)
    setting("Installments and circles")
    shot("loan_draft")
    if find("#draft_card") is None:
        problems.append("the unfinished installment was lost")
    else:
        tap("#draft_card")
        time.sleep(1)
        expect("Laptop", "the draft came back empty")
        shot("loan_draft_open")
        tap("#clear_draft", scroll=2)
        time.sleep(1)
        if find("Laptop") is not None:
            problems.append("Clear draft kept the text")
        back()

    # A free trial of any length, then paused and only switched on again.
    setting("Subscriptions")
    tap("#preset_netflix", scroll=1)
    time.sleep(1)
    fill("#sub_amount", "13000", in_sheet=True)
    keyboard_down()
    tap("#form_save", scroll=10)
    time.sleep(1.5)
    tap("#pause_Netflix", scroll=3)
    time.sleep(1.5)
    tap("#pause_Netflix", scroll=3)
    time.sleep(1.5)
    shot("loan_reactivate")
    tap("#renew_free", scroll=2)
    time.sleep(1.5)
    shot("loan_reactivated")
    if find("Paused") is not None:
        problems.append("Only reactivate left the subscription paused")

    # What waits stands in Entries, and one tap pays it.
    home()
    tap("#tab_transactions")
    time.sleep(2)
    up()
    shot("loan_pending")
    if find("#pending_card") is None:
        problems.append("nothing that waits is shown in Entries")
    else:
        if find("#pay_now_Netflix") is None and find("#pending_all") is not None:
            tap("#pending_all")
            time.sleep(1)
        tap("#pay_now_Netflix", scroll=4)
        time.sleep(2)
        if find("#form_save") is not None:
            shot("loan_pay_sheet")
            tap("#form_save")
            time.sleep(2)
        shot("loan_paid")
        expect("Netflix", "the payment is not among the entries")

    # Bought, sold and watched.
    setting("Investments")
    tap("#add_asset")
    time.sleep(1.5)
    shot("loan_asset_form")
    fill("#coin_search", "btc", in_sheet=True)
    keyboard_down()
    tap("#asset_quantity", scroll=4)
    shell("input text 0.5")
    keyboard_down()
    tap("#form_save", scroll=8)
    time.sleep(5)
    up()
    shot("loan_portfolio")
    swipe_up()
    shot("loan_portfolio_2")
    swipe_up()
    shot("loan_portfolio_3")
    if find("#watchlist") is None:
        problems.append("the list of watched prices is missing")


def control():
    """What was added in 2.4: the first look, the new Home, the bar of one's own, ready categories, and an assistant that does it all."""
    import cv2
    home()
    up()
    shot("ctl_home_new")
    picture = cv2.imread(str(OUT / "ctl_home_new.png"))
    if picture[picture.shape[0] // 2, 4].max() > 0:
        problems.append("the first look is not pure black")
    add("1500000", "Salary", income=True)
    for amount, category in (("85000", "Groceries"), ("12500", "Food > Coffee"), ("40000", "Vehicle > Fuel")):
        add(amount, category)
    home()
    up()
    shot("ctl_home_hint")
    if find("Got it") is not None:
        tap("Got it")
        time.sleep(1)
    up()
    shot("ctl_home")
    order = ["accounts_rail", "safe_total", "home_insights", "pill_income", "pill_remaining"]
    if order_of(*order) != order:
        problems.append(f"Home is in another order: {order_of(*order)}")
    a, b = box(find("#home_insights")), box(find("#home_reports"))
    if abs((a[2] - a[0]) - (b[2] - b[0])) > 1 or (a[1], a[3]) != (b[1], b[3]):
        problems.append("Insights and Reports are not alike")
    recent = find("Recent")
    if recent is None:
        swipe_up()
        recent = find("Recent")
    if recent is None:
        problems.append("the entries are not under what remains")
    shot("ctl_home_entries")
    up()
    tap("#home_reports")
    time.sleep(1.5)
    shot("ctl_reports")
    back()
    tap("#home_insights")
    time.sleep(1.5)
    back()
    tap("#safe_total")
    time.sleep(1)
    expect("Money you have now", "the calculation did not open")
    shot("ctl_safe_sheet")
    back()

    # The form, the list of categories and the page to choose what one sees.
    tap("#add")
    time.sleep(1)
    for k in ("7", "000"):
        tap(f"#key_{k}")
    shot("ctl_add_expense")
    tap("#category_box", scroll=1)
    time.sleep(1)
    shot("ctl_category_list")
    for _ in range(14):
        n = find("#hide_categories")
        if n is not None and box(n)[3] - box(n)[1] > 40:
            break
        swipe_up()
    tap("#hide_categories")
    time.sleep(1.5)
    expect("chosen", "it does not say how many are chosen")
    shot("ctl_choose_seen")
    back()
    back()
    back()

    # Ready categories: untick, go back, be asked, save.
    home()
    tap("#tab_tools")
    time.sleep(1)
    tap("#tool_categories", scroll=8)
    time.sleep(1.5)
    for _ in range(25):
        if find("Ready categories") is not None:
            break
        swipe_up()
    tap("Ready categories")
    time.sleep(1.5)
    expect("Save 30 categories", "not all ready categories are ticked from the start")
    shot("ctl_ready")
    tap("#take_Food", scroll=2)
    time.sleep(0.6)
    expect("Save 29 categories", "the button does not count")
    back()
    time.sleep(1)
    shot("ctl_ready_unsaved")
    if find("#unsaved_save") is None:
        problems.append("going back did not ask")
    tap("#unsaved_save")
    time.sleep(1.5)
    tap("Ready categories", scroll=20)
    time.sleep(1.5)
    expect("Save 29 categories", "the choice was not kept")
    tap("#add_all_ready", scroll=1)
    time.sleep(1.5)
    expect("Save 30 categories", "not everything came back")
    shot("ctl_ready_saved")
    tap("#save_ready")
    time.sleep(1)

    # The cash check against the balance of the wallet: 1,500,000 - 137,500 = 1,362,500.
    setting("Cash check")
    expect("1,362,500", "the expected balance is not that of the account")
    count(1370000)
    hide_keyboard()
    expect("7,500 more than expected", "the difference is wrong")
    shot("ctl_cash_more")
    tap("#cash_done", scroll=1)
    time.sleep(1.5)
    setting("Cash check")
    count(1370000)
    hide_keyboard()
    expect("Matches expected balance", "the correction did not reach the balance")
    shot("ctl_cash_matches")

    # The bar: held, changed, reset.
    home()
    x1, y1, x2, y2 = box(find("#tab_insights"))
    shell(f"input swipe {(x1 + x2) // 2} {(y1 + y2) // 2} {(x1 + x2) // 2} {(y1 + y2) // 2} 900")
    time.sleep(1.5)
    shot("ctl_bar_edit")
    if find("#slot_2") is None:
        problems.append("holding the bar did not open its page")
    tap("#slot_2")
    tap("#bar_budgets", scroll=8)
    time.sleep(1)
    back()
    home()
    time.sleep(1)
    check_bar(("home", "transactions", "budgets", "tools"))
    tap("#tab_budgets")
    time.sleep(1.5)
    shot("ctl_bar_limits")
    if find("#tab_budgets") is None:
        problems.append("the bar is gone on a tool that stands on it")

    # The assistant, in the words of the owner.
    setting("Ask Mizan")
    ask("hide Groceries")
    ask("add all categories")
    expect("Done", "all categories were not added")
    shot("ctl_ai_categories")
    ask("add 7,000 IQD expense")
    expect("Done", "the expense was not added")
    shot("ctl_ai_expense")
    ask("put Reports on the bottom toolbar")
    expect("Done", "the bar was not changed")
    shot("ctl_ai_bar")
    ask("Move Accounts to the bottom of Home")
    expect("Done", "Home was not changed")
    ask("Change my theme to Aurora Borealis")
    expect("Done", "the theme was not changed")
    shot("ctl_ai_theme")
    back()
    home()
    up()
    shot("ctl_home_aurora")
    if find("#tab_reports") is None:
        problems.append("Reports is not on the bar")
    if find("#accounts_rail") is not None and order_of("accounts_rail", "safe_total")[:1] == ["accounts_rail"]:
        problems.append("Accounts did not move")
    expect("1,363,000", "the entry of the assistant is not in the figures")
    # Every dark theme that used to be gray, on the sheets that showed it most.
    setting("Ask Mizan")
    ask("switch to the emerald obsidian theme")
    back()
    home()
    up()
    shot("ctl_home_slate")
    tap("#safe_total")
    time.sleep(1)
    shot("ctl_safe_slate")
    back()
    tap("#add")
    time.sleep(1)
    shot("ctl_add_slate")
    back()
    # Arabic, with everything from right to left.
    setting("Language and formats")
    tap("العربية")
    time.sleep(2)
    home()
    up()
    shot("ctl_ar_home")
    check_bar(tuple(t for t in ("home", "transactions", "insights", "reports", "tools") if find(f"#tab_{t}") is not None))


def looks():
    """Themes: put on, made, sent as a code, and everything else that can be changed about the look."""
    add("1500000", "Salary", income=True)
    add("25000", "Groceries")
    setting("Appearance")
    time.sleep(1)
    shot("looks_appearance")
    shell(f"dumpsys gfxinfo {PKG} reset")
    swipe_up(5)
    frames("appearance page")
    shot("looks_appearance_end")

    def wear(group, tag, name):
        setting("Appearance")
        tap("All themes")
        time.sleep(1)
        up()
        for _ in range(8):
            if (row := find(f"#themes_{group}")) is not None and box(row)[3] < 2150:
                break
            shell("input swipe 540 1500 540 900 300")
            time.sleep(0.7)
        for _ in range(8):
            if (n := find(f"#theme_{tag}")) is not None and box(n)[2] - box(n)[0] > 250:
                break
            y = sum(box(find(f"#themes_{group}"))[1::2]) // 2
            shell(f"input swipe 900 {y} 330 {y} 300")
            time.sleep(0.7)
        tap(f"#theme_{tag}")
        time.sleep(1.2)
        if name == "gallery":
            return
        shot("looks_gallery_" + tag) if tag in ("aurora_borealis", "hyper_emerald_pulse") else None
        home()
        up()
        shell(f"dumpsys gfxinfo {PKG} reset")
        shot("looks_home_" + tag)
        swipe_up(2)
        frames("home in " + tag)

    for group, tag in (("CLASSIC", "emerald_obsidian"), ("GRADIENT", "aurora_borealis"), ("GRADIENT", "velvet_sunset"), ("GRADIENT", "solar_horizon"), ("AMOLED", "hyper_emerald_pulse"), ("AMOLED", "liquid_titanium_gold"), ("LUXURY", "british_racing_green"), ("VIBRANT", "lavender_mist")):
        wear(group, tag, tag)
    import cv2
    black = cv2.imread(str(OUT / "looks_home_hyper_emerald_pulse.png"))
    if black[900, 4].max() > 0:
        problems.append("an AMOLED theme does not switch the pixels off")

    # A theme of one's own.
    setting("Appearance")
    tap("Create your own theme", scroll=3)
    time.sleep(1.5)
    shot("looks_studio")

    def low(want, times=8):
        for _ in range(times):
            if (n := find(want)) is not None and box(n)[3] < 2050:
                return tap(want)
            shell("input swipe 540 1900 540 1450 250")
            time.sleep(0.7)
        return tap(want)

    low("#field_bg")
    time.sleep(1)
    n = box(find("#color_wheel"))
    shell(f"input tap {n[0] + (n[2] - n[0]) // 5} {(n[1] + n[3]) // 2}")
    time.sleep(0.8)
    shot("looks_picker")
    shell(f"dumpsys gfxinfo {PKG} reset")
    x1, y1, x2, y2 = box(find("#color_light"))
    shell(f"input swipe {x1 + 60} {(y1 + y2) // 2} {x1 + (x2 - x1) // 8} {(y1 + y2) // 2} 900")
    frames("color slider")
    tap("#form_save")
    time.sleep(1)
    shot("looks_studio_changed")
    if find("#fix_contrast") is not None:
        tap("#fix_contrast")
        time.sleep(1)
    tap("#theme_undo")
    time.sleep(0.6)
    tap("#theme_redo")
    tap("#save_theme")
    time.sleep(1)
    fill("#theme_name", "Mine", in_sheet=True)
    tap("#form_save")
    time.sleep(2)
    home()
    up()
    shot("looks_home_own")
    setting("Appearance")
    tap("All themes")
    time.sleep(1)
    expect("Mine", "the own theme is not used")
    tap("#customize_theme")
    time.sleep(1.5)
    tap("#copy_code")
    time.sleep(1)
    back()
    time.sleep(1)
    tap("#import_theme")
    time.sleep(1.5)
    shot("looks_import")
    tap("#form_save", scroll=2)
    time.sleep(1.5)
    shot("looks_imported")

    # The other switches, seen on Home.
    setting("Appearance")
    for near, text in (("As in the theme", "Raised"), ("Inter", "Plus Jakarta Sans"), ("Standard", "Extra large"), ("Solid", "Floating"), ("Filled", "Outlined")):
        up()
        for _ in range(12):
            if (n := find(near)) is not None and box(n)[3] < 2100:
                break
            shell("input swipe 540 1500 540 1100 250")
            time.sleep(0.6)
        for _ in range(5):  # some choices wait at the side
            if (n := find(text)) is not None and box(n)[2] < 1060:
                break
            row = next((f for f in map(find, (near, "Hairline", text)) if f is not None), None)
            if row is None:
                break
            y = sum(box(row)[1::2]) // 2
            shell(f"input swipe 900 {y} 350 {y} 300")
            time.sleep(0.6)
        tap(text)
        time.sleep(0.8)
    home()
    up()
    shot("looks_home_floating")
    # An account in two colours.
    tool("Accounts", "accounts")
    tap("Cash")
    time.sleep(1)
    tap("#edit_account")
    time.sleep(1)
    tap("More options", scroll=2)
    tap("#style_section", scroll=4)
    time.sleep(1)
    tap("Two colors", scroll=3)
    time.sleep(1)
    tap("Metal", scroll=3)
    time.sleep(1)
    shot("looks_account_style")
    back()
    home()
    up()
    swipe_up()
    shot("looks_home_account")
    # Another icon. The app must still start from the launcher afterwards.
    setting("Appearance")
    tap("#icon_AURORA", scroll=12)
    time.sleep(3)
    shell("input keyevent 3")
    time.sleep(2)
    print(shell(f"cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER {PKG}"))
    shell(f"monkey -p {PKG} -c android.intent.category.LAUNCHER 1")
    time.sleep(3)
    if PKG not in shell("dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'"):
        problems.append("the app does not start from its new icon")
    setting("Appearance")
    tap("#icon_EMERALD", scroll=12)
    time.sleep(2)


def apart():
    """Hidden categories, two families, no grey in the AMOLED themes, the boxes of the month, and a report without a connection."""
    add("1500000", "Salary", income=True)
    add("85000", "Groceries")

    # A category goes with everything in it, and comes back with everything in it.
    setting("Categories")
    time.sleep(1)
    down_to("#open_Food")
    time.sleep(1)
    down_to("#hide_Food")
    time.sleep(1.5)
    for _ in range(16):
        if (n := find("#open_hidden_Food")) is not None and box(n)[3] < 1900:
            break
        shell("input swipe 540 1700 540 1100 250")
        time.sleep(0.6)
    tap("#open_hidden_Food")
    time.sleep(1)
    shot("apart_hidden_open")
    if find("#choose_hidden_Coffee", exact=False) is None and find("Coffee", exact=False) is None:
        problems.append("the hidden subcategories are not under their category")
    tap("#unhide_Food", scroll=3)
    time.sleep(1.5)
    down_to("#open_Food")
    time.sleep(1)
    shot("apart_hidden_back")
    if find("#unhide_Food") is not None or find("8 subcategories") is None and find("#hide_Food") is None:
        problems.append("Food did not come back")

    # Two families of the same person.
    setting("Family budget")
    time.sleep(1)
    tap("#family_create")
    time.sleep(1)
    tap("#family_me")
    shell("input text 'Ali'")
    time.sleep(0.8)
    tap("#form_save", scroll=2)
    if wait_for("#invite_qr", 40) is None:
        problems.append("no code after the first family")
    back()
    time.sleep(1)
    up()
    shot("apart_family_one")
    tap("#family_switcher")
    time.sleep(1)
    shot("apart_switcher_one")
    tap("#family_add")
    time.sleep(1)
    tap("#family_name")
    shell("input keycombination 113 29; input keyevent 67; input text 'Parents'")
    time.sleep(0.8)
    tap("#family_me", scroll=2)
    shell("input text 'Ali'")
    hide_keyboard()
    tap("#family_icon_heart", scroll=2)
    time.sleep(0.5)
    shot("apart_family_create")
    tap("#form_save", scroll=3)
    if wait_for("#invite_qr", 40) is None:
        problems.append("no code after the second family")
    back()
    time.sleep(1)
    up()
    expect("Parents", "the new family is not open")
    shot("apart_family_two")
    tap("#family_switcher")
    time.sleep(1)
    shot("apart_switcher_two")
    others = [n.get("resource-id", "") for n in nodes() if "family_open_" in n.get("resource-id", "")]
    if len(others) != 2:
        problems.append(f"not two families: {others}")
    tap("#" + next((o.split("/")[-1] for o in others if "Parents" not in o), "family_open_"))
    time.sleep(1.5)
    if find("Parents") is not None:
        problems.append("the switch did not change the family")
    shot("apart_family_back")
    for i in range(2):  # both go again, also on the server
        tap("#family_members", scroll=1)
        time.sleep(1)
        tap("Delete the family", scroll=8)
        time.sleep(1)
        shot("apart_family_delete") if i == 0 else None
        tap("Delete for everybody")
        time.sleep(5)
        setting("Family budget")
        time.sleep(1)

    # Black stays black, and nothing on top of it is grey.
    import cv2

    def gray(name):
        """The share of the picture that is flat dark grey: no black, no colour, and too dark for a text."""
        img = cv2.imread(str(OUT / f"{name}.png"))[140:2300].astype("int16")
        top, low = img.max(axis=2), img.min(axis=2)
        return float(((top > 24) & (top < 90) & (top - low < 8)).mean())

    def wear(group, tag):
        setting("Appearance")
        tap("All themes")
        time.sleep(1)
        up()
        for _ in range(8):
            if (row := find(f"#themes_{group}")) is not None and box(row)[3] < 2150:
                break
            shell("input swipe 540 1500 540 900 300")
            time.sleep(0.7)
        for _ in range(8):
            if (n := find(f"#theme_{tag}")) is not None and box(n)[2] - box(n)[0] > 250:
                break
            y = sum(box(find(f"#themes_{group}"))[1::2]) // 2
            shell(f"input swipe 900 {y} 330 {y} 300")
            time.sleep(0.7)
        tap(f"#theme_{tag}")
        time.sleep(1.2)

    for group, tag in (("AMOLED", "hyper_emerald_pulse"), ("AMOLED", "liquid_titanium_gold"), ("GRADIENT", "aurora_borealis"), ("CLASSIC", "alabaster_light")):
        wear(group, tag)
        home()
        up()
        for _ in range(6):
            if (n := find("#pill_income")) is None or box(n)[3] > 2000:
                shell("input swipe 540 1500 540 1100 300")
                time.sleep(0.6)
        shot("apart_home_" + tag)
        if group != "AMOLED":
            continue
        tap("#add")
        time.sleep(1.5)
        shot("apart_add_" + tag)
        back()
        home()
        tap("#tab_insights")
        time.sleep(1.5)
        shot("apart_insights_" + tag)
        for name in ("apart_add_" + tag, "apart_insights_" + tag):
            share = gray(name)
            print(f"grey in {name}: {share:.4f}")
            if share > 0.03:
                problems.append(f"{name} has grey panels: {share:.3f}")

    # A report without a connection waits. The data is deleted before the connection returns, so nothing reaches the real list.
    wear("AMOLED", "hyper_emerald_pulse")
    shell("svc wifi disable; svc data disable; cmd connectivity airplane-mode enable")
    time.sleep(3)
    setting("Report a bug")
    time.sleep(1)
    shot("apart_report")
    expect("are sent to the developer", "the note about reports is missing")
    tap("#report_text")
    shell("input text 'The%stotal%sis%swrong'")
    hide_keyboard()
    time.sleep(0.6)
    tap("#report_math")
    tap("#report_details", scroll=3)
    time.sleep(0.6)
    shot("apart_report_filled")
    tap("#report_send", scroll=5)
    time.sleep(3)
    up()
    shot("apart_report_waiting")
    if find("#report_waiting") is None:
        problems.append("the report does not wait for a connection")
    tap("#report_copy", scroll=5)
    home()
    tap("#help")
    time.sleep(1)
    shot("apart_help")
    if find("#help_report") is None:
        swipe_up()
    if find("#help_report") is None:
        problems.append("no way to a report from the help")
    back()
    setting("Security and privacy")
    down_to("#export_log")
    time.sleep(1.5)
    shot("apart_privacy")
    back()
    shell(f"pm clear {PKG}")
    shell("cmd connectivity airplane-mode disable; svc wifi enable; svc data enable")


def figures():
    """1,100,000 came in, 200,000 was put aside, 667,000 was spent: every page says 200,000 saved and 233,000 left, and a dollar plan is paid in dinars."""
    add("1100000", "Salary", income=True)
    add("300000", "Groceries")
    add("267000", "Food")
    add("100000", "Debt payments > Bank loan")
    add("200000", "Savings")

    def see(*texts):
        for x in texts:
            expect(x, f"{x} is missing")
        if find("433,000", exact=False) is not None:
            problems.append("433,000 is called something")

    home()
    tap("#tab_insights")
    time.sleep(1.5)
    shot("figures_insights")
    for want, name in (("Where the money went", "figures_sankey"), ("#needs_card", "figures_needs"), ("#needs_left", "figures_needs_all")):
        for _ in range(10):
            if (n := find(want)) is not None and box(n)[1] < (700 if name != "figures_needs_all" else 1900):
                break
            shell("input swipe 540 1500 540 1000 300")
            time.sleep(0.6)
        shot(name)
    see("200,000", "233,000")
    tool("Savings", "savings")
    shot("figures_savings")
    see("200,000")
    if find("No savings", exact=False) is not None:
        problems.append("the savings page knows nothing of the savings")

    tool("Ask Mizan", "copilot")
    for i, q in enumerate(("How much are my savings and debts", "hw mch svngs n dbts i got", "Chart of savings and debt")):
        ask(q)
        time.sleep(1.5)
        shot(f"figures_ask_{i}")
        see("You saved", "You paid back")
    for kind in ("RING", "TABLE"):
        tap(f"#chart_as_{kind}")
        time.sleep(1)
        shot("figures_ask_" + kind.lower())
    see("200,000", "100,000")
    ask("chart of savings and debt per month")
    shot("figures_ask_months")
    ask("sankey of this month")
    shot("figures_ask_sankey")
    ask("add 5000 for taxi and show my balance")
    time.sleep(1.5)
    shot("figures_ask_mixed")
    expect("228,000", "the balance does not know the taxi that was just added")

    # A phone for 1,200 dollars, a part of it paid in dinars at a rate of its own.
    ask("add an installment Phone $1200 in 12 months")
    time.sleep(1.5)
    shot("figures_plan")
    if find("#change_apply") is not None:
        tap("#change_apply")
        time.sleep(1.5)
    tool("Installments and circles", "commitments")
    shot("figures_commitments")
    tap("#pay_Phone", scroll=3)
    time.sleep(2)
    shot("figures_pay_live")
    tap("#pay_rate")
    time.sleep(0.5)
    shell("input keycombination 113 29; input keyevent 67; input text '1500'")
    time.sleep(1)
    keyboard_down()
    see("150,000", "rate 1,500")
    shot("figures_pay")
    tap("#form_save")
    time.sleep(2)
    expect("1,100.00", "the plan did not go down by a hundred dollars")
    shot("figures_paid")
    tap("Phone")
    time.sleep(1.5)
    for _ in range(8):
        if find("#part_payment") is not None:
            break
        shell("input swipe 540 1500 540 800 300")
        time.sleep(0.6)
    shot("figures_payments")
    see("150,000", "100.00")


def read_code(name, kind="family"):
    """Takes a picture of the screen and reads the QR code in it the way another phone would."""
    import cv2
    import zxingcpp  # the family of readers that phones use; the one of OpenCV fails at dense codes

    shot(name)
    text = next((r.text for r in zxingcpp.read_barcodes(cv2.imread(str(OUT / f"{name}.png")))), "")
    if not text.startswith(f"mizan://{kind}/join?v=1&"):
        problems.append(f"the code in {name} cannot be read")
    return text


def person(user):
    """Brings the app of the other person to the front, on the page where it was."""
    global USER
    USER = user
    shell(f"am start --user {user} -n {PKG}/.AppActivity")
    time.sleep(1.5)


def arrives(text, seconds=20):
    """Waits for [text] without touching the screen."""
    began = time.time()
    if wait_for(text, seconds, exact=False) is None:
        problems.append(f"'{text}' did not arrive by itself")
        shot("missing_" + re.sub(r"\W+", "_", text))
        return
    print(f"'{text}' arrived after {time.time() - began:.1f} s", flush=True)


def spend(amount):
    tap("#family_expense", scroll=2)
    fill("Amount", amount, in_sheet=True)
    tap("#form_save", scroll=3)
    time.sleep(1)


def family():
    """Two people, each with an app and data of their own, and the real server between them. No file changes hands."""
    global USER
    made = shell("pm create-user --profileOf 0 --managed Family")
    print(made)
    wife = int(re.search(r"id (\d+)", made).group(1))
    print(shell(f"am start-user -w {wife}"), shell(f"pm install-existing --user {wife} {PKG}"))
    USER = wife
    begin()
    try:
        setting("Family budget")
        time.sleep(1)
        shot("family_welcome")
        tap("#family_create")
        time.sleep(1)
        tap("#family_me")
        shell("input text 'Sara'")
        time.sleep(0.8)
        shot("family_create")
        tap("#form_save", scroll=2)
        if wait_for("#invite_qr", 40) is None:
            problems.append("no code after the family was created")
        time.sleep(1)
        link = read_code("family_qr_light")
        shell("cmd uimode night yes")
        time.sleep(4)
        if find("#invite_qr") is None:
            problems.append("the code is gone after the theme changed")
        if read_code("family_qr_dark") != link:
            problems.append("the code changed with the theme")

        # The other phone has no right to the camera, so the picture of the code comes from the gallery.
        person(0)
        setting("Appearance")
        tap("OLED", scroll=3)
        time.sleep(1.5)
        picture("family_qr_dark.png")
        setting("Family budget")
        time.sleep(1)
        shot("family_welcome_oled")
        tap("#family_scan", scroll=2)
        time.sleep(2)
        shot("family_camera_question")
        for word in ("Don’t allow", "Don't allow", "#permission_deny_button"):
            if find(word) is not None:
                tap(word)
                break
        time.sleep(1.5)
        shot("family_no_camera")
        tap("Scan from gallery")
        photo = wait_for("Photo taken", 20, exact=False)
        if photo is None:
            problems.append("the gallery showed no photo")
        else:
            x1, y1, x2, y2 = box(photo)
            shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
        if wait_for("#join_name", 20) is None:
            problems.append("the code from the gallery was not read")
        tap("#join_name")
        shell("input text 'Ali'")
        time.sleep(0.8)
        shot("family_join")
        tap("#form_save")
        arrives("In the family pot", 40)
        arrives("Synced just now")
        shot("family_joined_oled")

        # The one who invited sees it on the open page.
        person(wife)
        arrives("Ali has joined")
        shot("family_has_joined")
        tap("Done")
        time.sleep(1)
        spend("12500")
        arrives("Synced just now")
        shot("family_first_expense")
        person(0)
        arrives("12,500")
        shot("family_arrived_oled")

        # Without a connection everything goes on, and nobody has to think of it afterwards.
        shell("cmd connectivity airplane-mode enable")
        time.sleep(3)
        spend("7000")
        arrives("19,500")
        arrives("Offline, changes queued: 1")
        shot("family_offline")
        shell("cmd connectivity airplane-mode disable")
        arrives("Synced just now", 60)
        person(wife)
        arrives("19,500")
        shot("family_after_offline")

        # Leaving, and coming back with a pasted code. A code that was used says so.
        person(0)
        shell(f"am start --user 0 -a android.intent.action.VIEW -d '{link}'")
        time.sleep(2)
        shot("family_link_while_in")
        setting("Family budget")
        time.sleep(1)
        tap("#family_members")
        time.sleep(1)
        shot("family_members")
        tap("Leave the family", scroll=3)
        time.sleep(1)
        tap("#confirm" if find("#confirm") is not None else "Leave")
        if wait_for("#paste_invite", 30) is None:
            problems.append("leaving did not work")
            home()
            setting("Family budget")
        shell(f"am start --user 0 -a android.intent.action.VIEW -d '{link}'")
        if wait_for("#join_name", 15) is None:
            problems.append("the tapped link did not open the page")
        else:
            tap("#join_name")
            shell("input text 'Ali'")
            time.sleep(0.8)
            tap("#form_save")
            arrives("used already")
            shot("family_used_code")
            back()
            back()
        person(wife)
        time.sleep(2)
        tap("#family_invite")
        if wait_for("#invite_qr", 30) is None:
            problems.append("no second code")
        time.sleep(1)
        shot("family_second_code")
        tap("#invite_copy", scroll=1)
        time.sleep(10)  # Android shows what was copied in a corner for a while, right above the tabs
        person(0)
        setting("Family budget")
        time.sleep(1)
        tap("#paste_invite", scroll=2)
        time.sleep(1.5)
        shot("family_pasted")
        if find("#join_name") is None:
            problems.append("the pasted code was not taken")
        else:
            tap("#join_name")
            shell("input text 'Ali'")
            time.sleep(0.8)
            tap("#form_save")
            arrives("19,500", 40)

        # The own camera of the page, now that it is allowed.
        person(wife)
        arrives("Ali has joined")

        # A bill that both of them fill in at the same time, each on their own phone.
        tool("My outings", "outings")
        tap("#add_outing")
        time.sleep(1)
        fill("#outing_name", "Dinner", in_sheet=True)
        fill("#outing_person", "Ali", in_sheet=True)
        tap("#outing_add_person")
        tap("#form_save")
        time.sleep(1.5)
        for name, price in (("Kebab", "24000"), ("Salad", "6000")):
            tap("#add_item")
            time.sleep(1)
            fill("#item_name", name, in_sheet=True)
            fill("#item_price", price, in_sheet=True)
            tap("#form_save")
            time.sleep(1.5)
        up()
        tap("#invite_outing")
        if wait_for("#invite_qr", 40) is None:
            problems.append("no code for the shared bill")
        time.sleep(1)
        fill("#invite_me", "Sara", in_sheet=True)
        tap("#invite_me_save")
        time.sleep(1)
        shell("input keyevent 111") if "mInputShown=true" in shell("dumpsys input_method") else None
        time.sleep(3)
        if find("#invite_qr") is None:
            tap("#invite_outing")
            wait_for("#invite_qr", 30)
        bill = read_code("share_qr", "share")
        back()
        person(0)
        shell(f"am start --user 0 -a android.intent.action.VIEW -d '{bill}'")
        if wait_for("#seat_Ali", 40) is None:
            problems.append("the shared bill did not open for the other one")
        shot("share_who_are_you")
        if find("#seat_Me") is not None:
            problems.append("the owner is called Me on the other phone")
        tap("#seat_Ali")
        arrives("Kebab", 20)
        tap("#eats_0_0", scroll=3)
        time.sleep(2)
        shot("share_guest")
        person(wife)
        arrives("Everybody sees this live", 20)
        swipe_up()
        time.sleep(4)
        shot("share_owner")
        up()
        expect("30,000", "the total of the shared bill is wrong")
        tap("#invite_outing")
        time.sleep(2)
        tap("Stop sharing for everybody", scroll=2)
        time.sleep(1)
        tap("Stop sharing")
        time.sleep(4)
    finally:
        # Nothing of this stays on the server: the owner deletes the family, and the other phone says so.
        shell("cmd connectivity airplane-mode disable")
        person(wife)
        setting("Family budget")
        time.sleep(1)
        tap("#family_members")
        time.sleep(1)
        tap("Delete the family", scroll=3)
        time.sleep(1)
        shot("family_delete")
        tap("Delete for everybody")
        if wait_for("#family_create", 30) is None:
            problems.append("the family was not deleted")
        shell(f"pm grant --user {wife} {PKG} android.permission.CAMERA")
        tap("#family_scan", scroll=2)
        time.sleep(5)
        shot("family_camera")
        person(0)
        setting("Family budget")
        arrives("closed by its owner")
        shot("family_closed")
        shell("cmd uimode night no")


class Server:
    """The account server the app was built with. A person of its own, who is removed again at the end."""

    def __init__(self):
        text = pathlib.Path("app/build.gradle.kts").read_text()
        self.url = os.environ.get("MIZAN_ACCOUNT_URL") or re.search(r'"MIZAN_ACCOUNT_URL", "([^"]+)"', text).group(1)
        self.key = os.environ.get("MIZAN_ACCOUNT_KEY") or re.search(r'"MIZAN_ACCOUNT_KEY", "([^"]+)"', text).group(1)
        self.email, self.password = f"tour-{int(time.time())}@example.com", "correct-horse"
        # The same as AccountKeys in the app.
        salt = hashlib.sha256(f"mizan-account:{self.email}".encode()).digest()[:16]
        master = hashlib.pbkdf2_hmac("sha256", self.password.encode(), salt, 600_000)
        self.secret = base64.urlsafe_b64encode(hmac.new(master, b"login", "sha256").digest()).decode().rstrip("=")
        session = json.loads(self.ask("POST", "/auth/v1/signup", {"email": self.email, "password": self.secret}))
        self.token, self.user = session["access_token"], session["user"]["id"]

    def ask(self, method, path, body=None):
        raw = isinstance(body, bytes)
        head = {"apikey": self.key, "Content-Type": "application/octet-stream" if raw else "application/json"}
        if hasattr(self, "token"):
            head["Authorization"] = "Bearer " + self.token
        r = urllib.request.Request(self.url + path, method=method, headers=head, data=body if raw or body is None else json.dumps(body).encode())
        return urllib.request.urlopen(r, timeout=30).read()

    def files(self, folder=""):
        found = json.loads(self.ask("POST", "/storage/v1/object/list/backups", {"prefix": self.user + folder, "limit": 100}))
        return sorted(x["name"] for x in found if x.get("id"))

    def leave(self):
        try:
            for folder in ("", "/keys", "/old", "/photos"):
                names = [f"{self.user}{folder}/{n}" for n in self.files(folder)]
                if names:
                    self.ask("DELETE", "/storage/v1/object/backups", {"prefixes": names})
            self.ask("POST", "/rest/v1/rpc/delete_account", {})
        except Exception as e:  # the app may have removed the account already
            print("leaving:", e)


def locked():
    """An account with a copy that no password on this phone opens. Both ways out have to lead Home, and the copy has to survive."""
    global server
    server = Server()
    old = f"{int(time.time() * 1000) - 86_400_000 * 3}-0123456789ab-01234567.bak"
    server.ask("POST", f"/storage/v1/object/backups/{server.user}/{old}", b"MIZANBAK" + (1).to_bytes(4, "big") + (600_000).to_bytes(4, "big") + os.urandom(4_000))
    calm()
    print(adb("install", "-r", APK))
    calm()
    shell(f"pm clear {PKG}")
    adb("logcat", "-c")
    print(shell(f"am start -W -n {PKG}/.AppActivity"))
    tap("#onboarding_account", scroll=2, wait=30)
    time.sleep(1.5)
    tap("#account_email", scroll=3)
    shell(f"input text '{server.email}'")
    time.sleep(1)
    shell("input keyevent 111")
    time.sleep(1)
    tap("Password", scroll=2)
    shell(f"input text '{server.password}'")
    time.sleep(1)
    shell("input keyevent 111")
    time.sleep(1)
    if find("#account_go") is None:
        swipe = "input swipe 540 1000 540 500 250"  # above the keyboard
        for _ in range(3):
            shell(swipe)
            time.sleep(0.7)
    shot("locked_login")
    tap("#account_go", scroll=3)
    if wait_for("#copies_found", 60) is None:
        problems.append("the page of the password did not say that there are copies")
    shot("locked_page")
    for tag in ("#password_lost", "#password_skip"):
        n = find(tag)
        if n is None or n.get("enabled") != "true":
            problems.append(f"{tag} is off, so nobody gets out")
    tap("#password_skip", scroll=2)
    wait_for("#skip_later", 20)
    shot("locked_skip")
    tap("#skip_later")
    if wait_for("#tour_skip", 30) is not None:  # three cards welcome somebody new
        time.sleep(0.8)
        tap("#tour_skip")
    if wait_for("#add", 30) is None:
        problems.append("skipping did not lead Home")
    time.sleep(1)
    shot("locked_home")
    if server.files() != [old]:
        problems.append(f"skipping changed the account: {server.files()}")
    add("5000", "Groceries")
    time.sleep(8)
    if server.files() != [old]:
        problems.append(f"an entry was sent over the old copy: {server.files()}")
    tap("#tab_tools")
    up()
    tap("#open_settings")
    time.sleep(1)
    if find("#sync_paused") is None:
        problems.append("Settings does not say that the sync is paused")
    shot("locked_settings")
    tap("#sync_paused")
    time.sleep(3)
    tap("#password_lost", scroll=2)
    if wait_for("#key_nothing", 60) is None:
        problems.append("the search for the key did not end")
    shot("locked_lost")
    # A sheet once closed by itself in the moment the keyboard came, but not every time.
    for i in range(5):
        tap("New password (optional), at least 8 characters", scroll=3)
        shell("input text 'abc'")
        time.sleep(2)
        if find("3. Start fresh") is None:
            problems.append(f"the sheet did not stay when the keyboard came, try {i + 1}")
            break
        shell("input keyevent 4")  # the keyboard
        time.sleep(1.2)
        shell("input keyevent 4")  # the sheet
        time.sleep(1.2)
        if find("#fresh_start") is not None:
            problems.append(f"the sheet cannot be closed, try {i + 1}")
        tap("#password_lost", scroll=2)
        wait_for("#key_nothing", 60)
    tap("New password (optional), at least 8 characters", scroll=3)
    shell("input text 'battery-staple'")
    time.sleep(1)
    for _ in range(3):  # above the keyboard, which stays open
        shell("input swipe 540 1000 540 500 250")
        time.sleep(0.7)
    shot("locked_lost_lower")
    tap("#fresh_start", scroll=3)
    time.sleep(1)
    shot("locked_sure")
    tap("Start fresh")
    if wait_for("#add", 60) is None:
        problems.append("starting fresh did not lead Home")
    time.sleep(1)
    shot("locked_fresh")
    if find("5,000", exact=False) is None:
        problems.append("the entry of this phone is gone")
    for _ in range(30):
        if server.files() and server.files() != [old]:
            break
        time.sleep(2)
    now, aside, keys = server.files(), server.files("/old"), server.files("/keys")
    print("copies:", now, "aside:", aside, "keys:", keys)
    if not now or old in now or aside != [old]:
        problems.append("the old copy was not put aside, or no new one came")
    if not any(k.split('-')[0].split('.')[0] in now[0] for k in keys if now):
        problems.append("nothing says how the new copy is locked")
    tap("#tab_tools")
    up()
    tap("#open_settings")
    time.sleep(1)
    tap(server.email, exact=False)
    time.sleep(3)
    shot("locked_account")
    if wait_for("#old_copies", 10) is None:
        swipe_up()
    shot("locked_old_copies")
    # What is left if this phone is gone: first the answer of the app, then the real thing.
    up()
    for _ in range(4):
        if find("#health_test") is not None:
            break
        swipe_up()
    shot("health")
    tap("#health_test")
    if wait_for("#drill_ok", 40) is None:
        problems.append("the test of the recovery did not end")
    expect("You could restore everything now", "a new phone could not restore")
    shot("health_drill")
    tap("#drill_ok")
    time.sleep(1)
    shell(f"pm clear {PKG}")
    print(shell(f"am start -W -n {PKG}/.AppActivity"))
    tap("#onboarding_account", scroll=2, wait=30)
    time.sleep(1.5)
    tap("#account_email", scroll=3)
    shell(f"input text '{server.email}'")
    time.sleep(1)
    shell("input keyevent 111")
    time.sleep(1)
    tap("Password", scroll=2)
    shell(f"input text '{server.password}'")
    time.sleep(1)
    shell("input keyevent 111")
    time.sleep(1)
    for _ in range(3):
        if find("#account_go") is None:
            shell("input swipe 540 1000 540 500 250")
            time.sleep(0.7)
    tap("#account_go")
    for _ in range(40):  # nothing else is asked
        if find("#tour_skip") is not None:
            tap("#tour_skip")
        if find("5,000", exact=False) is not None:
            break
        time.sleep(1)
    shot("new_phone")
    if find("5,000", exact=False) is None:
        problems.append("the login on a new phone did not bring everything back")


import base64
import hashlib
import hmac
import json
import urllib.request

server = None
if "locked" in PARTS:
    try:
        locked()
    finally:
        if server is not None:
            server.leave()
else:
    prepare()
if "scan" in PARTS:
    scan()
if "balance" in PARTS:
    add("1500000", "Salary", income=True)
    add("85000", "Groceries")
    one_balance()
if "loans" in PARTS:
    add("1500000", "Salary", income=True)
    loans()
if "control" in PARTS:
    control()
if "looks" in PARTS:
    looks()
if "apart" in PARTS:
    apart()
if "figures" in PARTS:
    figures()
if "upgrade" in PARTS:
    upgrade()
if "family" in PARTS:
    family()
if "random" in PARTS:
    random_taps()
if "modules" in PARTS:
    modules()
if "smart" in PARTS:
    smart()
if "together" in PARTS:
    together()
if "screens" in PARTS:
    screens()
    look()
if "data" in PARTS:
    data()

if f"ANR in {PKG}" in adb("logcat", "-d"):
    problems.append("the app stopped responding")
crash = adb("logcat", "-d", "-b", "crash")
if PKG in crash:
    problems.append("crash log is not empty")
    print(crash[-6000:])
    names = pathlib.Path("app/build/outputs/mapping/release/mapping.txt")
    tool = sorted(pathlib.Path(os.environ.get("ANDROID_HOME", "/none")).glob("cmdline-tools/*/bin/retrace"))
    if names.exists() and tool:
        readable = subprocess.run([str(tool[-1]), str(names)], input="\n".join(re.sub(r"^.*? E AndroidRuntime: ", "", l) for l in crash.splitlines()), capture_output=True, text=True)
        print("With the original names:\n" + readable.stdout[:9000])
print("\n".join(l for l in shell(f"dumpsys gfxinfo {PKG}").splitlines() if re.search(r"Total frames|Janky frames:|percentile", l)))
if problems:
    print("::error::" + "; ".join(problems))
    sys.exit(1)
print("Tour finished without problems.")
