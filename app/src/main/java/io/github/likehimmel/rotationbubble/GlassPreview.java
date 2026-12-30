package io.github.likehimmel.rotationbubble;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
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
    private final LensMesh lens = new LensMesh();
    private final Paint sampling = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final SharedPreferences preferences;
    private final BubbleIcon bubble;
    private final float density;
    private final boolean canBlur;
    private final RenderNode blurredPattern;
    private Bitmap backdrop;
    private float[] vertices;
    private int sampleLeft;
    private int sampleTop;
    private int padding;
    private int radius;
    private int depth;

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
        int nextRadius = BubbleWindow.blurPixels(blurDp, density);
        if (Build.VERSION.SDK_INT >= 31 && blurredPattern != null && nextRadius != radius) {
            blurredPattern.setRenderEffect(nextRadius == 0 ? null
                    : RenderEffect.createBlurEffect(nextRadius, nextRadius, Shader.TileMode.CLAMP));
        }
        radius = nextRadius;
        this.depth = depth;
        bubble.glassPreview(preferences, canBlur && radius > 0, tint);
        updateMesh();
        invalidate();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (!changed && backdrop != null) return;
        if (bubble.getWidth() == 0 || getWidth() == 0 || getHeight() == 0) return;
        padding = Math.round(40 * density);
        int size = bubble.getWidth() + padding * 2;
        sampleLeft = bubble.getLeft() - padding;
        sampleTop = bubble.getTop() - padding;
        backdrop = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas sample = new Canvas(backdrop);
        sample.translate(-sampleLeft, -sampleTop);
        drawPattern(sample, getWidth(), getHeight());
        outline.rewind();
        if (preferences.getInt(ICON, 0) == 2) {
            float corner = bubble.getWidth() * 0.23f;
            outline.addRoundRect(bubble.getLeft(), bubble.getTop(), bubble.getRight(), bubble.getBottom(),
                    corner, corner, Path.Direction.CW);
        } else {
            outline.addCircle(bubble.getLeft() + bubble.getWidth() * 0.5f,
                    bubble.getTop() + bubble.getHeight() * 0.5f, bubble.getWidth() * 0.5f, Path.Direction.CW);
        }
        updateMesh();
    }

    private void updateMesh() {
        if (backdrop == null || bubble.getWidth() == 0) return;
        float half = bubble.getWidth() * 0.5f;
        vertices = lens.fill(sampleLeft, sampleTop, backdrop.getWidth(), bubble.getLeft() + half,
                bubble.getTop() + half, half, depth);
        if (Build.VERSION.SDK_INT >= 31 && blurredPattern != null && radius > 0) {
            int size = backdrop.getWidth();
            blurredPattern.setPosition(sampleLeft, sampleTop, sampleLeft + size, sampleTop + size);
            Canvas recording = blurredPattern.beginRecording(size, size);
            recording.translate(-sampleLeft, -sampleTop);
            drawMesh(recording);
            blurredPattern.endRecording();
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        drawPattern(canvas, getWidth(), getHeight());
        if (backdrop != null && (depth != 0 || (canBlur && radius > 0))) {
            int saved = canvas.save();
            canvas.clipPath(outline);
            if (Build.VERSION.SDK_INT >= 31 && blurredPattern != null && canvas.isHardwareAccelerated()
                    && radius > 0 && blurredPattern.hasDisplayList()) {
                canvas.drawRenderNode(blurredPattern);
            } else {
                drawMesh(canvas);
            }
            canvas.restoreToCount(saved);
        }
        super.dispatchDraw(canvas);
    }

    private void drawMesh(Canvas canvas) {
        canvas.drawBitmapMesh(backdrop, LensMesh.CELLS, LensMesh.CELLS, vertices, 0, null, 0, sampling);
    }

    private void drawPattern(Canvas canvas, int width, int height) {
        canvas.drawColor(COLORS[0]);
        int saved = canvas.save();
        canvas.rotate(-22, width * 0.5f, height * 0.5f);
        float stripe = Math.max(1, width / 15f);
        for (int i = -10; i < 25; i++) {
            paint.setColor(COLORS[Math.floorMod(i, COLORS.length)]);
            canvas.drawRect(i * stripe, -width, (i + 1) * stripe, height + width, paint);
            paint.setColor(0x66fff5ff);
            canvas.drawRect(i * stripe + 2 * density, -width, i * stripe + 3 * density, height + width, paint);
        }
        paint.setColor(0x55fbf1ff);
        for (int y = -height; y < 2 * height; y += Math.max(1, Math.round(9 * density))) {
            canvas.drawRect(-width, y, 2 * width, y + density, paint);
        }
        canvas.restoreToCount(saved);
    }
}
