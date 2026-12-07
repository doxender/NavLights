package com.comtekglobal.navlights;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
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
 * Portable nav lights: the whole screen is one red half and one green half, at full brightness with the screen kept
 * on, and a finger-sized SWAP button in the middle.
 *
 * Which half is which: a sidelight is red on the PORT side and green on STARBOARD. Whoever reads the screen looks at
 * it from in front, so it is mirrored against the boat: with the screen facing FORWARD, a boat ahead sees our port side
 * on ITS right, so red goes on the screen's right. The app starts set for the screen facing forward (green on the
 * left, red on the right, as the viewer sees it); SWAP flips the halves for the screen facing aft. The choice is kept
 * across launches.
 */
public class MainActivity extends Activity {

    static final int RED = Color.rgb(255, 0, 0);
    static final int GREEN = Color.rgb(0, 255, 0);

    private static final String PREFS = "navlights";
    private static final String KEY_FACING_AFT = "facing_aft";

    private View leftHalf;
    private View rightHalf;
    private boolean facingAft;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowManager.LayoutParams attrs = window.getAttributes();
        attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL;
        if (Build.VERSION.SDK_INT >= 30) {
            attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        } else if (Build.VERSION.SDK_INT >= 28) {
            attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        window.setAttributes(attrs);
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
        }

        facingAft = prefs().getBoolean(KEY_FACING_AFT, false);

        LinearLayout halves = new LinearLayout(this);
        halves.setOrientation(LinearLayout.HORIZONTAL);
        leftHalf = new View(this);
        rightHalf = new View(this);
        halves.addView(leftHalf, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        halves.addView(rightHalf, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // Black with dim grey text, so the button doesn't show a white light between the red and the green.
        Button swap = new Button(this);
        swap.setText("SWAP");
        swap.setTextColor(Color.rgb(140, 140, 140));
        swap.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        swap.setTypeface(Typeface.DEFAULT_BOLD);
        swap.setStateListAnimator(null);
        GradientDrawable face = new GradientDrawable();
        face.setColor(Color.BLACK);
        face.setCornerRadius(dp(14));
        face.setStroke(dp(2), Color.rgb(90, 90, 90));
        swap.setBackground(face);
        swap.setContentDescription("Swap the red and green halves");
        swap.setOnClickListener(v -> {
            facingAft = !facingAft;
            prefs().edit().putBoolean(KEY_FACING_AFT, facingAft).apply();
            paint();
        });

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.addView(halves, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(swap, new FrameLayout.LayoutParams(dp(128), dp(72), Gravity.CENTER));
        setContentView(root);
        paint();
    }

    /** Facing forward the viewer ahead sees our port (red) side on their right; facing aft, on their left. */
    private void paint() {
        leftHalf.setBackgroundColor(facingAft ? RED : GREEN);
        rightHalf.setBackgroundColor(facingAft ? GREEN : RED);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemBars();
        }
    }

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

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
