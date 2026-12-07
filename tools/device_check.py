"""Drive NavLights on a connected Android phone over adb and check what the screen shows.

The mode check (always run) finds the current mode from the pixels and steps to SIDELIGHTS, then checks SIDELIGHTS
(GREEN left and RED right as seen from in front; button SWAP), a tap to STERN (all white; button OFF), the mode kept
across a force-stop and relaunch, a tap to OFF (all black; button ON), and a tap back to SIDELIGHTS. In each mode it
reads the app window's flags: a lit mode keeps the screen on (KEEP_SCREEN_ON, bit 0x80 of fl=, which prints in hex)
at full brightness (sbrt=1.0); OFF does neither.

The low-battery check (only with --low-battery; it BEEPS LOUD 10 times and vibrates, so run it only when everyone
nearby expects it) fakes the battery with dumpsys. Unplugged at 9% with the sidelights on, it expects the warning and
then OFF. A tap on ON must bring the lights back and keep them on. Re-armed at 50% and then plugged in at 9%, it must
not warn. The real battery is always handed back (dumpsys battery reset), even after a failure.

Colour samples sit away from the centre button, and the top row checks that the colour reaches the top edge (system
bars hidden). The button's grey letters sit on the exact centre, so the centre must read grey or black and the
button's face, 28 dp below centre, must read black.

Usage: python tools/device_check.py [--low-battery]   (adb from PATH, or set the ADB environment variable to its path)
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
WARNING_SECONDS = 7          # the warning is 10 beeps 0.5 s apart, then OFF: 5 s, with room to spare
LABELS = {"SIDELIGHTS": "SWAP", "STERN": "OFF", "OFF": "ON"}


def adb(*args, binary=False):
    """Run one adb command and return its output.

    In:  args, the adb arguments; binary, True to get bytes back instead of text.
    Out: stdout, as bytes or text. Stops the whole check, naming the command and its stderr, when adb fails.
    """
    r = subprocess.run([ADB, *args], capture_output=True, timeout=60)
    if r.returncode != 0:
        raise SystemExit(f"adb {' '.join(args)} failed rc={r.returncode}: {r.stderr.decode(errors='replace')[:300]}")
    return r.stdout if binary else r.stdout.decode(errors="replace")


def kind(rgb):
    """Name a pixel's colour.

    In:  rgb, a pixel as (red, green, blue), each 0 to 255.
    Out: "RED", "GREEN", "WHITE", "BLACK" or "GREY", or "OTHER(r, g, b)" for anything else.
    """
    r, g, b = rgb
    if r > 200 and g < 60 and b < 60:
        return "RED"
    if g > 200 and r < 60 and b < 60:
        return "GREEN"
    if r > 200 and g > 200 and b > 200:
        return "WHITE"
    if r < 40 and g < 40 and b < 40:
        return "BLACK"
    if max(rgb) - min(rgb) < 12 and 100 <= r <= 200:
        return "GREY"
    return f"OTHER{rgb}"


def density_scale():
    """The screen's pixels per dp.

    In:  nothing.
    Out: the density from adb shell wm density, divided by 160 (the override density when one is set).
    """
    found = re.findall(r"density: (\d+)", adb("shell", "wm", "density"))
    return int(found[-1]) / 160.0      # the last line is the override when there is one


def look(dp):
    """Take one screenshot and sample it.

    In:  dp, pixels per dp (from density_scale), to place the sample on the button's face.
    Out: (width, height, samples). samples names the colour (see kind) at the left and right quarter points, high and
         low, on the top row, at the exact centre, and on the button's face 28 dp below centre. Stops the check if
         screencap's pixel format isn't RGBA_8888 (1) or RGBX_8888 (2), since the samples read 4 bytes per pixel in
         R, G, B order.
    """
    raw = adb("exec-out", "screencap", binary=True)
    w, h, fmt = struct.unpack("<III", raw[:12])
    if fmt not in (1, 2):
        raise SystemExit(f"screencap pixel format {fmt} is not RGBA_8888 (1) or RGBX_8888 (2); this check can't "
                         f"read it")
    header = len(raw) - w * h * 4
    if header not in (12, 16):
        raise SystemExit(f"unexpected screencap size: {len(raw)} bytes for {w}x{h} format {fmt}")

    def px(x, y):
        """One pixel of the screenshot.

        In:  x, y, its position in pixels.
        Out: the pixel as (red, green, blue).
        """
        o = header + (y * w + x) * 4
        return tuple(raw[o:o + 3])

    return w, h, {
        "left": kind(px(w // 4, h // 4)),
        "right": kind(px(3 * w // 4, h // 4)),
        "left_low": kind(px(w // 4, 3 * h // 4)),
        "right_low": kind(px(3 * w // 4, 3 * h // 4)),
        "left_top_row": kind(px(w // 8, 2)),
        "right_top_row": kind(px(7 * w // 8, 2)),
        "centre": kind(px(w // 2, h // 2)),
        "button_face": kind(px(w // 2, h // 2 + round(28 * dp))),
    }


def mode_of(samples):
    """Read the mode off the screen.

    In:  samples, from look.
    Out: "SIDELIGHTS" (green left, red right), "STERN" (all white) or "OFF" (all black), each with the button in the
         middle; "UNKNOWN" for anything else.
    """
    s = samples
    if s["centre"] not in ("GREY", "BLACK") or s["button_face"] != "BLACK":
        return "UNKNOWN"
    left = {s["left"], s["left_low"], s["left_top_row"]}
    right = {s["right"], s["right_low"], s["right_top_row"]}
    if left == {"GREEN"} and right == {"RED"}:
        return "SIDELIGHTS"
    if left == {"WHITE"} and right == {"WHITE"}:
        return "STERN"
    if left == {"BLACK"} and right == {"BLACK"}:
        return "OFF"
    return "UNKNOWN"


def button_label():
    """Read the button's text from the screen's view tree, through a uiautomator dump to a scratch file on the phone
    that is removed afterwards.

    In:  nothing.
    Out: the text on NavLights' button, or None when it isn't on screen.
    """
    adb("shell", "uiautomator", "dump", "/sdcard/navlights_ui.xml")
    xml = adb("exec-out", "cat", "/sdcard/navlights_ui.xml")
    adb("shell", "rm", "-f", "/sdcard/navlights_ui.xml")
    return label_in_dump(xml)


def label_in_dump(xml):
    """Find NavLights' button in a uiautomator dump. Each node's attributes are read by name, so their order in the
    dump doesn't matter.

    In:  xml, the dump's text.
    Out: the button's text, or None when no node is an android.widget.Button of this package.
    """
    for node in re.finditer(r"<node\s([^>]*)>", xml):
        attrs = dict(re.findall(r'([\w:-]+)="([^"]*)"', node.group(1)))
        if attrs.get("class") == "android.widget.Button" and attrs.get("package") == PKG:
            return attrs.get("text")
    return None


def window_flags():
    """Read the app window's flags from dumpsys window.

    In:  nothing.
    Out: (keep_screen_on, full_brightness): bit 0x80 of the window's fl= (printed in hex), and whether sbrt=1.0 is set.
         (None, None) when the NavLights window isn't found.
    """
    lines = adb("shell", "dumpsys", "window", "windows").splitlines()
    for i, line in enumerate(lines):
        if PKG in line and "Window{" in line:
            block = "\n".join(lines[i:i + 45])
            fl = re.search(r"\bfl=([0-9a-fA-F]+)", block)
            keep = fl is not None and bool(int(fl.group(1), 16) & FLAG_KEEP_SCREEN_ON)
            return keep, "sbrt=1.0" in block
    return None, None


def tap_centre(w, h):
    """Tap the middle of the screen, where the button is.

    In:  w, h, the screen size in pixels.
    Out: nothing.
    """
    adb("shell", "input", "tap", str(w // 2), str(h // 2))


def launch():
    """Start NavLights, or bring it forward, and give it a moment to draw.

    In:  nothing.
    Out: nothing.
    """
    adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity")
    time.sleep(1.0)


def check(step, want_mode, dp):
    """Check the screen, the button's label and the window's flags against one mode, and print the verdict.

    In:  step, a label for the printout; want_mode, "SIDELIGHTS", "STERN" or "OFF"; dp, from density_scale.
    Out: (ok, width, height). ok is True when the screen shows want_mode, the button carries that mode's label, and
         the window keeps the screen on at full brightness exactly when the mode is lit.
    """
    time.sleep(1.0)
    w, h, s = look(dp)
    got = mode_of(s)
    label = button_label()
    keep, bright = window_flags()
    lit = want_mode != "OFF"
    ok = got == want_mode and label == LABELS[want_mode] and keep == lit and bright == lit
    print(f"{'PASS' if ok else 'FAIL'} {step}: screen {got}, button {label!r}, keep_screen_on {keep}, "
          f"full_brightness {bright} ({w}x{h})")
    if not ok:
        print(f"     samples: {s}")
    return ok, w, h


def step_to(want_mode, dp):
    """Tap the button until the screen shows a mode: three taps go all the way round.

    In:  want_mode, "SIDELIGHTS", "STERN" or "OFF"; dp, from density_scale.
    Out: True once the screen shows want_mode, False if three taps don't get there.
    """
    for attempt in range(4):
        time.sleep(1.0)
        w, h, s = look(dp)
        if mode_of(s) == want_mode:
            return True
        if attempt < 3:
            tap_centre(w, h)
    return False


def mode_check(dp):
    """The mode cycle: SIDELIGHTS, a tap to STERN, a restart that keeps STERN, a tap to OFF, a tap back to SIDELIGHTS.

    In:  dp, from density_scale.
    Out: a list of True or False, one per step.
    """
    launch()
    if not step_to("SIDELIGHTS", dp):
        print("FAIL the app could not be stepped to SIDELIGHTS")
        return [False]
    results = []
    ok, w, h = check("1 SIDELIGHTS", "SIDELIGHTS", dp)
    results.append(ok)
    tap_centre(w, h)
    ok, w, h = check("2 a tap gives STERN", "STERN", dp)
    results.append(ok)
    adb("shell", "am", "force-stop", PKG)
    launch()
    ok, w, h = check("3 a force-stop and relaunch keep STERN", "STERN", dp)
    results.append(ok)
    tap_centre(w, h)
    ok, w, h = check("4 a tap gives OFF", "OFF", dp)
    results.append(ok)
    tap_centre(w, h)
    ok, w, h = check("5 a tap gives SIDELIGHTS again", "SIDELIGHTS", dp)
    results.append(ok)
    return results


def low_battery_check(dp):
    """The 10% rule on a faked battery. It BEEPS LOUD. The real battery is handed back even after a failure.

    Unplugged at 9% with the sidelights on, it expects the warning, then OFF. A tap on ON must bring SIDELIGHTS back,
    and they must stay on with no second warning. Re-armed at 50% and then plugged in at 9%, there must be no warning.
    It also prints whether the phone's vibrator and audio logs name NavLights, as evidence the pulses and the alarm
    volume change happened.
    In:  dp, from density_scale.
    Out: a list of True or False, one per step.
    """
    results = []
    try:
        launch()
        if not step_to("SIDELIGHTS", dp):
            print("FAIL the app could not be stepped to SIDELIGHTS")
            return [False]
        adb("shell", "dumpsys", "battery", "unplug")
        adb("shell", "dumpsys", "battery", "set", "level", "9")
        time.sleep(WARNING_SECONDS)
        ok, w, h = check("6 unplugged at 9%: the warning, then OFF", "OFF", dp)
        results.append(ok)
        print(f"     vibrator log names NavLights: {PKG in adb('shell', 'dumpsys', 'vibrator_manager')}; "
              f"audio log names NavLights: {PKG in adb('shell', 'dumpsys', 'audio')}")
        tap_centre(w, h)
        time.sleep(WARNING_SECONDS)
        ok, w, h = check("7 ON at 9% brings the lights back, and they stay on", "SIDELIGHTS", dp)
        results.append(ok)
        adb("shell", "dumpsys", "battery", "set", "level", "50")
        time.sleep(1.0)
        adb("shell", "dumpsys", "battery", "set", "ac", "1")
        adb("shell", "dumpsys", "battery", "set", "level", "9")
        time.sleep(WARNING_SECONDS)
        ok, w, h = check("8 re-armed at 50%, then plugged in at 9%: no warning", "SIDELIGHTS", dp)
        results.append(ok)
    finally:
        adb("shell", "dumpsys", "battery", "reset")
        print("the real battery is handed back (dumpsys battery reset)")
    return results


def main():
    """Run the mode check, and the low-battery check when --low-battery is given.

    In:  sys.argv; --low-battery adds the loud check.
    Out: the exit code, 0 when every check passed and 1 otherwise.
    """
    dp = density_scale()
    results = mode_check(dp)
    if "--low-battery" in sys.argv[1:]:
        results += low_battery_check(dp)
    print(f"{sum(results)} of {len(results)} checks passed")
    return 0 if results and all(results) else 1


if __name__ == "__main__":
    sys.exit(main())
