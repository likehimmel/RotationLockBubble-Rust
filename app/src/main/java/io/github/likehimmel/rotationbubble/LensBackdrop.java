package io.github.likehimmel.rotationbubble;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;

final class LensBackdrop extends View {
    private final LensMesh mesh = new LensMesh();
    private final Paint sampling = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final int[] screenLocation = new int[2];
    private final Runnable onUnavailable;
    private LensFrame pendingFrame;
    private Bitmap patch;
    private float[] vertices;
    private int depth;
    private int blur;
    private boolean square;

    LensBackdrop(Context context, Runnable onUnavailable) {
        super(context);
        this.onUnavailable = onUnavailable;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                int width = view.getWidth();
                int height = view.getHeight();
                if (square) outline.setRoundRect(0, 0, width, height, width * 0.23f);
                else outline.setOval(0, 0, width, height);
            }
        });
        setClipToOutline(true);
        setVisibility(INVISIBLE);
    }

    void setFrame(LensFrame frame) {
        clear();
        pendingFrame = frame;
        setVisibility(VISIBLE);
    }

    void setPatch(Bitmap bitmap) {
        if (pendingFrame != null) pendingFrame.recycle();
        pendingFrame = null;
        patch = bitmap;
        updateMesh();
        setVisibility(VISIBLE);
        invalidate();
    }

    boolean hasFrame() {
        return pendingFrame != null || patch != null;
    }

    void style(int depth, int blur, boolean square) {
        if (this.square != square) {
            this.square = square;
            invalidateOutline();
        }
        if (this.blur != blur && Build.VERSION.SDK_INT >= 31) {
            setRenderEffect(blur == 0 ? null : RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP));
        }
        this.blur = blur;
        this.depth = depth;
        updateMesh();
        invalidate();
    }

    void clear() {
        if (pendingFrame != null) pendingFrame.recycle();
        pendingFrame = null;
        // Canvas may still own the last drawn bitmap until its display list is replaced.
        patch = null;
        vertices = null;
        setVisibility(INVISIBLE);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (pendingFrame != null && getWidth() > 0 && getHeight() > 0) {
            getLocationOnScreen(screenLocation);
            try {
                patch = pendingFrame.crop(screenLocation[0], screenLocation[1], getWidth(), getHeight());
            } catch (IllegalArgumentException | IllegalStateException unavailable) {
                patch = null;
            } finally {
                pendingFrame.recycle();
                pendingFrame = null;
            }
            if (patch == null) {
                post(onUnavailable);
                return;
            }
            updateMesh();
        }
        if (patch != null && vertices != null) {
            canvas.drawBitmapMesh(patch, LensMesh.CELLS, LensMesh.CELLS, vertices, 0, null, 0, sampling);
        }
    }

    private void updateMesh() {
        if (patch == null || getWidth() <= 0) return;
        float radius = getWidth() * 0.5f;
        vertices = mesh.fill(0, 0, getWidth(), radius, radius, radius, depth);
    }
}
