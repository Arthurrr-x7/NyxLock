package com.arthur.nyxlock;

import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * A rounded background in the middle of a view: frosted with Xiaomi's effects, glass with Liquid Glass.
 * Its look is fixed, so the clock's tint and sliders never change it.
 */
final class Plate extends Drawable {
    private final View view;
    private final int wide, high, round; // dp
    private final int blur; // of the glass
    private Pane pane;
    private final boolean widget; // widgets have their own Liquid Glass or Blend choice

    Plate(View view, int wide, int high, int round, int blur) {
        this(view, wide, high, round, blur, false);
    }

    Plate(View view, int wide, int high, int round, int blur, boolean widget) {
        this.widget = widget;
        this.blur = blur;
        this.view = view;
        this.wide = wide;
        this.high = high;
        this.round = round;
    }

    @Override
    public void draw(Canvas canvas) {
        float density = view.getResources().getDisplayMetrics().density;
        int w = Math.round(wide * density), h = Math.round(high * density);
        float radius = round * density;
        float left = (view.getWidth() - w) / 2f, top = (view.getHeight() - h) / 2f;
        float[] at = Stretch.place(view);
        float[] corner = {at[0] + left, at[1] + top};
        canvas.save();
        canvas.translate(left, top);
        if (widget ? !Widgets.blend : Liquid.on()) {
            if (pane == null) pane = shape(w, h, radius, density);
            pane.draw(canvas, corner, 0xFFFFFFFF, blur, widget ? 20 : 100, 90, 0); // widgets barely bend
        } else {
            frosted(canvas, corner, w, h, radius);
        }
        canvas.restore();
    }

    private static void frosted(Canvas canvas, float[] corner, int w, int h, float radius) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Backdrop.Soft soft = Backdrop.blurred(14);
        if (soft != null) {
            BitmapShader wall = new BitmapShader(soft.picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix m = new Matrix();
            m.setScale(Backdrop.SHRINK, Backdrop.SHRINK);
            m.postTranslate(-corner[0], -corner[1]);
            wall.setLocalMatrix(m);
            paint.setShader(wall);
            canvas.drawRoundRect(0, 0, w, h, radius, radius, paint);
            paint.setShader(null);
        }
        paint.setColor(0x33FFFFFF);
        canvas.drawRoundRect(0, 0, w, h, radius, radius, paint);
    }

    private static Pane shape(int w, int h, float radius, float density) {
        int[] cover = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                // distance to the straight middle part, which the corners are rounded around
                float dx = Math.max(0, Math.abs(x + 0.5f - w / 2f) - (w / 2f - radius));
                float dy = Math.max(0, Math.abs(y + 0.5f - h / 2f) - (h / 2f - radius));
                float inside = radius - (float) Math.hypot(dx, dy);
                cover[y * w + x] = (int) (Math.max(0, Math.min(1, inside + 0.5f)) * 255);
            }
        }
        return new Pane(cover, w, h, 0, 0, density, Pane.FULL);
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
