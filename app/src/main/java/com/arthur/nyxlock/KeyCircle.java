package com.arthur.nyxlock;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;

/**
 * A frosted circle behind one PIN number. It samples nothing: what shows through is the keyguard's own
 * blurred wallpaper, live and the right way up.
 */
final class KeyCircle extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private float radius, press; // press: 0 at rest, 1 held
    private boolean pressed;
    private PinLook look = new PinLook();
    private ValueAnimator fade;
    private Shader rim;
    private String rimFor;

    KeyCircle(float radius, float density) {
        this.radius = radius;
        this.density = density;
    }

    void setRadius(float next) {
        if (Math.abs(next - radius) < 0.5f) return;
        radius = next;
        invalidateSelf();
    }

    void setLook(PinLook next) {
        if (next.encode().equals(look.encode())) return;
        look = next;
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        float x = getBounds().exactCenterX(), y = getBounds().exactCenterY();
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        float rest = look.frost / 100f, held = Math.max(0.38f, rest);
        paint.setColor(white(rest + (held - rest) * press));
        canvas.drawCircle(x, y, radius, paint);
        String key = x + " " + y + " " + look.rim;
        if (!key.equals(rimFor)) {
            rimFor = key;
            int bright = white(look.rim / 100f), faint = white(look.rim / 100f * 0.3f);
            // angles run clockwise from the right: bright at bottom right (45) and top left (225)
            rim = new SweepGradient(x, y, new int[]{faint, bright, faint, faint, bright, faint, faint},
                    new float[]{0, 0.125f, 0.3f, 0.45f, 0.625f, 0.8f, 1});
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(density);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(rim);
        canvas.drawCircle(x, y, radius - density / 2, paint);
        paint.setShader(null);
    }

    private static int white(float alpha) {
        return Math.round(Math.max(0, Math.min(1, alpha)) * 255) << 24 | 0xFFFFFF;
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
        if (fade != null) fade.cancel();
        fade = ValueAnimator.ofFloat(press, now ? 1 : 0);
        fade.setDuration(now ? 60 : 220);
        fade.addUpdateListener(a -> {
            press = (float) a.getAnimatedValue();
            invalidateSelf();
        });
        fade.start();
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
