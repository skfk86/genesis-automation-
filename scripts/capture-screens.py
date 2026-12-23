#!/usr/bin/env python3
"""Walks through every GENESIS screen on an emulator and saves a screenshot of each.

Used by the "screens" CI job so the design can be reviewed without a phone. It drives the real
app with adb (taps found by text or content description in a uiautomator dump), never types
personal data, and needs no AI key. Output: screens/NN-name.png
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "com.genesis.app"
OUT = sys.argv[1] if len(sys.argv) > 1 else "screens"
LOCALE = os.environ.get("SCREENS_LOCALE", "ar")
os.makedirs(OUT, exist_ok=True)
counter = [0]


def adb(*args, check=False, capture=True):
    r = subprocess.run(["adb", *args], capture_output=capture)
    if check and r.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)} failed: {r.stderr!r}")
    return r.stdout


def sh(cmd):
    return adb("shell", cmd).decode("utf-8", "replace")


def dump():
    for _ in range(3):
        sh("rm -f /sdcard/ui.xml")
        out = sh("uiautomator dump /sdcard/ui.xml 2>&1")
        raw = adb("exec-out", "cat", "/sdcard/ui.xml")
        try:
            return ET.fromstring(raw)
        except ET.ParseError:
            print("[screens] dump failed:", out.strip()[:200])
            time.sleep(0.6)
    return ET.fromstring("<hierarchy/>")


def bounds(node):
    m = re.findall(r"\d+", node.get("bounds", ""))
    x1, y1, x2, y2 = map(int, m)
    return (x1 + x2) // 2, (y1 + y2) // 2


def find(label, exact=False):
    for node in dump().iter("node"):
        for attr in ("text", "content-desc"):
            v = node.get(attr) or ""
            if (v == label) if exact else (label in v and v):
                return node
    return None


def tap(label, exact=False, wait=1.2, required=False):
    for _ in range(4):
        node = find(label, exact)
        if node is not None:
            x, y = bounds(node)
            sh(f"input tap {x} {y}")
            time.sleep(wait)
            return True
        time.sleep(0.8)
    msg = f"[screens] not found: {label}"
    print(msg)
    if required:
        raise RuntimeError(msg)
    return False


def tap_scroll(label, exact=True, wait=1.2):
    """Tap a row that may sit below the fold: scroll down a little at a time until it shows."""
    size = sh("wm size").split()[-1]
    w, h = map(int, size.split("x"))
    for _ in range(5):
        node = find(label, exact)
        if node is not None:
            x, y = bounds(node)
            sh(f"input tap {x} {y}")
            time.sleep(wait)
            return True
        sh(f"input swipe {w // 2} {int(h * 0.70)} {w // 2} {int(h * 0.40)} 400")
        time.sleep(0.8)
    print(f"[screens] not found after scrolling: {label}")
    return False


def shot(name):
    counter[0] += 1
    path = os.path.join(OUT, f"{counter[0]:02d}-{LOCALE}-{name}.png")
    # uiautomator dumps briefly pause other accessibility services; give GENESIS's
    # service a moment to come back so the screen shows its real state.
    time.sleep(2.5)
    with open(path, "wb") as f:
        f.write(adb("exec-out", "screencap", "-p"))
    print(f"[screens] {path}")


def scroll_shots(name, pages=6):
    """Screenshot a long screen page by page until it stops moving."""
    shot(f"{name}-1")
    last = adb("exec-out", "screencap", "-p")
    size = sh("wm size").split()[-1]
    w, h = map(int, size.split("x"))
    for i in range(2, pages + 1):
        sh(f"input swipe {w // 2} {int(h * 0.78)} {w // 2} {int(h * 0.30)} 450")
        time.sleep(0.8)
        now = adb("exec-out", "screencap", "-p")
        if now == last:
            break
        last = now
        shot(f"{name}-{i}")


def back():
    sh("input keyevent KEYCODE_BACK")
    time.sleep(1.0)


def launch():
    sh(f"am start -W -n {PKG}/.ui.MainActivity")
    time.sleep(2.5)


def main():
    adb("wait-for-device")
    sh("input keyevent KEYCODE_WAKEUP")
    sh("wm dismiss-keyguard")
    # The "viewing full screen" hint is an invisible window that swallows taps on emulators.
    sh("settings put secure immersive_mode_confirmations confirmed")
    sh("settings put global window_animation_scale 0")
    sh("settings put global transition_animation_scale 0")
    sh(f"pm clear {PKG}")
    sh(f"pm grant {PKG} android.permission.POST_NOTIFICATIONS")
    sh(f"pm grant {PKG} android.permission.RECORD_AUDIO")
    sh(f"cmd locale set-app-locales {PKG} --locales {LOCALE}")
    sh(f"settings put secure enabled_accessibility_services ''")
    launch()

    # Setup, one step per screen (the texts are Arabic in both layouts).
    shot("setup-1-welcome")
    tap("ابدأ", exact=True, required=True)
    shot("setup-2-accessibility-off")
    tap("كيف أفعّلها؟")
    shot("setup-2-accessibility-help")
    # Turn the service on the way a person would after following the help, then continue.
    # "التالي" takes the place of "فتح الإعدادات", so tap where that button was.
    sh(f"settings put secure enabled_accessibility_services {PKG}/{PKG}.service.GenesisAccessibilityService")
    sh("settings put secure accessibility_enabled 1")
    for _ in range(15):
        bound = "label=GENESIS" in sh("dumpsys accessibility | grep -i 'bound services'")
        if bound:
            break
        time.sleep(1)
    print("[screens] accessibility bound:", bound)
    print(sh("dumpsys accessibility | grep -iE 'bound services|enabled services' | head -4"))
    time.sleep(2)
    shot("setup-2-accessibility-on")
    # A uiautomator dump pauses the service for a moment, so tap "التالي" right after finding it
    # and come back to the app if the tap landed on another button.
    # A uiautomator dump turns the service off while it runs (the button would turn back into
    # "فتح الإعدادات"), so tap "التالي" by position: the main button sits at 86% of the height.
    size = sh("wm size").split()[-1]
    w, h = map(int, size.split("x"))
    for attempt in range(5):
        time.sleep(3)
        sh(f"input tap {w // 2} {int(h * 0.858)}")
        time.sleep(1.5)
        if find("أبقِني جاهزاً") is not None:
            break
        print("[screens] retry next, focus:", sh("dumpsys window | grep -m1 mCurrentFocus").strip())
        sh("input keyevent KEYCODE_BACK") if "Immersive" in sh("dumpsys window | grep -m1 mCurrentFocus") else None
        launch()
        time.sleep(3)
    else:
        print("[screens] texts on screen:", [n.get("text") for n in dump().iter("node") if n.get("text")][:30])
        shot("setup-stuck")
        raise RuntimeError("[screens] did not reach the battery step")
    shot("setup-3-battery")
    tap("ماذا أفعل؟")
    shot("setup-3-battery-help")
    tap("التالي", exact=True, required=True)
    scroll_shots("setup-4-ai-key", pages=3)
    tap("انتهيت", exact=True, required=True)
    ar = True

    # Chat.
    shot("chat-empty")
    if ar:
        tap("ماذا فاتني؟", exact=True)
        shot("chat-suggestion-in-box")
        tap("إرسال", exact=True)
        time.sleep(4)
        shot("chat-missed-reply")
        tap("أرسل لأحمد: سأتأخر ربع ساعة", exact=True)
        tap("إرسال", exact=True)
        time.sleep(5)
        shot("chat-send-approval")
        if tap("لا", exact=True):
            time.sleep(2)
        shot("chat-after-decline")
        tap("بعد ساعة أرسل لأحمد: وصلت", exact=True)
        tap("إرسال", exact=True)
        time.sleep(5)
        shot("chat-schedule")
        if tap("لا", exact=True):
            time.sleep(2)

    # Chats list, then a new empty chat.
    if tap("الدردشات", exact=True):
        shot("chats-sheet")
        back()
    # Live voice conversation (no AI key on the emulator: shows its idle or error state).
    if tap("محادثة صوتية مباشرة", exact=True, wait=2.5):
        shot("voice-chat")
        if not tap("إنهاء المحادثة", exact=True):
            back()

    # Settings and the screens it opens.
    tap("الإعدادات", exact=True, required=True)
    scroll_shots("settings", pages=3)
    parts = ["الأذونات", "الذكاء الاصطناعي", "الإرسال والموافقة", "وكلاء الرد", "طريقة عمل الوكيل",
             "الاختصارات والمهام", "الروتينات والمحفّزات", "الذاكرة", "حول والتحديثات"]
    for k, part in enumerate(parts, 1):
        if tap_scroll(part):
            scroll_shots(f"settings-page{k}", pages=3)
            back()
    for k, (label, name) in enumerate([("سجل المهام", "history"), ("مكتبتي", "library"), ("المهارات والموصلات", "extensions")]):
        if tap_scroll(label):
            scroll_shots(name, pages=4 if name == "extensions" else 2)
            back()
    back()
    shot("chat-after-back")


if __name__ == "__main__":
    try:
        main()
    finally:
        # Keep whatever was captured even if a step failed.
        print("[screens] done:", sorted(os.listdir(OUT)))
