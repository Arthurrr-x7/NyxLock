package com.arthur.nyxlock;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** A see-through circle behind one number, brighter while it is pressed. */
final class KeyCircle extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float radius, density;
    private boolean pressed;

    KeyCircle(float radius, float density) {
        this.radius = radius;
        this.density = density;
    }

    @Override
    public void draw(Canvas canvas) {
        float x = getBounds().exactCenterX(), y = getBounds().exactCenterY();
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(pressed ? 0x73FFFFFF : 0x26FFFFFF);
        canvas.drawCircle(x, y, radius, paint);
        if (!Liquid.on()) return;
        // the light along a glass edge: bright top left and bottom right, faint between
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.2f * density);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(new LinearGradient(x - radius * 0.7f, y - radius * 0.7f, x + radius * 0.7f, y + radius * 0.7f,
                new int[]{0xB3FFFFFF, 0x14FFFFFF, 0x80FFFFFF}, null, Shader.TileMode.CLAMP));
        canvas.drawCircle(x, y, radius - 0.6f * density, paint);
    }

    @Override
    public boolean isStateful() {
        return true;
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean now = false;
        for (int s : state) now |= s == android.R.attr.state_pressed;
        if (now == pressed) return false;
        pressed = now;
        invalidateSelf();
        return true;
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
