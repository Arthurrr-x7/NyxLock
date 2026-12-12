package com.krishna.lockclock;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Display;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Moves and stretches the stock clock view with an animation matrix, so MIUI's own animations are untouched. */
final class ClockEditor {
    private static final int HOLD_MS = 300; // shorter than the stock long press, so ours wins on the clock

    private ViewGroup container;
    private SharedPreferences prefs;
    private float dx, dy, sx = 1, sy = 1;

    private View window;
    private Overlay overlay;
    private boolean replaying;
    private Runnable pending;
    private MotionEvent down;
    private int drag; // 0 none, 1 move, 2 resize
    private float lastX, lastY;
    private boolean swallow; // eat the rest of a gesture that closed edit mode
    private View applied;
    private Matrix appliedMatrix;

    private final ViewTreeObserver.OnPreDrawListener preDraw = () -> {
        try {
            apply();
            if (overlay != null && !lockScreenIdle()) stopEditing();
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
        return true;
    };

    void attach(ViewGroup c) {
        container = c;
        Context store = c.getContext().createDeviceProtectedStorageContext();
        prefs = store.getSharedPreferences("lockclock", Context.MODE_PRIVATE);
        dx = prefs.getFloat("dx", 0);
        dy = prefs.getFloat("dy", 0);
        sx = prefs.getFloat("sx", 1);
        sy = prefs.getFloat("sy", 1);
        c.getViewTreeObserver().removeOnPreDrawListener(preDraw);
        c.getViewTreeObserver().addOnPreDrawListener(preDraw);
        XposedBridge.log("LockClock: clock container attached, clock=" + describe(clock()));
    }

    private View clock() {
        if (container == null) return null;
        Object controller = XposedHelpers.getObjectField(container, "mMiuiClockController");
        if (controller == null) return null;
        Object v = XposedHelpers.getObjectField(controller, "mClockView");
        return v instanceof View ? (View) v : null;
    }

    private static String describe(View v) {
        return v == null ? "none" : v.getClass().getName() + " " + v.getWidth() + "x" + v.getHeight();
    }

    private boolean customised() {
        return dx != 0 || dy != 0 || sx != 1 || sy != 1;
    }

    /** Bounds of what the clock actually draws, in the clock view's own coordinates. */
    private RectF content(View clock) {
        RectF out = new RectF();
        collect(clock, 0, 0, clock, out);
        if (out.isEmpty()) out.set(0, 0, clock.getWidth(), clock.getHeight());
        return out;
    }

    private void collect(View v, float x, float y, View root, RectF out) {
        if (v.getVisibility() != View.VISIBLE || v.getAlpha() == 0) return;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                collect(ch, x + ch.getLeft() + ch.getTranslationX(), y + ch.getTop() + ch.getTranslationY(), root, out);
            }
        } else if (v.getWidth() > 0 && v.getHeight() > 0
                && !(v.getWidth() >= root.getWidth() * 0.98f && v.getHeight() >= root.getHeight() * 0.9f)) {
            out.union(x, y, x + v.getWidth(), y + v.getHeight()); // full-screen backgrounds are skipped above
        }
    }

    private Matrix matrix(RectF c) {
        Matrix m = new Matrix();
        m.setScale(sx, sy, c.centerX(), c.top);
        m.postTranslate(dx, dy);
        return m;
    }

    private void apply() {
        View clock = clock();
        if (clock == null) return;
        if (!customised()) {
            setMatrix(clock, null);
            return;
        }
        for (ViewParent p = clock.getParent(); p instanceof ViewGroup; p = p.getParent()) {
            ViewGroup g = (ViewGroup) p;
            if (g.getClipChildren()) g.setClipChildren(false);
            if (g == container) break;
        }
        setMatrix(clock, matrix(content(clock)));
    }

    /** setAnimationMatrix schedules a redraw, so calling it unchanged every frame would never let the screen idle. */
    private void setMatrix(View clock, Matrix m) {
        if (clock == applied && (m == null ? appliedMatrix == null : m.equals(appliedMatrix))) return;
        clock.setAnimationMatrix(m);
        applied = clock;
        appliedMatrix = m;
    }

    /** Clock bounds on screen, after our transform. */
    private RectF screenBounds() {
        View clock = clock();
        if (clock == null) return null;
        RectF r = content(clock);
        matrix(r).mapRect(r);
        int[] at = new int[2];
        container.getLocationOnScreen(at);
        r.offset(at[0] + clock.getLeft() + clock.getTranslationX(), at[1] + clock.getTop() + clock.getTranslationY());
        return r;
    }

    int adjustBottom(int bottom) {
        try {
            View clock = clock();
            if (clock == null || !customised() || bottom <= 0) return bottom;
            float top = content(clock).top;
            float moved = top + (bottom - top) * sy + dy;
            int max = (int) (container.getResources().getDisplayMetrics().heightPixels * 0.65f);
            return (int) Math.max(0, Math.min(moved, Math.max(max, bottom)));
        } catch (Throwable t) {
            XposedBridge.log(t);
            return bottom;
        }
    }

    private boolean lockScreenIdle() {
        if (container == null || !container.isShown()) return false;
        Display d = container.getDisplay();
        if (d == null || d.getState() != Display.STATE_ON) return false;
        KeyguardManager km = container.getContext().getSystemService(KeyguardManager.class);
        if (!km.isKeyguardLocked()) return false;
        float alpha = 1;
        for (Object v = container; v instanceof View; v = ((View) v).getParent()) alpha *= ((View) v).getAlpha();
        return alpha > 0.9f; // faded out while the shade or PIN screen is up
    }

    /** Returns true when the event belongs to us and MIUI must not see it. */
    boolean onTouch(View root, MotionEvent e) {
        if (replaying) return false;
        window = root;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) swallow = false;
        if (overlay != null) {
            if (lockScreenIdle()) {
                edit(e);
                return true;
            }
            stopEditing(); // never block touches once the lock screen is gone
        }
        if (swallow) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                cancelPending();
                boolean idle = lockScreenIdle();
                RectF r = screenBounds();
                XposedBridge.log("LockClock: touch " + (int) e.getRawX() + "," + (int) e.getRawY() + " idle=" + idle
                        + " clock=" + describe(clock()) + " bounds=" + (r == null ? "none" : r.toShortString()));
                if (!idle) return false;
                if (r == null || !r.contains(e.getRawX(), e.getRawY())) return false;
                down = MotionEvent.obtain(e);
                pending = this::startEditing;
                root.postDelayed(pending, HOLD_MS);
                return false;
            }
            case MotionEvent.ACTION_MOVE: {
                if (pending != null) {
                    int slop = ViewConfiguration.get(root.getContext()).getScaledTouchSlop();
                    if (Math.hypot(e.getRawX() - down.getRawX(), e.getRawY() - down.getRawY()) > slop) cancelPending();
                }
                return false;
            }
            default:
                cancelPending();
                return false;
        }
    }

    private void cancelPending() {
        if (pending != null && window != null) window.removeCallbacks(pending);
        pending = null;
    }

    private void startEditing() {
        pending = null;
        if (!lockScreenIdle() || !(window instanceof ViewGroup)) return;
        // Tell MIUI the finger is gone so its swipe and long-press handlers reset.
        MotionEvent cancel = MotionEvent.obtain(down);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        replaying = true;
        try {
            window.dispatchTouchEvent(cancel);
        } finally {
            replaying = false;
            cancel.recycle();
        }
        XposedBridge.log("LockClock: edit mode opened");
        overlay = new Overlay(window.getContext());
        ((ViewGroup) window).addView(overlay, new ViewGroup.LayoutParams(-1, -1));
        window.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        drag = 1; // the same finger can start dragging straight away
        lastX = down.getRawX();
        lastY = down.getRawY();
    }

    private void stopEditing() {
        final Overlay o = overlay;
        overlay = null;
        drag = 0;
        prefs.edit().putFloat("dx", dx).putFloat("dy", dy).putFloat("sx", sx).putFloat("sy", sy).apply();
        if (o != null) o.post(() -> ((ViewGroup) o.getParent()).removeView(o));
        if (container != null) container.requestLayout();
    }

    private void edit(MotionEvent e) {
        float x = e.getRawX(), y = e.getRawY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                RectF r = screenBounds();
                drag = 0;
                if (overlay.done.contains(x, y)) {
                    swallow = true;
                    stopEditing();
                    return;
                }
                if (overlay.reset.contains(x, y)) {
                    dx = dy = 0;
                    sx = sy = 1;
                } else if (Math.hypot(x - overlay.knobX, y - overlay.knobY) < overlay.dp(36)) {
                    drag = 2;
                } else if (r != null && r.contains(x, y)) {
                    drag = 1;
                }
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                RectF r = screenBounds();
                if (r == null) return;
                if (drag == 1) {
                    dx += x - lastX;
                    dy += y - lastY;
                } else if (drag == 2) {
                    // scaling is centred horizontally, so the right edge moves half of the width change
                    float w = r.width() / sx, h = r.height() / sy;
                    sx = clamp(sx + 2 * (x - lastX) / w, 0.3f, 1.6f);
                    sy = clamp(sy + (y - lastY) / h, 0.3f, 1.6f);
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                drag = 0;
                break;
        }
        lastX = x;
        lastY = y;
        apply();
        if (overlay != null) overlay.invalidate();
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private final class Overlay extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF done = new RectF(), reset = new RectF(); // screen coordinates
        float knobX, knobY;

        Overlay(Context c) {
            super(c);
        }

        float dp(float v) {
            return v * getResources().getDisplayMetrics().density;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            RectF r = screenBounds();
            if (r == null) return;
            int[] at = new int[2];
            getLocationOnScreen(at);
            canvas.translate(-at[0], -at[1]);
            int width = getResources().getDisplayMetrics().widthPixels;
            int height = getResources().getDisplayMetrics().heightPixels;

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(0xCCFFFFFF);
            canvas.drawRoundRect(r, dp(20), dp(20), paint);

            knobX = clamp(r.right, dp(20), width - dp(20));
            knobY = clamp(r.bottom, dp(20), height - dp(20));
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(knobX, knobY, dp(11), paint);

            float top = height - dp(150);
            reset.set(width / 2f - dp(110), top, width / 2f - dp(10), top + dp(44));
            done.set(width / 2f + dp(10), top, width / 2f + dp(110), top + dp(44));
            pill(canvas, reset, "Reset");
            pill(canvas, done, "Done");
        }

        private void pill(Canvas canvas, RectF r, String text) {
            paint.setColor(0xB3000000);
            canvas.drawRoundRect(r, r.height() / 2, r.height() / 2, paint);
            paint.setColor(0xFFFFFFFF);
            paint.setTextSize(dp(16));
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(text, r.centerX(), r.centerY() + dp(6), paint);
        }
    }
}
