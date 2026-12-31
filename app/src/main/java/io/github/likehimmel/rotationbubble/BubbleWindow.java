package io.github.likehimmel.rotationbubble;

import android.app.Activity;
import android.app.Dialog;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import static io.github.likehimmel.rotationbubble.RotationPreferences.*;

final class BubbleWindow extends Dialog {
    private final BubbleIcon icon;
    private final GradientDrawable background = new GradientDrawable();
    private final Window window;

    BubbleWindow(Context context, Runnable tapped) {
        this(context, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
        icon.setOnClickListener(view -> tapped.run());
    }

    BubbleWindow(Activity activity) {
        this(activity, WindowManager.LayoutParams.TYPE_APPLICATION);
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private BubbleWindow(Context context, int windowType) {
        super(context, R.style.BubbleWindowTheme);
        window = getWindow();
        window.setType(windowType);
        window.setFormat(PixelFormat.TRANSLUCENT);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setBackgroundDrawable(background);
        background.setColor(Color.TRANSPARENT);
        icon = new BubbleIcon(context);
        setContentView(icon, new ViewGroup.LayoutParams(-1, -1));
        setCancelable(false);
    }

    WindowManager.LayoutParams parameters() {
        return window.getAttributes();
    }

    void replayMotion() {
        icon.playMotion();
    }

    boolean slidesIn() {
        return window.getAttributes().windowAnimations != 0;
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
        params.windowAnimations = entranceAnimation(preferences);
        window.setAttributes(params);
        if (Build.VERSION.SDK_INT >= 31) window.setBackgroundBlurRadius(windowBlur);
        if (!isShowing()) show();
    }

    private static int entranceAnimation(SharedPreferences preferences) {
        if (number(preferences, BUBBLE_MOTION, 0, SLIDE_BUBBLE) != SLIDE_BUBBLE
                || !ValueAnimator.areAnimatorsEnabled()) return 0;
        // Translate the whole window, including Glass blur, without resizing its touch area.
        switch (number(preferences, SLIDE_EDGE, SLIDE_FROM_BOTTOM, SLIDE_FROM_RIGHT)) {
            case SLIDE_FROM_LEFT: return R.style.BubbleSlideLeft;
            case SLIDE_FROM_TOP: return R.style.BubbleSlideTop;
            case SLIDE_FROM_RIGHT: return R.style.BubbleSlideRight;
            default: return R.style.BubbleSlideBottom;
        }
    }

    static boolean blurAvailable(WindowManager manager) {
        return Build.VERSION.SDK_INT >= 31 && manager.isCrossWindowBlurEnabled();
    }

    static int blurPixels(int blurDp, float density) {
        return Math.min(150, Math.round(Math.max(0, blurDp) * density));
    }
}
