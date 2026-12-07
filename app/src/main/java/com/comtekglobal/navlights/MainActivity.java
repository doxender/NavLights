package com.comtekglobal.navlights;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/**
 * NavLights: a phone screen as a boat's navigation lights, with three modes on one button.
 *
 * SIDELIGHTS: red to port and green to starboard, always (COLREGs Rule 21(b)). Sidelights shine forward, so the screen
 * faces forward and whoever reads it is ahead of us, looking back: our port side is on THEIR right. So the screen shows
 * green on its left and red on its right, as seen from in front. The button reads SWAP.
 * STERN: all white, the stern light (Rule 21(c)), for the screen facing aft. The button reads OFF.
 * OFF: all black; the phone dims and sleeps on its own settings. The button reads ON.
 * The button steps SIDELIGHTS, STERN, OFF and back to SIDELIGHTS, and the app reopens in the mode it was left in.
 *
 * While a light is on, the screen stays on at full brightness. On battery at 10% or less, the app sounds 10 loud beeps
 * on the alarm stream (heard even on silent), vibrates with them, then goes to OFF. ON brings the lights back and they
 * stay on, a desperate measure (Dan Oxender, 2026-12-06): the warning sounds once each time the battery drops to 10%,
 * and re-arms while the phone charges or once it is back above 10%.
 */
public class MainActivity extends Activity {

    static final int MODE_SIDELIGHTS = 0;
    static final int MODE_STERN = 1;
    static final int MODE_OFF = 2;

    static final int RED = Color.rgb(255, 0, 0);
    static final int GREEN = Color.rgb(0, 255, 0);

    static final int LOW_BATTERY_PERCENT = 10;
    static final int BEEPS = 10;
    static final int BEEP_MS = 300;
    static final int BEEP_GAP_MS = 200;

    private static final String PREFS = "navlights";
    private static final String KEY_MODE = "mode";
    private static final String KEY_WARNED = "low_battery_warned";
    /** 1.0's left/right swap setting. 1.1 has no such swap, so the key is removed on first start. */
    private static final String KEY_FACING_AFT_1_0 = "facing_aft";

    private final Handler handler = new Handler(Looper.getMainLooper());

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        /**
         * Hands each battery update to onBatteryChanged.
         * In:  context, unused; intent, the ACTION_BATTERY_CHANGED update.
         * Out: nothing.
         */
        @Override
        public void onReceive(Context context, Intent intent) {
            onBatteryChanged(intent);
        }
    };

    private View leftHalf;
    private View rightHalf;
    private Button button;
    private int mode;
    private int batteryPercent = -1;        // the last battery reading in percent, -1 until the first one arrives
    private boolean onExternalPower;        // plugged in (AC, USB, wireless or dock) at the last reading
    private boolean alarmRunning;
    private ToneGenerator tones;
    private Vibrator vibrator;
    private int savedAlarmVolume = -1;      // the alarm volume to put back after the warning, -1 when there is none

    /**
     * Builds the screen: two halves that fill it, and the one button centred over them. Then it reads the saved mode
     * and applies it.
     * In:  savedInstanceState, unused: the mode lives in SharedPreferences, so it also survives the app being stopped.
     * Out: nothing; the window, its views and the mode are set up.
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Window window = getWindow();
        WindowManager.LayoutParams attrs = window.getAttributes();
        if (Build.VERSION.SDK_INT >= 30) {
            attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        } else if (Build.VERSION.SDK_INT >= 28) {
            attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        window.setAttributes(attrs);
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
        }

        SharedPreferences prefs = prefs();
        if (prefs.contains(KEY_FACING_AFT_1_0)) {
            prefs.edit().remove(KEY_FACING_AFT_1_0).apply();
        }
        mode = prefs.getInt(KEY_MODE, MODE_SIDELIGHTS);
        if (mode < MODE_SIDELIGHTS || mode > MODE_OFF) {
            mode = MODE_SIDELIGHTS;
        }

        LinearLayout halves = new LinearLayout(this);
        halves.setOrientation(LinearLayout.HORIZONTAL);
        leftHalf = new View(this);
        rightHalf = new View(this);
        halves.addView(leftHalf, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        halves.addView(rightHalf, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // Black with dim grey letters, so the button adds no white light to a red, green or white screen, and its
        // grey still shows on a black one.
        button = new Button(this);
        button.setTextColor(Color.rgb(140, 140, 140));
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setStateListAnimator(null);
        GradientDrawable face = new GradientDrawable();
        face.setColor(Color.BLACK);
        face.setCornerRadius(dp(14));
        face.setStroke(dp(2), Color.rgb(90, 90, 90));
        button.setBackground(face);
        button.setOnClickListener(v -> setMode(nextMode(mode)));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.addView(halves, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(button, new FrameLayout.LayoutParams(dp(128), dp(72), Gravity.CENTER));
        setContentView(root);
        applyMode();
    }

    /**
     * The mode the button steps to.
     * In:  current, one of MODE_SIDELIGHTS, MODE_STERN, MODE_OFF.
     * Out: SIDELIGHTS gives STERN, STERN gives OFF, and OFF gives SIDELIGHTS.
     */
    static int nextMode(int current) {
        if (current == MODE_SIDELIGHTS) {
            return MODE_STERN;
        }
        if (current == MODE_STERN) {
            return MODE_OFF;
        }
        return MODE_SIDELIGHTS;
    }

    /**
     * Switches to a mode, saves it so the app reopens in it, redraws, and applies the 10% rule to the new mode at once
     * (a light turned on at 10% or less on battery is warned about now, not at the next battery change).
     * In:  newMode, one of MODE_SIDELIGHTS, MODE_STERN, MODE_OFF.
     * Out: nothing; the screen, the button and the window flags follow the new mode.
     */
    private void setMode(int newMode) {
        mode = newMode;
        prefs().edit().putInt(KEY_MODE, mode).apply();
        applyMode();
        checkLowBattery();
    }

    /**
     * Paints the halves, labels the button with what a tap does next, and sets the window for the mode: a lit mode keeps
     * the screen on at full brightness, OFF hands both back to the phone's own settings.
     * In:  nothing; reads the field mode.
     * Out: nothing.
     */
    private void applyMode() {
        int left;
        int right;
        String label;
        if (mode == MODE_SIDELIGHTS) {
            left = GREEN;           // our starboard side, on the left of whoever reads the screen from ahead
            right = RED;            // our port side, on their right
            label = "SWAP";
        } else if (mode == MODE_STERN) {
            left = Color.WHITE;
            right = Color.WHITE;
            label = "OFF";
        } else {
            left = Color.BLACK;
            right = Color.BLACK;
            label = "ON";
        }
        leftHalf.setBackgroundColor(left);
        rightHalf.setBackgroundColor(right);
        button.setText(label);

        Window window = getWindow();
        WindowManager.LayoutParams attrs = window.getAttributes();
        if (isLit()) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL;
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        }
        window.setAttributes(attrs);
    }

    /**
     * Whether the screen is showing a light.
     * In:  nothing; reads the field mode.
     * Out: true in SIDELIGHTS and STERN, false in OFF.
     */
    private boolean isLit() {
        return mode != MODE_OFF;
    }

    /**
     * Starts listening to the battery while the app is on screen (the battery broadcast is sticky, so the current
     * reading arrives at once) and hides the system bars. Battery updates are a system broadcast, so the receiver
     * needs no exported flag.
     * In:  nothing.
     * Out: nothing.
     */
    @Override
    protected void onResume() {
        super.onResume();
        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        hideSystemBars();
    }

    /**
     * Stops listening to the battery when the app leaves the screen. A warning still sounding is ended at once, and the
     * mode goes to OFF as it would have when the beeps finished.
     * In:  nothing.
     * Out: nothing.
     */
    @Override
    protected void onPause() {
        unregisterReceiver(batteryReceiver);
        finishLowBatteryAlarm();
        super.onPause();
    }

    /**
     * Takes one battery update: the charge in percent, and whether the phone is plugged in. Then it applies the 10%
     * rule.
     * In:  battery, the ACTION_BATTERY_CHANGED intent (EXTRA_LEVEL, EXTRA_SCALE, EXTRA_PLUGGED).
     * Out: nothing; batteryPercent and onExternalPower are updated. An update without a level changes nothing.
     */
    private void onBatteryChanged(Intent battery) {
        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level < 0 || scale <= 0) {
            return;
        }
        batteryPercent = level * 100 / scale;
        onExternalPower = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        checkLowBattery();
    }

    /**
     * The 10% rule. On battery at LOW_BATTERY_PERCENT or less, with a light on and no warning given yet for this
     * drop, it sounds the warning once. Plugged in, or above the line, the warning is re-armed. The given warning is
     * saved, so restarting the app at 9% doesn't warn again.
     * In:  nothing; reads batteryPercent, onExternalPower, the mode and the saved warned flag.
     * Out: nothing; may start the warning and change the saved flag.
     */
    private void checkLowBattery() {
        if (batteryPercent < 0) {
            return;
        }
        SharedPreferences prefs = prefs();
        boolean warned = prefs.getBoolean(KEY_WARNED, false);
        if (onExternalPower || batteryPercent > LOW_BATTERY_PERCENT) {
            if (warned) {
                prefs.edit().putBoolean(KEY_WARNED, false).apply();
            }
            return;
        }
        if (isLit() && !warned && !alarmRunning) {
            prefs.edit().putBoolean(KEY_WARNED, true).apply();
            startLowBatteryAlarm();
        }
    }

    /**
     * The low-battery warning. It plays BEEPS beeps on the alarm stream, heard even on silent, with the alarm volume
     * raised to its maximum for them and put back afterwards, and one vibration pulse with each beep. Then it goes to
     * OFF. The light stays on while the beeps sound.
     * In:  nothing.
     * Out: nothing; finishLowBatteryAlarm runs when the last beep has ended.
     */
    private void startLowBatteryAlarm() {
        alarmRunning = true;
        AudioManager audio = getSystemService(AudioManager.class);
        savedAlarmVolume = -1;
        if (audio != null) {
            try {
                savedAlarmVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM);
                audio.setStreamVolume(AudioManager.STREAM_ALARM,
                        audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
            } catch (RuntimeException e) {
                savedAlarmVolume = -1;      // Do Not Disturb can refuse it: beep at the volume it allows
            }
        }
        try {
            tones = new ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME);
        } catch (RuntimeException e) {
            tones = null;                   // no tone generator: the vibration still warns
        }
        vibrateWithBeeps();
        int period = BEEP_MS + BEEP_GAP_MS;
        for (int i = 0; i < BEEPS; i++) {
            handler.postDelayed(this::beepOnce, (long) i * period);
        }
        handler.postDelayed(this::finishLowBatteryAlarm, (long) BEEPS * period);
    }

    /**
     * One beep of the warning, BEEP_MS long.
     * In:  nothing.
     * Out: nothing.
     */
    private void beepOnce() {
        if (tones != null) {
            tones.startTone(ToneGenerator.TONE_DTMF_D, BEEP_MS);
        }
    }

    /**
     * Vibrates with the beeps: BEEPS pulses of BEEP_MS, BEEP_GAP_MS apart, marked as an alarm so silent mode doesn't
     * mute them.
     * In:  nothing.
     * Out: nothing; the vibrator is kept in the field so finishLowBatteryAlarm can cancel the pulses.
     */
    @SuppressWarnings("deprecation")
    private void vibrateWithBeeps() {
        if (Build.VERSION.SDK_INT >= 31) {
            VibratorManager manager = getSystemService(VibratorManager.class);
            vibrator = manager == null ? null : manager.getDefaultVibrator();
        } else {
            vibrator = getSystemService(Vibrator.class);
        }
        if (vibrator == null || !vibrator.hasVibrator()) {
            vibrator = null;
            return;
        }
        long[] timings = new long[BEEPS * 2];      // off, on, off, on, ... in milliseconds
        for (int i = 0; i < BEEPS; i++) {
            timings[2 * i] = (i == 0) ? 0 : BEEP_GAP_MS;
            timings[2 * i + 1] = BEEP_MS;
        }
        AudioAttributes alarm = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build();
        vibrator.vibrate(VibrationEffect.createWaveform(timings, -1), alarm);
    }

    /**
     * Ends the warning. It stops any beep or pulse still going, puts the alarm volume back, and goes to OFF. When no
     * warning is running it does nothing, so onPause can call it every time.
     * In:  nothing.
     * Out: nothing.
     */
    private void finishLowBatteryAlarm() {
        if (!alarmRunning) {
            return;
        }
        handler.removeCallbacksAndMessages(null);
        if (tones != null) {
            tones.release();
            tones = null;
        }
        if (vibrator != null) {
            vibrator.cancel();
            vibrator = null;
        }
        if (savedAlarmVolume >= 0) {
            AudioManager audio = getSystemService(AudioManager.class);
            try {
                audio.setStreamVolume(AudioManager.STREAM_ALARM, savedAlarmVolume, 0);
            } catch (RuntimeException e) {
                // The volume stays where the warning set it; there is nothing else to restore.
            }
            savedAlarmVolume = -1;
        }
        alarmRunning = false;
        setMode(MODE_OFF);
    }

    /**
     * Hides the system bars again whenever the app gets the focus back; a swipe can show them for a moment.
     * In:  hasFocus, true when the window has just gained the focus.
     * Out: nothing.
     */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemBars();
        }
    }

    /**
     * Hides the status and navigation bars so the colour fills the whole screen; a swipe shows them for a moment.
     * In:  nothing.
     * Out: nothing.
     */
    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController bars = getWindow().getInsetsController();
            if (bars != null) {
                bars.hide(WindowInsets.Type.systemBars());
                bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    /**
     * The app's saved settings: the mode, and whether the low-battery warning has sounded for this drop.
     * In:  nothing.
     * Out: the SharedPreferences named PREFS.
     */
    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    /**
     * Converts density-independent pixels to screen pixels.
     * In:  value, a size in dp.
     * Out: the same size in pixels on this screen, rounded.
     */
    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
