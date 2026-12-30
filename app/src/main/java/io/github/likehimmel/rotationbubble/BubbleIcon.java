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
    private final RectF reflection = new RectF(12, 12, 88, 88);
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
    private LinearGradient glassReflection;
    private float lens;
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
                preferences.getInt(THEME, 0) == 1, preferences.getInt(GLASS_LENS, DEFAULT_LENS),
                preferences.getInt(GLASS_TINT, DEFAULT_TINT));
    }

    void glassPreview(SharedPreferences preferences, boolean backdropBlur, int depth, int tint) {
        appearance(preferences, Surface.ROTATION_90, Surface.ROTATION_0, false, backdropBlur, true, depth, tint);
    }

    private void appearance(SharedPreferences preferences, int rotation, int displayRotation, boolean holding,
                            boolean backdropBlur, boolean glass, int depth, int tint) {
        background = preferences.getInt(RotationPreferences.BACKGROUND, RotationPreferences.DEFAULT_BACKGROUND);
        foreground = preferences.getInt(RotationPreferences.FOREGROUND, RotationPreferences.DEFAULT_FOREGROUND);
        icon = preferences.getInt(RotationPreferences.ICON, 0);
        lens = Math.max(-100, Math.min(100, depth)) / 100f;
        if (glass) {
            float strength = Math.abs(lens);
            int opacity = (backdropBlur ? 0 : 16) + Math.round((backdropBlur ? 2.55f : 2.39f) * tint);
            glassFill = new LinearGradient(12, 0, 88, 100,
                    glassColor(background, 0.18f * strength, opacity), glassColor(background, 0f, opacity),
                    Shader.TileMode.CLAMP);
            int light = Color.argb(Math.round(235 * strength), 255, 255, 255);
            int dark = Color.argb(Math.round(200 * strength), 15, 10, 35);
            glassRim = new LinearGradient(15, 9, 85, 91,
                    new int[]{lens < 0 ? dark : light, 0x00ffffff, lens < 0 ? light : dark},
                    new float[]{0.04f, 0.5f, 0.96f}, Shader.TileMode.CLAMP);
            // Raise the center on convex glass. On concave glass the center sits in shadow.
            glassLens = new RadialGradient(lens < 0 ? 62 : 34, lens < 0 ? 62 : 29, 76,
                    new int[]{lens < 0 ? dark : light, 0x00ffffff, lens < 0 ? light : dark},
                    new float[]{0f, 0.58f, 1f}, Shader.TileMode.CLAMP);
            glassReflection = new LinearGradient(8, 14, 50, 50,
                    light, 0x00ffffff, Shader.TileMode.CLAMP);
        } else {
            glassFill = null;
            glassRim = null;
            glassLens = null;
            glassReflection = null;
        }
        targetRotation = rotation;
        reverse = Math.floorMod(rotation - displayRotation, 4) == 3;
        String selectedLanguage = AppConfiguration.language(preferences);
        if (this.holding != holding || !selectedLanguage.equals(language)) {
            this.holding = holding;
            language = selectedLanguage;
            Context labels = AppConfiguration.localized(getContext(), preferences, false);
            setContentDescription(labels.getString(holding ? R.string.release_orientation : R.string.rotate));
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
        if (glassRim != null && lens != 0f) {
            paint.setShader(glassLens);
            drawShape(canvas);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(5.5f);
            paint.setShader(glassRim);
            if (icon == 2) canvas.drawRoundRect(3, 3, 97, 97, 22, 22, paint);
            else canvas.drawCircle(50, 50, 47, paint);
            if (lens < 0) canvas.rotate(180, 50, 50);
            paint.setStrokeWidth(2.8f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setShader(glassReflection);
            if (icon == 2) {
                canvas.drawLine(24, 12, 48, 12, paint);
                canvas.drawLine(12, 24, 12, 39, paint);
            } else {
                canvas.drawArc(reflection, 196, 73, false, paint);
            }
            if (lens < 0) canvas.rotate(-180, 50, 50);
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
