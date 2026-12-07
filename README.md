# NavLights

**Status: beta, 1.1-beta.**

A phone screen as a boat's navigation lights. One button in the middle steps through three modes:

- **Sidelights:** red to port and green to starboard. The button reads SWAP.
- **Stern light:** the whole screen white, for the screen facing aft. The button reads OFF.
- **Off:** the screen black; the phone dims and sleeps on its own settings. The button reads ON, which goes back to
  the sidelights.

While a light is on, the screen stays on at full brightness. The app reopens in the mode you left it in.

## Which half is which

Red is always port and green always starboard. Sidelights shine forward, so whoever reads the screen is ahead of you,
looking back, and sees your port side on their own right. So in Sidelights the screen shows **green on its left and
red on its right**, as seen from in front. From astern a boat shows a white stern light: that's the Stern light mode.

## Low battery

On battery at 10% or less, with a light on, NavLights sounds 10 loud beeps on the alarm volume (heard even on silent),
vibrates with them, and switches to Off. Tap ON and the lights come back and stay on: by then it's a desperate
measure. The warning sounds once each time the battery drops to 10%. It re-arms while the phone charges or once the
battery is back above 10%, and it never sounds while the phone is plugged in.

A phone screen is not a certified navigation light. Use NavLights as a backup, not as your vessel's required lights.

Hours at full brightness with a fixed picture can burn into an OLED screen, so run it while you need it, not for days
on end.

## Build

Java, no library dependencies. With the Android SDK (platform 36) and Gradle 9.6:

    gradle assembleRelease

The APK lands in `app/build/outputs/apk/release/`. Release builds here are signed with your local debug key, for
installing on your own phone (`adb install -r app-release.apk`).

## Test on a device

`tools/device_check.py` drives the app over adb. Through the three modes it checks the screen's pixels, the button's
label and the window's flags, and that the mode is kept across a restart. With `--low-battery` it also fakes a low
battery to check the warning, the lights coming back on, and no warning while plugged in, and it always hands the real
battery back afterwards. That check beeps loud 10 times, so run it only when everyone nearby expects it.

    python tools/device_check.py [--low-battery]      (adb from PATH, or set ADB to its path)

Checked on a Galaxy S25 Ultra (Android 17).

## Authors

Dan Oxender and Clay Holden (AI engineer, ComTek International), December 2026. Original idea by Thomas Butters. Icon
by Jenny, code review by Mira.

## License

MIT, see [LICENSE](LICENSE).
