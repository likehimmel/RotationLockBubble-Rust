package io.github.likehimmel.rotationbubble;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

final class BubbleIcon extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF(28, 28, 72, 72);
    private final Path arrow = new Path();
    private int background;
    private int foreground;
    private int icon;
    private int direction;

    BubbleIcon(Context context) {
        super(context);
        setContentDescription(context.getString(R.string.rotate));
    }

    void appearance(SharedPreferences preferences, int rotation) {
        background = preferences.getInt(RotationPreferences.BACKGROUND, RotationPreferences.DEFAULT_BACKGROUND);
        foreground = preferences.getInt(RotationPreferences.FOREGROUND, RotationPreferences.DEFAULT_FOREGROUND);
        icon = preferences.getInt(RotationPreferences.ICON, 0);
        direction = rotation;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int save = canvas.save();
        canvas.scale(getWidth() / 100f, getHeight() / 100f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(background);
        if (icon == 2) {
            canvas.drawRoundRect(2, 2, 98, 98, 23, 23, paint);
        } else {
            canvas.drawCircle(50, 50, 48, paint);
        }
        paint.setColor(foreground);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(6);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        if (icon == 1) {
            canvas.rotate(direction * 90f, 50, 50);
            canvas.drawRoundRect(38, 25, 62, 75, 6, 6, paint);
            canvas.drawLine(46, 65, 54, 65, paint);
        } else {
            if (direction == 3) canvas.scale(-1, 1, 50, 50);
            canvas.drawArc(arc, -48, 285, false, paint);
            arrow.reset();
            arrow.moveTo(28, 25);
            arrow.lineTo(38, 32);
            arrow.lineTo(27, 41);
            canvas.drawPath(arrow, paint);
        }
        canvas.restoreToCount(save);
    }
}
