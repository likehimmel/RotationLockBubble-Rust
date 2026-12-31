package io.github.likehimmel.rotationbubble;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.WindowMetrics;

import static io.github.likehimmel.rotationbubble.RotationPreferences.*;

final class BubbleWindow extends Dialog {
    // Rows follow the persisted edge order and columns are entrance, exit, or both.
    private static final int[][] SLIDE_STYLES = {
            {R.style.BubbleSlideLeft, R.style.BubbleExitLeft, R.style.BubbleSlideBothLeft},
            {R.style.BubbleSlideBottom, R.style.BubbleExitBottom, R.style.BubbleSlideBothBottom},
            {R.style.BubbleSlideTop, R.style.BubbleExitTop, R.style.BubbleSlideBothTop},
            {R.style.BubbleSlideRight, R.style.BubbleExitRight, R.style.BubbleSlideBothRight}
    };
    private final BubbleIcon icon;
    private final GradientDrawable background = new GradientDrawable();
    private final Window window;
    private boolean slidingIn;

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
        return slidingIn;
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
        boolean systemAnimations = ValueAnimator.areAnimatorsEnabled();
        slidingIn = systemAnimations && number(preferences, BUBBLE_MOTION, 0, SLIDE_BUBBLE) == SLIDE_BUBBLE;
        boolean slidingOut = systemAnimations && preferences.getBoolean(BUBBLE_SLIDE_OUT, false);
        params.windowAnimations = slidingIn || slidingOut
                ? slideAnimationStyle(slideEdge(preferences, params), slidingIn, slidingOut) : 0;
        window.setAttributes(params);
        if (Build.VERSION.SDK_INT >= 31) window.setBackgroundBlurRadius(windowBlur);
        if (!isShowing()) show();
    }

    static int slideAnimationStyle(int edge, boolean slidingIn, boolean slidingOut) {
        int motion = (slidingIn ? 1 : 0) | (slidingOut ? 2 : 0);
        return motion == 0 ? 0 : SLIDE_STYLES[edge][motion - 1];
    }

    private int slideEdge(SharedPreferences preferences, WindowManager.LayoutParams params) {
        WindowManager manager = window.getWindowManager();
        Rect screen;
        Rect safeArea;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowMetrics metrics = manager.getCurrentWindowMetrics();
            screen = metrics.getBounds();
            Insets insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(params.getFitInsetsTypes());
            safeArea = new Rect(screen.left + insets.left, screen.top + insets.top,
                    screen.right - insets.right, screen.bottom - insets.bottom);
        } else {
            DisplayMetrics metrics = new DisplayMetrics();
            manager.getDefaultDisplay().getMetrics(metrics);
            safeArea = screen = new Rect(0, 0, metrics.widthPixels, metrics.heightPixels);
        }
        Rect destination = new Rect();
        Gravity.apply(params.gravity, params.width, params.height, safeArea, params.x, params.y, destination);
        Gravity.applyDisplay(params.gravity, safeArea, destination);
        int cornerGravity = usesAdaptivePosition(preferences) ? params.gravity : Gravity.NO_GRAVITY;
        int preferred = number(preferences, SLIDE_EDGE, SLIDE_AUTOMATIC, SLIDE_AUTOMATIC);
        return nearestSlideEdge(screen, destination, cornerGravity, preferred);
    }

    // The distance array uses the persisted edge order: left, bottom, top, right.
    static int nearestSlideEdge(Rect screen, Rect destination, int cornerGravity, int preferred) {
        int[] distances = {
                destination.left - screen.left, screen.bottom - destination.bottom,
                destination.top - screen.top, screen.right - destination.right
        };
        int candidates = (1 << SLIDE_AUTOMATIC) - 1;
        if (cornerGravity != Gravity.NO_GRAVITY) {
            int horizontal = (cornerGravity & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT
                    ? SLIDE_FROM_RIGHT : SLIDE_FROM_LEFT;
            int vertical = (cornerGravity & Gravity.VERTICAL_GRAVITY_MASK) == Gravity.BOTTOM
                    ? SLIDE_FROM_BOTTOM : SLIDE_FROM_TOP;
            if (preferred == horizontal || preferred == vertical) return preferred;
            candidates = (1 << horizontal) | (1 << vertical);
        }
        int nearest = SLIDE_FROM_LEFT;
        int closest = Integer.MAX_VALUE;
        for (int edge = SLIDE_FROM_LEFT; edge <= SLIDE_FROM_RIGHT; edge++) {
            if ((candidates & (1 << edge)) == 0) continue;
            int distance = Math.max(0, distances[edge]);
            if (distance < closest || (distance == closest && edge == preferred)) {
                nearest = edge;
                closest = distance;
            }
        }
        return nearest;
    }

    static boolean blurAvailable(WindowManager manager) {
        return Build.VERSION.SDK_INT >= 31 && manager.isCrossWindowBlurEnabled();
    }

    static int blurPixels(int blurDp, float density) {
        return Math.min(150, Math.round(Math.max(0, blurDp) * density));
    }
}
