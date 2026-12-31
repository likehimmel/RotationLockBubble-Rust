package io.github.likehimmel.rotationbubble;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import static io.github.likehimmel.rotationbubble.RotationPreferences.*;

final class BubbleWindow extends Dialog {
    private final BubbleIcon icon;
    private final GradientDrawable background = new GradientDrawable();
    private final Window window;

    BubbleWindow(Context context, Runnable tapped) {
        super(context, R.style.BubbleWindowTheme);
        window = getWindow();
        window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
        window.setFormat(PixelFormat.TRANSLUCENT);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setBackgroundDrawable(background);
        background.setColor(Color.TRANSPARENT);
        icon = new BubbleIcon(context);
        icon.setOnClickListener(view -> tapped.run());
        setContentView(icon, new ViewGroup.LayoutParams(-1, -1));
        setCancelable(false);
    }

    WindowManager.LayoutParams parameters() {
        return window.getAttributes();
    }

    void update(SharedPreferences preferences, WindowManager.LayoutParams params, int target,
                int displayRotation, boolean holding) {
        boolean glass = preferences.getInt(THEME, 0) == 1;
        int blur = blurPixels(preferences.getInt(GLASS_BLUR, DEFAULT_BLUR_DP),
                getContext().getResources().getDisplayMetrics().density);
        int windowBlur = glass && blur > 0 && blurAvailable(window.getWindowManager()) ? blur : 0;
        boolean square = preferences.getInt(ICON, 0) == 2;
        icon.appearance(preferences, target, displayRotation, holding, windowBlur > 0);
        background.setCornerRadius(params.width * (square ? 0.23f : 0.5f));
        window.setAttributes(params);
        if (Build.VERSION.SDK_INT >= 31) window.setBackgroundBlurRadius(windowBlur);
        if (!isShowing()) show();
    }

    static boolean blurAvailable(WindowManager manager) {
        return Build.VERSION.SDK_INT >= 31 && manager.isCrossWindowBlurEnabled();
    }

    static int blurPixels(int blurDp, float density) {
        return Math.min(150, Math.round(Math.max(0, blurDp) * density));
    }
}
