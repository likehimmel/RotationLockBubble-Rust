package io.github.likehimmel.rotationbubble;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Window;
import android.view.WindowManager;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import java.util.function.Consumer;

import static io.github.likehimmel.rotationbubble.RotationPreferences.*;

final class BubbleWindow extends Dialog {
    private final BubbleIcon icon;
    private final LensBackdrop lens;
    private final GradientDrawable background = new GradientDrawable();
    private final Window window;
    private int windowBlur;
    private OverlayCaptureExclusion exclusion;
    private boolean liveWindow;
    private ViewTreeObserver.OnPreDrawListener liveLayout;
    private Runnable startCapture;

    BubbleWindow(Context context, Runnable tapped) {
        super(context, R.style.BubbleWindowTheme);
        window = getWindow();
        window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
        window.setFormat(PixelFormat.TRANSLUCENT);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setBackgroundDrawable(background);
        background.setColor(Color.TRANSPARENT);
        FrameLayout layers = new FrameLayout(context);
        lens = new LensBackdrop(context, this::updateWindowBlur);
        layers.addView(lens, new FrameLayout.LayoutParams(-1, -1));
        icon = new BubbleIcon(context);
        icon.setOnClickListener(view -> tapped.run());
        layers.addView(icon, new FrameLayout.LayoutParams(-1, -1));
        setContentView(layers);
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
        windowBlur = glass && blur > 0 && blurAvailable(window.getWindowManager()) ? blur : 0;
        boolean square = preferences.getInt(ICON, 0) == 2;
        lens.style(preferences.getInt(GLASS_LENS, DEFAULT_LENS), lens.hasFrame() ? blur : 0, square);
        icon.appearance(preferences, target, displayRotation, holding, windowBlur > 0 || lens.hasFrame());
        background.setCornerRadius(params.width * (square ? 0.23f : 0.5f));
        window.setAttributes(params);
        updateWindowBlur();
        if (!isShowing()) show();
    }

    void setLensFrame(LensFrame frame) {
        lens.setFrame(frame);
    }

    void clearLensFrame() {
        lens.clear();
    }

    void startLiveAfterLayout(Consumer<Rect> ready) {
        stopLiveWindow();
        liveLayout = () -> {
            if (icon.getWidth() <= 0 || icon.getHeight() <= 0) return true;
            icon.getViewTreeObserver().removeOnPreDrawListener(liveLayout);
            liveLayout = null;
            if (Build.VERSION.SDK_INT >= 31 && Build.VERSION.SDK_INT < 36) {
                exclusion = OverlayCaptureExclusion.tryEnable(window.getDecorView());
            }
            if (exclusion == null && Build.VERSION.SDK_INT < 34) {
                icon.post(() -> ready.accept(null));
                return true;
            }
            // In addition to excluding our own layer, prevent it from ever becoming a mirror input.
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            liveWindow = true;
            startCapture = () -> {
                startCapture = null;
                if (isShowing() && liveWindow) ready.accept(lensRegion());
            };
            icon.postDelayed(startCapture, 90);
            return true;
        };
        icon.getViewTreeObserver().addOnPreDrawListener(liveLayout);
        icon.invalidate();
    }

    Rect lensRegion() {
        int[] position = new int[2];
        icon.getLocationOnScreen(position);
        return new Rect(position[0], position[1], position[0] + icon.getWidth(), position[1] + icon.getHeight());
    }

    void setLivePatch(Bitmap patch) {
        lens.setPatch(patch);
        updateWindowBlur();
    }

    void stopLiveWindow() {
        if (liveLayout != null) {
            icon.getViewTreeObserver().removeOnPreDrawListener(liveLayout);
            liveLayout = null;
        }
        if (startCapture != null) {
            icon.removeCallbacks(startCapture);
            startCapture = null;
        }
        if (Build.VERSION.SDK_INT >= 31 && exclusion != null) {
            exclusion.close();
            exclusion = null;
        }
        if (liveWindow) {
            liveWindow = false;
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    @Override public void dismiss() {
        stopLiveWindow();
        clearLensFrame();
        super.dismiss();
    }

    private void updateWindowBlur() {
        if (Build.VERSION.SDK_INT >= 31) window.setBackgroundBlurRadius(lens.hasFrame() ? 0 : windowBlur);
    }

    static boolean blurAvailable(WindowManager manager) {
        return Build.VERSION.SDK_INT >= 31 && manager.isCrossWindowBlurEnabled();
    }

    static int blurPixels(int blurDp, float density) {
        return Math.min(150, Math.round(Math.max(0, blurDp) * density));
    }
}
