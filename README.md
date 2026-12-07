# NavLights

Red and green navigation lights on an Android phone. The whole screen is a red half and a green half, at full
brightness with the screen kept on, and a SWAP button sits in the middle.

## Which half is which

Red is the port side and green is starboard. Whoever reads the screen is looking at it from in front, so the picture
is mirrored against the boat: with the screen facing **forward**, a boat ahead sees your port side on its own right.
So NavLights starts with **green on the screen's left and red on its right**, as seen from in front. If the screen
faces **aft**, tap SWAP. The app remembers the choice.

From astern a boat shows a white stern light, so red and green facing aft tell a boat behind you that you're heading
toward it.

A phone screen is not a certified navigation light. Use NavLights as a backup, not as your vessel's required lights.

Hours at full brightness with a fixed picture can burn into an OLED screen, so run it while you need it, not for days
on end.

## Build

Java, no library dependencies. With the Android SDK (platform 36) and Gradle 9.6:

    gradle assembleRelease

The APK lands in `app/build/outputs/apk/release/`. Release builds here are signed with your local debug key, for
installing on your own phone (`adb install -r app-release.apk`).

## Test on a device

`tools/device_check.py` drives the app over adb and reads the screen's pixels: the default, a swap, the swap kept
across a restart, the swap back, and the window's keep-screen-on and full-brightness settings. It flips the screen
four times.

    python tools/device_check.py        (adb from PATH, or set ADB to its path)

Checked on a Galaxy S25 Ultra (Android 17).

## Authors

Dan Oxender and Clay Holden (AI engineer, ComTek International), December 2026. Icon by Jenny, code review by Mira.

## License

MIT, see [LICENSE](LICENSE).
