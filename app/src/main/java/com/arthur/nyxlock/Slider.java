package com.arthur.nyxlock;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.widget.SeekBar;

/** A HyperOS slider: one thick capsule that fills up, with a small white dot at the end of the fill. */
final class Slider extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    private Slider(float density) {
        this.density = density;
    }

    static void style(SeekBar bar) {
        float d = bar.getResources().getDisplayMetrics().density;
        bar.setProgressDrawable(new Slider(d));
        bar.setProgressTintList(null);
        bar.setThumb(null);
        bar.setSplitTrack(false);
        bar.setBackground(null); // no ripple circle around a knob that is not there
        bar.setMinHeight((int) (30 * d));
        bar.setMaxHeight((int) (30 * d));
        bar.setPadding(0, (int) (5 * d), 0, (int) (5 * d));
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        float h = b.height(), r = h / 2;
        paint.setColor(0x29FFFFFF);
        canvas.drawRoundRect(b.left, b.top, b.right, b.bottom, r, r, paint);
        // never shorter than it is tall, so the end stays round at zero
        float end = b.left + h + (b.width() - h) * getLevel() / 10000f;
        paint.setColor(0xFF3482FF);
        canvas.drawRoundRect(b.left, b.top, end, b.bottom, r, r, paint);
        paint.setColor(0xFFFFFFFF);
        canvas.drawCircle(end - r, b.top + r, 5 * density, paint);
    }

    @Override
    protected boolean onLevelChange(int level) {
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
