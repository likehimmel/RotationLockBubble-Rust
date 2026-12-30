package io.github.likehimmel.rotationbubble;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Surface;
import android.view.View;

import static io.github.likehimmel.rotationbubble.RotationPreferences.*;

final class BubbleIcon extends View {
    private static final float ARC_RADIUS = 22;
    private static final float ARC_START = -96;
    private static final float ARC_SWEEP = 134;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF(50 - ARC_RADIUS, 50 - ARC_RADIUS, 50 + ARC_RADIUS, 50 + ARC_RADIUS);
    private final Path arrow = createArrowhead();
    private int background;
    private int foreground;
    private int icon;
    private int targetRotation;
    private boolean reverse;
    private boolean holding;
    private LinearGradient glassFill;
    private LinearGradient glassRim;
    private RadialGradient glassLens;

    BubbleIcon(Context context) {
        super(context);
        setContentDescription(context.getString(R.string.rotate));
    }

    void appearance(SharedPreferences preferences, int rotation) {
        appearance(preferences, rotation, Surface.ROTATION_0, false, false);
    }

    void appearance(SharedPreferences preferences, int rotation, int displayRotation,
                    boolean holding, boolean backdropBlur) {
        background = preferences.getInt(RotationPreferences.BACKGROUND, RotationPreferences.DEFAULT_BACKGROUND);
        foreground = preferences.getInt(RotationPreferences.FOREGROUND, RotationPreferences.DEFAULT_FOREGROUND);
        icon = preferences.getInt(RotationPreferences.ICON, 0);
        if (preferences.getInt(THEME, 0) == 1) {
            int tint = preferences.getInt(GLASS_TINT, DEFAULT_TINT);
            float lens = preferences.getInt(GLASS_LENS, DEFAULT_LENS) / 100f;
            int opacity = (backdropBlur ? 13 : 30) + Math.round(2.05f * tint);
            glassFill = new LinearGradient(18, 3, 79, 95,
                    new int[]{glassColor(background, 0.21f * lens, Math.min(255, opacity + 12)),
                            glassColor(background, 0.04f, opacity), glassColor(background, 0f, Math.max(0, opacity - 8))},
                    new float[]{0, 0.45f, 1}, Shader.TileMode.CLAMP);
            glassRim = new LinearGradient(18, 3, 79, 95,
                    Color.argb(Math.round(62 + 153 * lens), 255, 255, 255),
                    Color.argb(Math.round(22 + 53 * lens), 188, 174, 215), Shader.TileMode.CLAMP);
            glassLens = new RadialGradient(50, 45, 63,
                    new int[]{0x00ffffff, 0x00ffffff, Color.argb(Math.round(88 * lens), 240, 234, 255),
                            Color.argb(Math.round(36 * lens), 0, 0, 0)},
                    new float[]{0, 0.50f, 0.81f, 1}, Shader.TileMode.CLAMP);
        } else {
            glassFill = null;
            glassRim = null;
            glassLens = null;
        }
        targetRotation = rotation;
        reverse = Math.floorMod(rotation - displayRotation, 4) == 3;
        if (this.holding != holding) {
            this.holding = holding;
            setContentDescription(getContext().getString(holding ? R.string.release_orientation : R.string.rotate));
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int save = canvas.save();
        canvas.scale(getWidth() / 100f, getHeight() / 100f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(background);
        paint.setShader(glassFill);
        drawShape(canvas);
        if (glassRim != null) {
            paint.setShader(glassLens);
            drawShape(canvas);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.2f);
            paint.setShader(glassRim);
            drawShape(canvas);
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
            canvas.rotate(-targetRotation * 90f, 50, 50);
            canvas.drawRoundRect(38, 25, 62, 75, 6, 6, paint);
            canvas.drawLine(46, 65, 54, 65, paint);
        } else {
            if (reverse) canvas.scale(-1, 1, 50, 50);
            drawArrow(canvas);
            canvas.rotate(180, 50, 50);
            drawArrow(canvas);
        }
        canvas.restoreToCount(save);
    }

    private void drawShape(Canvas canvas) {
        if (icon == 2) canvas.drawRoundRect(2, 2, 98, 98, 23, 23, paint);
        else canvas.drawCircle(50, 50, 48, paint);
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
