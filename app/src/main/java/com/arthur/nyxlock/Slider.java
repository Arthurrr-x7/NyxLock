package com.arthur.nyxlock;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;

/**
 * A HyperOS slider: one thick capsule that fills up, with a small white dot at the end of the fill.
 * It draws and tracks its own value, so it does not depend on how a particular ROM's SeekBar
 * hands its progress to a custom drawable (which left the fill stuck at one end).
 */
final class Slider extends View {
    interface Listener {
        /** The value moved; {@code fromUser} is false for changes made with {@link #set}. */
        void onChange(int value, boolean fromUser);

        /** The finger lifted. */
        void onDone();
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final int max;
    private int value;
    private Listener listener;
    private boolean dragging;

    Slider(Context context, int max, int value, Listener listener) {
        super(context);
        this.density = context.getResources().getDisplayMetrics().density;
        this.max = Math.max(1, max);
        this.value = Math.max(0, Math.min(this.max, value));
        this.listener = listener;
        setMinimumHeight((int) (40 * density));
        setClickable(true);
    }

    int value() {
        return value;
    }

    void set(int next) {
        next = Math.max(0, Math.min(max, next));
        if (next == value) return;
        value = next;
        invalidate();
        if (listener != null) listener.onChange(value, false);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int wanted = (int) (40 * density);
        int h = MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY
                ? MeasureSpec.getSize(heightSpec)
                : MeasureSpec.getMode(heightSpec) == MeasureSpec.AT_MOST
                ? Math.min(wanted, MeasureSpec.getSize(heightSpec)) : wanted;
        setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), widthSpec), h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth() - getPaddingLeft() - getPaddingRight();
        float h = Math.min(30 * density, getHeight());
        float left = getPaddingLeft(), top = (getHeight() - h) / 2f, r = h / 2f;
        if (w <= h) return;
        paint.setColor(0x29FFFFFF);
        canvas.drawRoundRect(left, top, left + w, top + h, r, r, paint);
        // never shorter than it is tall, so the end stays round at zero
        float end = left + h + (w - h) * value / max;
        paint.setColor(0xFF3482FF);
        canvas.drawRoundRect(left, top, end, top + h, r, r, paint);
        paint.setColor(0xFFFFFFFF);
        canvas.drawCircle(end - r, top + r, 5 * density, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                // the sheet around this must not take the sideways drag for its own
                ViewParent parent = getParent();
                if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                track(e.getX());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) track(e.getX());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    dragging = false;
                    if (listener != null) listener.onDone();
                }
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    /** The dot sits one radius inside the fill's end, so the finger maps onto that same line. */
    private void track(float x) {
        float w = getWidth() - getPaddingLeft() - getPaddingRight();
        float h = Math.min(30 * density, getHeight());
        if (w <= h) return;
        float fraction = (x - getPaddingLeft() - h / 2f) / (w - h);
        int next = Math.round(Math.max(0f, Math.min(1f, fraction)) * max);
        if (next == value) return;
        value = next;
        invalidate();
        if (listener != null) listener.onChange(value, true);
    }
}
