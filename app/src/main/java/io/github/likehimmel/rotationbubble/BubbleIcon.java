package io.github.likehimmel.rotationbubble;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Surface;
import android.view.View;

import static io.github.likehimmel.rotationbubble.RotationPreferences.*;

final class BubbleIcon extends View {
    private static final float ARC_RADIUS = 22;
    private static final float ARC_START = -96;
    private static final float ARC_SWEEP = 134;
    private static final long MOTION_DURATION_MS = 520;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF(50 - ARC_RADIUS, 50 - ARC_RADIUS, 50 + ARC_RADIUS, 50 + ARC_RADIUS);
    private final Path arrow = createArrowhead();
    private int background;
    private int foreground;
    private int icon;
    private int targetRotation;
    private int turns;
    private boolean holding;
    private boolean iconMotion;
    private boolean bubbleMotion;
    private boolean visibleForMotion;
    private int pulseColor;
    private ValueAnimator motion;
    private float motionProgress = 1f;
    private LinearGradient glassFill;
    private LinearGradient glassDepth;
    private int surfaceDepth;
    private final LinearGradient glassRim = new LinearGradient(15, 9, 85, 91,
            0x8affffff, 0x28130e28, Shader.TileMode.CLAMP);
    private String language;

    BubbleIcon(Context context) {
        super(context);
    }

    void appearance(SharedPreferences preferences, int rotation) {
        appearance(preferences, rotation, Surface.ROTATION_0, false, false);
    }

    void appearance(SharedPreferences preferences, int rotation, int displayRotation,
                    boolean holding, boolean backdropBlur) {
        appearance(preferences, rotation, displayRotation, holding, backdropBlur,
                preferences.getInt(THEME, 0) == 1,
                preferences.getInt(GLASS_TINT, DEFAULT_TINT), preferences.getInt(GLASS_DEPTH, DEFAULT_DEPTH));
    }

    void glassPreview(SharedPreferences preferences, boolean backdropBlur, int tint, int depth) {
        appearance(preferences, Surface.ROTATION_90, Surface.ROTATION_0, false, backdropBlur, true, tint, depth);
    }

    private void appearance(SharedPreferences preferences, int rotation, int displayRotation, boolean holding,
                            boolean backdropBlur, boolean glass, int tint, int depth) {
        background = preferences.getInt(RotationPreferences.BACKGROUND, RotationPreferences.DEFAULT_BACKGROUND);
        foreground = preferences.getInt(RotationPreferences.FOREGROUND, RotationPreferences.DEFAULT_FOREGROUND);
        int nextIcon = preferences.getInt(ICON, 0);
        int nextTurns = Math.floorMod(rotation - displayRotation, 4);
        boolean nextIconMotion = number(preferences, ICON_MOTION, 0, DYNAMIC_MOTION) == DYNAMIC_MOTION;
        boolean nextBubbleMotion = number(preferences, BUBBLE_MOTION, 0, DYNAMIC_MOTION) == DYNAMIC_MOTION;
        boolean motionChanged = iconMotion != nextIconMotion || bubbleMotion != nextBubbleMotion
                || nextIcon != icon || targetRotation != rotation || turns != nextTurns || this.holding != holding;
        icon = nextIcon;
        targetRotation = rotation;
        turns = nextTurns;
        iconMotion = nextIconMotion;
        bubbleMotion = nextBubbleMotion;
        if (bubbleMotion) pulseColor = Color.luminance(background) > 0.55f ? 0 : 0x00ffffff;
        if (glass) {
            int surfaceTint = Math.max(0, Math.min(100, tint));
            int opacity = (backdropBlur ? 0 : 16) + Math.round((backdropBlur ? 2.55f : 2.39f) * surfaceTint);
            glassFill = new LinearGradient(12, 0, 88, 100,
                    glassColor(background, 0.13f, opacity), glassColor(background, 0f, opacity),
                    Shader.TileMode.CLAMP);
            updateSurfaceDepth(Math.max(-100, Math.min(100, depth)));
        } else {
            glassFill = null;
        }
        String selectedLanguage = AppConfiguration.language(preferences);
        if (this.holding != holding || !selectedLanguage.equals(language)) {
            this.holding = holding;
            language = selectedLanguage;
            Context labels = AppConfiguration.localized(getContext(), preferences, false);
            setContentDescription(labels.getString(holding ? R.string.release_orientation : R.string.rotate));
        }
        if (motionChanged) playMotion();
        else invalidate();
    }

    void playMotion() {
        stopMotion();
        if (visibleForMotion && (bubbleMotion || (iconMotion && !holding)) && ValueAnimator.areAnimatorsEnabled()) {
            if (motion == null) {
                motion = ValueAnimator.ofFloat(0f, 1f);
                motion.setDuration(MOTION_DURATION_MS);
                motion.addUpdateListener(animation -> {
                    motionProgress = animation.getAnimatedFraction();
                    invalidate();
                });
            }
            motion.start();
        }
        invalidate();
    }

    private void stopMotion() {
        if (motion != null) motion.cancel();
        motionProgress = 1f;
    }

    @Override
    public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (visibleForMotion == visible) return;
        visibleForMotion = visible;
        if (visible) playMotion();
        else stopMotion();
    }

    @Override
    protected void onDetachedFromWindow() {
        visibleForMotion = false;
        stopMotion();
        super.onDetachedFromWindow();
    }

    private void updateSurfaceDepth(int depth) {
        if (surfaceDepth == depth) return;
        surfaceDepth = depth;
        if (depth == 0) {
            glassDepth = null;
            return;
        }
        int highlight = Color.argb(Math.round(Math.abs(depth) * 0.86f), 255, 255, 255);
        int shadow = Color.argb(Math.round(Math.abs(depth) * 0.65f), 0, 0, 0);
        // Shading is painted on the button face and never samples the background.
        glassDepth = new LinearGradient(28, 4, 72, 96,
                new int[]{depth > 0 ? highlight : shadow, Color.TRANSPARENT, depth > 0 ? shadow : highlight},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int save = canvas.save();
        canvas.scale(getWidth() / 100f, getHeight() / 100f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(background);
        paint.setShader(glassFill);
        drawShape(canvas);
        if (glassFill != null && glassDepth != null) {
            paint.setShader(glassDepth);
            drawShape(canvas);
        }
        if (bubbleMotion && motionProgress < 1f) {
            int alpha = Math.round(224f * motionProgress * (1f - motionProgress));
            paint.setShader(null);
            paint.setColor((alpha << 24) | pulseColor);
            drawShape(canvas);
        }
        if (glassFill != null) {
            paint.setColor(background);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f);
            paint.setShader(glassRim);
            if (icon == 2) canvas.drawRoundRect(1, 1, 99, 99, 22, 22, paint);
            else canvas.drawCircle(50, 50, 49, paint);
        }
        paint.setShader(null);
        paint.setColor(foreground);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(6.5f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        if (holding) {
            canvas.drawRoundRect(33, 46, 67, 73, 5, 5, paint);
            canvas.drawArc(40, 27, 60, 51, 180, 180, false, paint);
            canvas.drawLine(40, 39, 40, 46, paint);
            canvas.drawLine(60, 39, 60, 46, paint);
        } else if (icon == 1) {
            float remaining = iconMotion ? 1f - motionProgress : 0f;
            int signedTurns = turns == 3 ? -1 : turns;
            canvas.rotate(-targetRotation * 90f + signedTurns * 90f * remaining, 50, 50);
            canvas.drawRoundRect(38, 25, 62, 75, 6, 6, paint);
            canvas.drawLine(46, 65, 54, 65, paint);
        } else {
            if (turns == 3) canvas.scale(-1, 1, 50, 50);
            if (iconMotion && motionProgress < 1f) canvas.rotate(-180f * (1f - motionProgress), 50, 50);
            drawArrow(canvas);
            canvas.rotate(180, 50, 50);
            drawArrow(canvas);
        }
        canvas.restoreToCount(save);
    }

    private void drawShape(Canvas canvas) {
        if (icon == 2) canvas.drawRoundRect(0, 0, 100, 100, 23, 23, paint);
        else canvas.drawCircle(50, 50, 50, paint);
    }

    private void drawArrow(Canvas canvas) {
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawArc(arc, ARC_START, ARC_SWEEP, false, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawPath(arrow, paint);
    }

    private static int glassColor(int color, float white, int alpha) {
        return Color.argb(alpha, blend(Color.red(color), white), blend(Color.green(color), white),
                blend(Color.blue(color), white));
    }

    private static int blend(int component, float white) {
        return Math.round(component + (255 - component) * white);
    }

    private static Path createArrowhead() {
        // Place the head exactly on the arc's endpoint and point it along its tangent.
        double angle = Math.toRadians(ARC_START + ARC_SWEEP);
        float radialX = (float) Math.cos(angle);
        float radialY = (float) Math.sin(angle);
        float endX = 50 + ARC_RADIUS * radialX;
        float endY = 50 + ARC_RADIUS * radialY;
        float tangentX = -radialY;
        float tangentY = radialX;
        Path head = new Path();
        head.moveTo(endX + 8 * tangentX, endY + 8 * tangentY);
        head.lineTo(endX - 5 * tangentX + 7 * radialX, endY - 5 * tangentY + 7 * radialY);
        head.lineTo(endX - 5 * tangentX - 7 * radialX, endY - 5 * tangentY - 7 * radialY);
        head.close();
        return head;
    }
}
