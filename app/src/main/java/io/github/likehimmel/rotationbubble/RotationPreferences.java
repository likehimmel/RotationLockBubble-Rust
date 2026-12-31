package io.github.likehimmel.rotationbubble;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.graphics.PointF;
import android.view.Display;
import android.view.Gravity;
import android.view.Surface;

final class RotationPreferences {
    static final String ENABLED = "enabled";
    static final String BACKGROUND = "bubble_background";
    static final String FOREGROUND = "bubble_foreground";
    static final String ICON = "icon";
    static final String ICON_MOTION = "icon_motion";
    static final String BUBBLE_MOTION = "bubble_motion";
    static final String BUBBLE_SLIDE_OUT = "bubble_slide_out";
    static final int ROTATE_ICON = 1;
    static final int PULSE_BUBBLE = 1;
    static final int SLIDE_BUBBLE = 2;
    static final String SLIDE_EDGE = "slide_edge";
    static final int SLIDE_FROM_LEFT = 0;
    static final int SLIDE_FROM_BOTTOM = 1;
    static final int SLIDE_FROM_TOP = 2;
    static final int SLIDE_FROM_RIGHT = 3;
    static final int SLIDE_AUTOMATIC = 4;
    static final String THEME = "bubble_theme";
    static final String APP_THEME = "app_theme";
    static final String LANGUAGE = "language";
    static final String GLASS_BLUR = "glass_blur";
    static final String GLASS_DEPTH = "glass_lens"; // Preserve the saved Glass depth slider setting.
    static final String GLASS_TINT = "glass_tint";
    static final int DEFAULT_BLUR_DP = 12;
    static final int DEFAULT_DEPTH = 68;
    static final int DEFAULT_TINT = 32;
    static final String UPDATE_PROMPTS = "update_prompts";
    static final String SIZE = "size_dp";
    static final String POSITION = "position";
    static final String POSITION_X = "position_x";
    static final String POSITION_Y = "position_y";
    static final String ADAPTIVE_CORNER_KEY = "adaptive_corner_";
    static final int USE_PRESET_CORNER = -2;
    static final int USE_DESTINATION_CORNER = -1;
    static final int CUSTOM_POSITION = 9;
    static final int ADAPTIVE_POSITION = 10;
    static final int DEFAULT_POSITION = 5;
    static final int BUBBLE_EDGE_DP = 12;
    private static final int[] DEFAULT_CORNERS = {3, 0, 1, 2}; // D, A, B, C from upright.
    // Rows are the screen orientation and columns are the tilt. Both use the order
    // upright, left, upside down, right. Unset pairs follow the destination corner.
    private static final int[][] DEFAULT_TRANSITION_CORNERS = {
            {USE_DESTINATION_CORNER, USE_DESTINATION_CORNER, USE_DESTINATION_CORNER, USE_DESTINATION_CORNER},
            {2, USE_DESTINATION_CORNER, 0, 1},
            {1, 2, USE_DESTINATION_CORNER, 0},
            {0, 1, 2, USE_DESTINATION_CORNER}
    };
    private static final int[] CORNER_GRAVITY = {
            Gravity.TOP | Gravity.LEFT, Gravity.TOP | Gravity.RIGHT,
            Gravity.BOTTOM | Gravity.RIGHT, Gravity.BOTTOM | Gravity.LEFT
    };
    static final String PORTRAIT_AUTO = "portrait_auto";
    static final String PORTRAIT_LOCK = "portrait_lock";
    static final String HOLD_ORIENTATION = "hold_orientation";
    static final String SENSITIVITY = "sensitivity";
    static final String SUGGEST_ON_APP_CHANGE = "suggest_on_app_change";
    static final String RESTORE_ROTATION_ON_APP_CHANGE = "restore_rotation_on_app_change";
    static final String DURATION = "duration_seconds";
    static final int[] DURATIONS_SECONDS = {2, 3, 5, 8, 10, 0};
    static final String VIBRATE = "vibrate";
    static final String BEHIND_KEYBOARD = "behind_keyboard";
    static final String START_AT_BOOT = "start_at_boot";
    static final String NOTIFICATION_SHORTCUT = "notification_shortcut";
    static final String RULES_ENABLED = "rules_enabled";
    static final String APP_RULE_PREFIX = "app.";
    static final int DEFAULT_BACKGROUND = 0xff211d3b;
    static final int DEFAULT_FOREGROUND = 0xfff9f6ff;

    enum Mode {
        BUBBLE(R.string.mode_bubble), AUTO(R.string.mode_auto), PORTRAIT(R.string.mode_portrait),
        LANDSCAPE(R.string.mode_landscape), PAUSE(R.string.mode_pause);

        final int label;
        Mode(int label) { this.label = label; }
    }

    private RotationPreferences() {}

    static SharedPreferences open(Context context) {
        return context.getSharedPreferences("rotation", Context.MODE_PRIVATE);
    }

    static Mode modeFor(SharedPreferences prefs, String packageName, boolean game) {
        if (packageName == null || !prefs.getBoolean(RULES_ENABLED, false)) {
            return Mode.BUBBLE;
        }
        Mode stored = storedMode(prefs, packageName);
        return stored == null ? automaticMode(game) : stored;
    }

    static Mode storedMode(SharedPreferences prefs, String packageName) {
        try {
            String stored = prefs.getString(APP_RULE_PREFIX + packageName, null);
            return stored == null ? null : Mode.valueOf(stored);
        } catch (IllegalArgumentException | ClassCastException unknownRule) {
            return null;
        }
    }

    static Mode automaticMode(boolean game) {
        return game ? Mode.PAUSE : Mode.BUBBLE;
    }

    @SuppressWarnings("deprecation")
    static boolean isGame(ApplicationInfo info) {
        return info.category == ApplicationInfo.CATEGORY_GAME || (info.flags & ApplicationInfo.FLAG_IS_GAME) != 0;
    }

    static PointF positionFor(SharedPreferences prefs, int rotation) {
        int preset = number(prefs, POSITION, DEFAULT_POSITION, CUSTOM_POSITION);
        float x = preset == CUSTOM_POSITION ? prefs.getInt(POSITION_X, 100) / 100f : (preset % 3) / 2f;
        float y = preset == CUSTOM_POSITION ? prefs.getInt(POSITION_Y, 100) / 100f : (preset / 3) / 2f;
        switch (rotation) {
            case Surface.ROTATION_90: return new PointF(y, 1 - x);
            case Surface.ROTATION_180: return new PointF(1 - x, 1 - y);
            case Surface.ROTATION_270: return new PointF(1 - y, x);
            default: return new PointF(x, y);
        }
    }

    static boolean usesAdaptivePosition(SharedPreferences prefs) {
        return number(prefs, POSITION, ADAPTIVE_POSITION, ADAPTIVE_POSITION) == ADAPTIVE_POSITION;
    }

    static boolean isNaturalLandscape(Display display) {
        Display.Mode mode = display.getMode();
        return mode.getPhysicalWidth() > mode.getPhysicalHeight();
    }

    static int adaptiveCorner(SharedPreferences prefs, int direction) {
        return number(prefs, ADAPTIVE_CORNER_KEY + direction, DEFAULT_CORNERS[direction], 3);
    }

    static int adaptiveGravity(SharedPreferences prefs, int tilt, int uprightRotation) {
        return CORNER_GRAVITY[adaptiveCorner(prefs, Math.floorMod(tilt - uprightRotation, 4))];
    }

    static String adaptiveTransitionKey(int from, int to) {
        return ADAPTIVE_CORNER_KEY + from + "_" + to;
    }

    static int adaptiveTransitionCorner(SharedPreferences prefs, int from, int to) {
        return number(prefs, adaptiveTransitionKey(from, to), USE_PRESET_CORNER, USE_DESTINATION_CORNER, 3);
    }

    static int defaultTransitionCorner(SharedPreferences prefs, int from, int to) {
        int destination = number(prefs, ADAPTIVE_CORNER_KEY + to, USE_DESTINATION_CORNER, 3);
        if (destination != USE_DESTINATION_CORNER) return destination;
        int preset = DEFAULT_TRANSITION_CORNERS[from][to];
        return preset == USE_DESTINATION_CORNER ? DEFAULT_CORNERS[to] : preset;
    }

    static int adaptiveTransitionGravity(SharedPreferences prefs, int displayRotation, int tilt,
                                         int uprightRotation) {
        int from = Math.floorMod(displayRotation - uprightRotation, 4);
        int to = Math.floorMod(tilt - uprightRotation, 4);
        int corner = from == to ? USE_DESTINATION_CORNER : adaptiveTransitionCorner(prefs, from, to);
        if (corner == USE_PRESET_CORNER) corner = defaultTransitionCorner(prefs, from, to);
        else if (corner == USE_DESTINATION_CORNER) corner = adaptiveCorner(prefs, to);
        return CORNER_GRAVITY[corner];
    }

    static int number(SharedPreferences prefs, String key, int fallback, int maximum) {
        return number(prefs, key, fallback, 0, maximum);
    }

    private static int number(SharedPreferences prefs, String key, int fallback, int minimum, int maximum) {
        try {
            int value = prefs.getInt(key, fallback);
            return value >= minimum && value <= maximum ? value : fallback;
        } catch (ClassCastException oldType) {
            return fallback;
        }
    }

    static void setMode(SharedPreferences prefs, String packageName, Mode mode) {
        String key = APP_RULE_PREFIX + packageName;
        if (mode == null) {
            prefs.edit().remove(key).apply();
        } else {
            prefs.edit().putString(key, mode.name()).apply();
        }
    }
}
