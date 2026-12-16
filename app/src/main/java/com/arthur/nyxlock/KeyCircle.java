package com.arthur.nyxlock;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

/** A see-through circle behind one number, brighter while it is pressed. */
final class KeyCircle extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private float radius;
    private boolean pressed;
    private Shader edge;
    private float edgeX, edgeY, edgeRadius;

    private final View view;
    private PinLook look = new PinLook();
    private Pane pane;
    private int paneSize;

    void setLook(PinLook next) {
        if (next.encode().equals(look.encode())) return;
        look = next;
        invalidateSelf();
    }

    KeyCircle(View view, float radius, float density) {
        this.view = view;
        this.radius = radius;
        this.density = density;
    }

    /** Keys move while the pad slides in, so the size follows them instead of being fixed once. */
    void setRadius(float next) {
        if (Math.abs(next - radius) < 0.5f) return;
        radius = next;
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        float x = getBounds().exactCenterX(), y = getBounds().exactCenterY();
        if (look.on) {
            Backdrop.refresh(view.getContext());
            int size = Math.round(radius * 2);
            if (size < 4) return;
            if (size != paneSize) {
                paneSize = size;
                pane = new Pane(PinLook.circle(size), size, size, 0, 0, density, Pane.FULL);
            }
            float[] at = Stretch.place(view);
            float[] corner = {at[0] + (x - radius) * at[2], at[1] + (y - radius) * at[3], at[2], at[3]};
            canvas.save();
            canvas.translate(x - radius, y - radius);
            boolean drawn = pane.draw(canvas, corner, 0xFFFFFFFF, look.blur, look.bend, look.clear, look.tint);
            canvas.restore();
            if (drawn) {
                if (pressed) {
                    paint.setShader(null);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(0x66FFFFFF);
                    canvas.drawCircle(x, y, radius, paint);
                }
                return;
            }
        }
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(pressed ? 0x73FFFFFF : 0x26FFFFFF);
        canvas.drawCircle(x, y, radius, paint);
        if (!Liquid.on()) return;
        // the light along a glass edge: bright top left and bottom right, faint between
        if (edge == null || x != edgeX || y != edgeY || radius != edgeRadius) {
            edgeX = x;
            edgeY = y;
            edgeRadius = radius;
            edge = new LinearGradient(x - radius * 0.7f, y - radius * 0.7f, x + radius * 0.7f, y + radius * 0.7f,
                    new int[]{0xB3FFFFFF, 0x14FFFFFF, 0x80FFFFFF}, null, Shader.TileMode.CLAMP);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.2f * density);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(edge);
        canvas.drawCircle(x, y, radius - 0.6f * density, paint);
        paint.setShader(null);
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
