package io.github.likehimmel.rotationbubble;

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
    private LinearGradient glassFill;
    private LinearGradient glassRim;

    BubbleIcon(Context context) {
        super(context);
        setContentDescription(context.getString(R.string.rotate));
    }

    void appearance(SharedPreferences preferences, int rotation) {
        appearance(preferences, rotation, Surface.ROTATION_0);
    }

    void appearance(SharedPreferences preferences, int rotation, int displayRotation) {
        background = preferences.getInt(RotationPreferences.BACKGROUND, RotationPreferences.DEFAULT_BACKGROUND);
        foreground = preferences.getInt(RotationPreferences.FOREGROUND, RotationPreferences.DEFAULT_FOREGROUND);
        icon = preferences.getInt(RotationPreferences.ICON, 0);
        if (preferences.getInt(RotationPreferences.THEME, 0) == 1) {
            glassFill = new LinearGradient(18, 3, 79, 95,
                    new int[]{glassColor(background, 0.51f, 192), glassColor(background, 0.09f, 183),
                            Color.argb(169, Color.red(background), Color.green(background), Color.blue(background))},
                    new float[]{0, 0.45f, 1}, Shader.TileMode.CLAMP);
            glassRim = new LinearGradient(18, 3, 79, 95, 0xd9ffffff, 0x38ffffff, Shader.TileMode.CLAMP);
        } else {
            glassFill = null;
            glassRim = null;
        }
        targetRotation = rotation;
        reverse = Math.floorMod(rotation - displayRotation, 4) == 3;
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
        if (icon == 1) {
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
