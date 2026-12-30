package io.github.likehimmel.rotationbubble;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.PointF;
import android.view.Surface;

final class RotationPreferences {
    static final String ENABLED = "enabled";
    static final String BACKGROUND = "bubble_background";
    static final String FOREGROUND = "bubble_foreground";
    static final String ICON = "icon";
    static final String SIZE = "size_dp";
    static final String POSITION = "position";
    static final String POSITION_X = "position_x";
    static final String POSITION_Y = "position_y";
    static final int CUSTOM_POSITION = 9;
    static final int DEFAULT_POSITION = 5;
    static final String PORTRAIT_AUTO = "portrait_auto";
    static final String PORTRAIT_LOCK = "portrait_lock";
    static final String SENSITIVITY = "sensitivity";
    static final String DURATION = "duration_seconds";
    static final String VIBRATE = "vibrate";
    static final String BEHIND_KEYBOARD = "behind_keyboard";
    static final String START_AT_BOOT = "start_at_boot";
    static final String NOTIFICATION_SHORTCUT = "notification_shortcut";
    static final String RULES_ENABLED = "rules_enabled";
    static final int DEFAULT_BACKGROUND = 0xff211d3b;
    static final int DEFAULT_FOREGROUND = 0xfff9f6ff;

    enum Mode {
        BUBBLE("Saran rotasi"), AUTO("Otomatis"), PORTRAIT("Potret"),
        LANDSCAPE("Lanskap"), PAUSE("Jeda");

        final String label;
        Mode(String label) { this.label = label; }
    }

    private RotationPreferences() {}

    static SharedPreferences open(Context context) {
        return context.getSharedPreferences("rotation", Context.MODE_PRIVATE);
    }

    static Mode modeFor(SharedPreferences prefs, String packageName) {
        if (packageName == null || !prefs.getBoolean(RULES_ENABLED, false)) {
            return Mode.BUBBLE;
        }
        return storedMode(prefs, packageName);
    }

    static Mode storedMode(SharedPreferences prefs, String packageName) {
        return Mode.valueOf(prefs.getString("app." + packageName, Mode.BUBBLE.name()));
    }

    static boolean hasAppRules(SharedPreferences prefs) {
        return prefs.getAll().keySet().stream().anyMatch(key -> key.startsWith("app."));
    }

    static PointF positionFor(SharedPreferences prefs, int rotation) {
        int preset = prefs.getInt(POSITION, DEFAULT_POSITION);
        float x = preset == CUSTOM_POSITION ? prefs.getInt(POSITION_X, 100) / 100f : (preset % 3) / 2f;
        float y = preset == CUSTOM_POSITION ? prefs.getInt(POSITION_Y, 100) / 100f : (preset / 3) / 2f;
        switch (rotation) {
            case Surface.ROTATION_90: return new PointF(y, 1 - x);
            case Surface.ROTATION_180: return new PointF(1 - x, 1 - y);
            case Surface.ROTATION_270: return new PointF(1 - y, x);
            default: return new PointF(x, y);
        }
    }

    static void setMode(SharedPreferences prefs, String packageName, Mode mode) {
        String key = "app." + packageName;
        if (mode == Mode.BUBBLE) {
            prefs.edit().remove(key).apply();
        } else {
            prefs.edit().putString(key, mode.name()).apply();
        }
    }
}
