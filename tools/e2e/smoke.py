"""End-to-end smoke test on an emulator or phone (WBS 11.3).

Drives the local flavor (`app.snackshot.local`) with adb and UI Automator against the local
broker emulators and the fake LogMeal server, so no real LogMeal call is made:

    cd broker; npm run dev            # emulators + fake LogMeal
    cd broker; npm run seed           # settings and sample clients
    cd android; ./gradlew assembleLocalDebug
    python tools/e2e/smoke.py --serial emulator-5554

Each scenario prints PASS or FAIL with what it saw; the exit code is the number of failures.
Screenshots of failures go to tools/e2e/out/. Nothing personal is read from the device: only
the app's own screen.
"""

from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
import time
from dataclasses import dataclass
from pathlib import Path
from xml.etree import ElementTree

PACKAGE = "app.snackshot.local"
ACTIVITY = f"{PACKAGE}/app.snackshot.MainActivity"
ROOT = Path(__file__).resolve().parents[2]
APK = ROOT / "android/app/build/outputs/apk/local/debug/app-local-debug.apk"
OUT = Path(__file__).resolve().parent / "out"
PORTS = (9099, 5001, 8090)
QUICK_ADD_SAVE = (0.74, 0.904)  # Save in the Quick add bottom bar, as a share of the screen  # Auth emulator, Functions emulator (broker), fake LogMeal


def adb_path() -> str:
    sdk = os.environ.get("ANDROID_HOME") or os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk")
    exe = os.path.join(sdk, "platform-tools", "adb.exe" if os.name == "nt" else "adb")
    return exe if os.path.exists(exe) else "adb"


@dataclass
class Node:
    text: str
    desc: str
    bounds: tuple[int, int, int, int]
    clickable: bool

    @property
    def center(self) -> tuple[int, int]:
        x1, y1, x2, y2 = self.bounds
        return (x1 + x2) // 2, (y1 + y2) // 2


class Device:
    def __init__(self, serial: str):
        self.serial = serial
        self.adb = adb_path()

    def run(self, *args: str, check: bool = True, timeout: float = 60) -> str:
        # Every call has a time limit: a frozen device must fail a scenario, not hang the run.
        try:
            res = subprocess.run(
                [self.adb, "-s", self.serial, *args], capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=timeout
            )
        except subprocess.TimeoutExpired:
            if check:
                raise RuntimeError(f"adb {' '.join(args)} timed out after {timeout:.0f} s") from None
            return ""
        if check and res.returncode != 0:
            raise RuntimeError(f"adb {' '.join(args)} failed: {res.stderr.strip()[:300]}")
        return res.stdout

    def shell(self, command: str) -> str:
        return self.run("shell", command, check=False)

    def nodes(self) -> list[Node]:
        xml = self.run("exec-out", "uiautomator", "dump", "/dev/tty", check=False, timeout=20)
        xml = xml[xml.find("<?xml") :]
        end = xml.rfind("</hierarchy>")
        if end < 0:
            return []
        root = ElementTree.fromstring(xml[: end + len("</hierarchy>")])
        found = []
        for n in root.iter("node"):
            nums = [int(v) for v in re.findall(r"\d+", n.get("bounds", "[0,0][0,0]"))]
            found.append(Node(n.get("text", ""), n.get("content-desc", ""), (nums[0], nums[1], nums[2], nums[3]), n.get("clickable") == "true"))
        return found

    def find(self, text: str, exact: bool = True) -> Node | None:
        for node in self.nodes():
            for value in (node.text, node.desc):
                if (value == text) if exact else (text.lower() in value.lower()):
                    return node
        return None

    def wait(self, text: str, timeout: float = 12, exact: bool = True) -> Node:
        deadline = time.time() + timeout
        while time.time() < deadline:
            node = self.find(text, exact)
            if node:
                return node
            time.sleep(0.6)
        raise AssertionError(f'"{text}" not on screen after {timeout:.0f} s')

    def tap(self, text: str, timeout: float = 12, exact: bool = True) -> None:
        x, y = self.wait(text, timeout, exact).center
        self.shell(f"input tap {x} {y}")
        time.sleep(0.8)

    def type(self, value: str) -> None:
        self.shell("input text " + value.replace(" ", "%s"))
        time.sleep(0.3)

    def field(self, label: str, value: str) -> None:
        self.tap(label)
        self.type(value)

    def fields(self, *pairs: tuple[str, str]) -> None:
        """Fills form fields in order. Android 9's UI Automator doesn't report an empty field's
        label, so after the first field the keyboard's Next key (Tab) moves on."""
        for i, (label, value) in enumerate(pairs):
            if i == 0 or self.find(label):
                self.field(label, value)
            else:
                self.shell("input keyevent KEYCODE_TAB")
                time.sleep(0.4)
                self.type(value)

    def keyboard_shown(self) -> bool:
        return "mInputShown=true" in self.shell("dumpsys input_method")

    def tap_below_keyboard(self, text: str, fallback: tuple[float, float]) -> None:
        """A bottom-bar button the keyboard may cover: hide the keyboard first. On Android 9 a
        focused field's blinking cursor keeps UI Automator from reading the screen at all; then
        the button is tapped where it is, [fallback] as a share of the screen width and height."""
        if self.find(text) is None and self.keyboard_shown():
            self.shell("input keyevent KEYCODE_BACK")
            time.sleep(0.8)
        node = self.find(text)
        if node is None:
            w, h = self.size()
            self.shell(f"input tap {int(w * fallback[0])} {int(h * fallback[1])}")
            time.sleep(0.8)
        else:
            x, y = node.center
            self.shell(f"input tap {x} {y}")
            time.sleep(0.8)

    def swipe_up(self) -> None:
        w, h = self.size()
        self.shell(f"input swipe {w // 2} {int(h * 0.75)} {w // 2} {int(h * 0.3)} 350")
        time.sleep(0.8)

    def size(self) -> tuple[int, int]:
        m = re.search(r"(\d+)x(\d+)", self.shell("wm size"))
        return (int(m.group(1)), int(m.group(2))) if m else (1080, 2400)

    def screenshot(self, name: str) -> Path:
        OUT.mkdir(exist_ok=True)
        path = OUT / f"{self.serial.replace(':', '_')}-{name}.png"
        try:
            data = subprocess.run([self.adb, "-s", self.serial, "exec-out", "screencap", "-p"], capture_output=True, timeout=20).stdout
        except subprocess.TimeoutExpired:
            data = b""
        path.write_bytes(data)
        return path

    def launch(self) -> None:
        self.shell(f"am force-stop {PACKAGE}")
        self.shell(f"am start -n {ACTIVITY}")
        time.sleep(3)

    def entry_action(self, action: str) -> None:
        """Home's entry button: slides through Take a photo, Gallery, Manual add until [action] shows."""
        for _ in range(4):
            node = self.wait("Hold and slide up or down to change the action", exact=False)
            if node.desc.startswith(action):
                x, y = node.center
                self.shell(f"input tap {x} {y}")
                time.sleep(1.2)
                return
            x, y = node.center
            self.shell(f"input swipe {x} {y} {x} {y - 260} 900")
            time.sleep(1.0)
        raise AssertionError(f"entry button never showed {action}")


class Smoke:
    def __init__(self, device: Device):
        self.d = device
        self.failures = 0

    def scenario(self, name: str, steps) -> None:
        start = time.time()
        try:
            steps()
            print(f"PASS  {name}  ({time.time() - start:.0f} s)")
        except Exception as e:  # noqa: BLE001 - report every kind of failure and go on
            self.failures += 1
            shot = self.d.screenshot(re.sub(r"\W+", "_", name.lower())[:40])
            print(f"FAIL  {name}: {e}  [screenshot {shot.name}]")
            self.d.launch()

    # ---------------------------------------------------------------- scenarios

    def fresh_install(self):
        d = self.d
        d.shell(f"pm clear {PACKAGE}")
        d.shell(f"pm grant {PACKAGE} android.permission.CAMERA")
        d.launch()
        d.wait("Welcome to Snackshot", timeout=45)  # the first start after install compiles the app
        d.tap("Continue")
        d.wait("No meals yet")

    def quick_add(self):
        d = self.d
        d.entry_action("Manual add")
        d.wait("Log calories and macros you already know.", exact=False)
        d.fields(("Calories", "450"), ("Carbs", "50"))
        d.tap_below_keyboard("Save", QUICK_ADD_SAVE)
        # The first save offers Health Connect (S-10); keep the meals on the phone.
        if d.find("Keep on device only") is None:
            d.swipe_up()
        d.tap("Keep on device only")
        d.tap("Done")
        d.wait("Today: 450 kcal", exact=False)

    def history_and_dashboard(self):
        d = self.d
        d.tap("History")
        # The row reads as one TalkBack description; an empty macro is "not entered", never "0 grams".
        row = d.wait("kilocalories, protein", exact=False)
        assert "450 kilocalories" in row.desc and "fat not entered" in row.desc, f"row description: {row.desc!r}"
        d.tap("Dashboard")
        d.wait("kcal eaten", exact=False)
        assert d.find("450", exact=False), "the dashboard total isn't 450"
        d.tap("Home")

    def photo_recognition(self):
        d = self.d
        d.entry_action("Take a photo")
        time.sleep(3)  # the camera starts
        # Android 9's UI Automator can't read a screen with a live preview; then tap the shutter
        # where it is (bottom centre). The counter is checked in Settings instead (E7).
        try:
            counter = d.wait("free pictures left", timeout=8, exact=False)
            assert re.search(r"\d+ of \d+", counter.text), f"counter reads {counter.text!r}"
            d.tap("Take photo")
        except AssertionError:
            w, h = d.size()
            d.shell(f"input tap {w // 2} {int(h * 0.875)}")
        d.wait("Save", timeout=30)  # S-15 review with the fake LogMeal result
        d.tap("Save")
        d.wait("Today:", exact=False)

    def offline(self):
        d = self.d
        d.shell("cmd connectivity airplane-mode enable")
        time.sleep(2)
        try:
            d.entry_action("Manual add")
            d.fields(("Calories", "120"))
            d.tap_below_keyboard("Save", QUICK_ADD_SAVE)
            d.wait("Today: ", exact=False)
            assert d.find("Today:", exact=False), "Home not shown after an offline save"
        finally:
            d.shell("cmd connectivity airplane-mode disable")
            time.sleep(3)

    def settings_pages(self):
        d = self.d
        d.tap("Settings")
        for page, marker in [("Theme", "System default"), ("Image retention policy", "Keep for 365 days")]:
            d.tap(page)
            d.wait(marker)
            d.shell("input keyevent KEYCODE_BACK")
            time.sleep(0.8)
        d.tap("Home")

    def delete_all_keeps_counter(self):
        d = self.d
        d.tap("Settings")
        d.swipe_up()
        d.tap("Delete all data")
        d.tap("Delete")
        d.wait("Welcome to Snackshot", timeout=25)
        d.launch()
        d.tap("Continue")
        # The next AI action re-attaches this device's client; Settings shows its count.
        d.entry_action("Take a photo")
        time.sleep(3)
        d.shell("input keyevent KEYCODE_BACK")
        time.sleep(1)
        d.tap("Settings")
        counter = d.wait("free pictures left", timeout=20, exact=False)
        used = re.search(r"(\d+) of (\d+)", counter.text)
        assert used and int(used.group(1)) < int(used.group(2)), f"the used picture came back: {counter.text!r}"
        d.tap("Home")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--no-install", action="store_true", help="use the installed build")
    args = parser.parse_args()

    d = Device(args.serial)
    print(f"Device {args.serial}: Android {d.shell('getprop ro.build.version.release').strip()} (API {d.shell('getprop ro.build.version.sdk').strip()})")
    if not args.no_install:
        if not APK.exists():
            print(f"Build the local flavor first: {APK}")
            return 1
        d.run("install", "-r", "-t", str(APK))
    for port in PORTS:
        d.run("reverse", f"tcp:{port}", f"tcp:{port}")
    d.shell("settings put system font_scale 1.0")

    s = Smoke(d)
    s.scenario("Fresh install shows Welcome, then an empty Home", s.fresh_install)
    s.scenario("Quick add saves a meal; Home totals update", s.quick_add)
    s.scenario("History and Dashboard show the meal", s.history_and_dashboard)
    s.scenario("Photo recognition with the trial counter (fake LogMeal)", s.photo_recognition)
    s.scenario("Quick add works offline", s.offline)
    s.scenario("Settings pages open", s.settings_pages)
    s.scenario("Delete all data restarts at Welcome; the used pictures stay", s.delete_all_keeps_counter)
    print(f"{s.failures} failed")
    return s.failures


if __name__ == "__main__":
    sys.exit(main())
