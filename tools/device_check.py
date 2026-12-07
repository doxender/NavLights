"""Drive NavLights on a connected Android phone over adb and read the screen's pixels at each step.

Steps: launch -> expect the default (screen facing forward: GREEN left, RED right) -> tap SWAP -> expect RED left,
GREEN right -> force-stop and relaunch -> expect the swap KEPT -> tap SWAP -> expect the default again. Then the
app window's flags: KEEP_SCREEN_ON and the full-brightness override.

Colour samples sit away from the centre button, and the top row checks that the colour reaches the top edge (system
bars hidden). The button's grey lettering sits on the exact centre, so the centre must read grey or black and the
button's face 28 dp below centre must read black. Window flags print in hex (fl=81810580); KEEP_SCREEN_ON is bit 0x80.

Usage: python tools/device_check.py   (adb from PATH, or set the ADB environment variable to its path)
It flips the phone's screen four times and leaves the app showing its default.
"""
import os
import re
import struct
import subprocess
import sys
import time

ADB = os.environ.get("ADB", "adb")
PKG = "com.comtekglobal.navlights"
FLAG_KEEP_SCREEN_ON = 0x80


def adb(*args, binary=False):
    r = subprocess.run([ADB, *args], capture_output=True, timeout=60)
    if r.returncode != 0:
        raise SystemExit(f"adb {' '.join(args)} failed rc={r.returncode}: {r.stderr.decode(errors='replace')[:300]}")
    return r.stdout if binary else r.stdout.decode(errors="replace")


def kind(rgb):
    r, g, b = rgb
    if r > 200 and g < 60 and b < 60:
        return "RED"
    if g > 200 and r < 60 and b < 60:
        return "GREEN"
    if r < 40 and g < 40 and b < 40:
        return "BLACK"
    if max(rgb) - min(rgb) < 12 and 100 <= r <= 200:
        return "GREY"
    return f"OTHER{rgb}"


def density_scale():
    found = re.findall(r"density: (\d+)", adb("shell", "wm", "density"))
    return int(found[-1]) / 160.0      # the last line is the override when there is one


def look(dp):
    raw = adb("exec-out", "screencap", binary=True)
    w, h, fmt = struct.unpack("<III", raw[:12])
    # The samples below read 4 bytes per pixel in R, G, B order. That holds for RGBA_8888 (1) and RGBX_8888 (2),
    # what screencap writes on current phones; any other format would misread the colours, so refuse it.
    if fmt not in (1, 2):
        raise SystemExit(f"screencap pixel format {fmt} is not RGBA_8888 (1) or RGBX_8888 (2); this check can't "
                         f"read it")
    header = len(raw) - w * h * 4
    if header not in (12, 16):
        raise SystemExit(f"unexpected screencap size: {len(raw)} bytes for {w}x{h} format {fmt}")

    def px(x, y):
        o = header + (y * w + x) * 4
        return tuple(raw[o:o + 3])

    return w, h, {
        "left": kind(px(w // 4, h // 4)),
        "right": kind(px(3 * w // 4, h // 4)),
        "left_low": kind(px(w // 4, 3 * h // 4)),
        "right_low": kind(px(3 * w // 4, 3 * h // 4)),
        "centre": kind(px(w // 2, h // 2)),
        "button_face": kind(px(w // 2, h // 2 + round(28 * dp))),
        "left_top_row": kind(px(w // 8, 2)),
        "right_top_row": kind(px(7 * w // 8, 2)),
    }


def check(step, want_left, want_right, dp):
    time.sleep(1.0)
    w, h, s = look(dp)
    ok = (s["left"] == s["left_low"] == s["left_top_row"] == want_left
          and s["right"] == s["right_low"] == s["right_top_row"] == want_right
          and s["centre"] in ("GREY", "BLACK") and s["button_face"] == "BLACK")
    print(f"{'PASS' if ok else 'FAIL'} {step}: {w}x{h} {s}")
    return ok, w, h


def tap_centre(w, h):
    adb("shell", "input", "tap", str(w // 2), str(h // 2))


def window_flags():
    lines = adb("shell", "dumpsys", "window", "windows").splitlines()
    for i, line in enumerate(lines):
        if PKG in line and "Window{" in line:
            block = "\n".join(lines[i:i + 45])
            fl = re.search(r"\bfl=([0-9a-fA-F]+)", block)
            keep = fl is not None and bool(int(fl.group(1), 16) & FLAG_KEEP_SCREEN_ON)
            bright = "sbrt=1.0" in block
            print(f"window: fl={fl.group(1) if fl else None} KEEP_SCREEN_ON={keep}; brightness override "
                  f"sbrt=1.0: {bright}")
            return keep and bright
    print("FAIL: the NavLights window was not found in dumpsys window")
    return False


def main():
    dp = density_scale()
    results = []
    adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity")
    ok, w, h = check("1 launch, default (facing forward)", "GREEN", "RED", dp)
    results.append(ok)
    tap_centre(w, h)
    ok, w, h = check("2 after SWAP (facing aft)", "RED", "GREEN", dp)
    results.append(ok)
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity")
    ok, w, h = check("3 force-stop and relaunch keep the swap", "RED", "GREEN", dp)
    results.append(ok)
    tap_centre(w, h)
    ok, w, h = check("4 SWAP back to the default", "GREEN", "RED", dp)
    results.append(ok)
    results.append(window_flags())
    print(f"{sum(results)} of {len(results)} checks passed")
    return 0 if all(results) else 1


if __name__ == "__main__":
    sys.exit(main())
