package io.github.likehimmel.rotationbubble;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Build;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.FrameLayout;

import static io.github.likehimmel.rotationbubble.RotationPreferences.*;

final class GlassPreview extends FrameLayout {
    private static final int[] COLORS = {0xff315ac9, 0xff4d386f, 0xff885b9d, 0xffd16a86, 0xffea925a};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path();
    private final SharedPreferences preferences;
    private final BubbleIcon bubble;
    private final float density;
    private final boolean canBlur;
    private final RenderNode blurredPattern;
    private int radius;

    GlassPreview(Context context, SharedPreferences preferences) {
        super(context);
        this.preferences = preferences;
        density = getResources().getDisplayMetrics().density;
        canBlur = BubbleWindow.blurAvailable(context.getSystemService(WindowManager.class));
        blurredPattern = Build.VERSION.SDK_INT >= 31 && canBlur ? new RenderNode("glass preview") : null;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        bubble = new BubbleIcon(context);
        int size = Math.round(Math.max(56, preferences.getInt(SIZE, 52)) * density);
        addView(bubble, new LayoutParams(size, size, Gravity.CENTER));
    }

    boolean canBlur() {
        return canBlur;
    }

    void update(int blurDp, int depth, int tint) {
        int nextRadius = Math.round(blurDp * density);
        if (Build.VERSION.SDK_INT >= 31 && blurredPattern != null && nextRadius != radius) {
            blurredPattern.setRenderEffect(nextRadius == 0 ? null
                    : RenderEffect.createBlurEffect(nextRadius, nextRadius, Shader.TileMode.CLAMP));
        }
        radius = nextRadius;
        bubble.glassPreview(preferences, canBlur && radius > 0, depth, tint);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        super.onSizeChanged(w, h, oldWidth, oldHeight);
        if (Build.VERSION.SDK_INT >= 31 && blurredPattern != null && w > 0 && h > 0) {
            blurredPattern.setPosition(0, 0, w, h);
            drawPattern(blurredPattern.beginRecording(w, h), w, h);
            blurredPattern.endRecording();
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        drawPattern(canvas, getWidth(), getHeight());
        if (Build.VERSION.SDK_INT >= 31 && blurredPattern != null && canvas.isHardwareAccelerated()
                && radius > 0 && blurredPattern.hasDisplayList()) {
            outline.rewind();
            if (preferences.getInt(ICON, 0) == 2) {
                float corner = bubble.getWidth() * 0.23f;
                outline.addRoundRect(bubble.getLeft(), bubble.getTop(), bubble.getRight(), bubble.getBottom(),
                        corner, corner, Path.Direction.CW);
            } else {
                outline.addCircle(bubble.getLeft() + bubble.getWidth() * 0.5f,
                        bubble.getTop() + bubble.getHeight() * 0.5f, bubble.getWidth() * 0.5f, Path.Direction.CW);
            }
            int saved = canvas.save();
            canvas.clipPath(outline);
            canvas.drawRenderNode(blurredPattern);
            canvas.restoreToCount(saved);
        }
        super.dispatchDraw(canvas);
    }

    private void drawPattern(Canvas canvas, int width, int height) {
        canvas.drawColor(COLORS[0]);
        int saved = canvas.save();
        canvas.rotate(-22, width * 0.5f, height * 0.5f);
        float stripe = width / 7f;
        for (int i = -2; i < 9; i++) {
            paint.setColor(COLORS[Math.floorMod(i, COLORS.length)]);
            canvas.drawRect(i * stripe, -width, (i + 1) * stripe, height + width, paint);
            paint.setColor(0x66fff5ff);
            canvas.drawRect(i * stripe + 2 * density, -width, i * stripe + 3 * density, height + width, paint);
        }
        canvas.restoreToCount(saved);
    }
}
