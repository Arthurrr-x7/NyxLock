package com.krishna.lockclock;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XposedBridge;

/** "Move clock" button inside Xiaomi's editor, and the drag/resize screen it opens over the preview. */
final class EditorOverlay extends View {
    private static final String TAG = "lockclock_button";

    private final Layout layout;
    private final Class<?> clockType;
    private final ViewGroup decor;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF done = new RectF(), reset = new RectF(), cancel = new RectF(); // screen coordinates
    private float knobX, knobY, lastX, lastY;
    private int drag; // 0 none, 1 move, 2 resize

    static void attach(Activity activity, Class<?> clockType) {
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        if (decor.findViewWithTag(TAG) != null) return;
        Layout layout = new Layout();
        layout.load(activity);
        // keeps the preview matching the saved layout, also after the editor rebuilds it
        decor.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                layout.apply(find(decor, clockType));
            } catch (Throwable t) {
                XposedBridge.log(t);
            }
            return true;
        });

        float d = activity.getResources().getDisplayMetrics().density;
        TextView button = new TextView(activity);
        button.setTag(TAG);
        button.setText("Move clock");
        button.setTextColor(0xFFFFFFFF);
        button.setTextSize(14);
        button.setPadding((int) (16 * d), (int) (8 * d), (int) (16 * d), (int) (8 * d));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xCC000000);
        bg.setCornerRadius(40 * d);
        bg.setStroke((int) d, 0x66FFFFFF);
        button.setBackground(bg);
        button.setElevation(20 * d);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        lp.topMargin = (int) (44 * d);
        lp.rightMargin = (int) (12 * d);
        decor.addView(button, lp);
        button.setOnClickListener(v -> {
            List<View> pieces = find(decor, clockType);
            XposedBridge.log("LockClock: editor clock layers: " + pieces.size());
            if (Layout.union(pieces) == null) {
                Toast.makeText(activity, "Open Customise so the clock is on screen", Toast.LENGTH_SHORT).show();
                return;
            }
            EditorOverlay overlay = new EditorOverlay(activity, layout, clockType, decor);
            overlay.setElevation(30 * d);
            decor.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        });
    }

    private static List<View> find(View root, Class<?> clockType) {
        List<View> out = new ArrayList<>();
        collect(root, clockType, out);
        return out;
    }

    private static void collect(View v, Class<?> clockType, List<View> out) {
        if (v.getVisibility() != VISIBLE) return;
        if (clockType.isInstance(v)) {
            out.add(v);
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), clockType, out);
        }
    }

    private EditorOverlay(Context c, Layout layout, Class<?> clockType, ViewGroup decor) {
        super(c);
        this.layout = layout;
        this.clockType = clockType;
        this.decor = decor;
    }

    /** Where the transformed clock is on screen, including the editor's preview scaling. */
    private RectF bounds() {
        RectF all = new RectF();
        List<View> pieces = find(decor, clockType);
        RectF shared = Layout.union(pieces);
        if (shared == null) return null;
        for (View v : pieces) {
            RectF r = Layout.content(v);
            if (r.isEmpty()) continue;
            if (v.getAnimationMatrix() != null) v.getAnimationMatrix().mapRect(r);
            Matrix toScreen = new Matrix();
            v.transformMatrixToGlobal(toScreen);
            toScreen.mapRect(r);
            all.union(r);
        }
        return all.isEmpty() ? null : all;
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getRawX(), y = e.getRawY();
        RectF r = bounds();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                drag = 0;
                if (done.contains(x, y)) {
                    close(true);
                } else if (cancel.contains(x, y)) {
                    close(false);
                } else if (reset.contains(x, y)) {
                    layout.reset();
                } else if (Math.hypot(x - knobX, y - knobY) < dp(36)) {
                    drag = 2;
                } else if (r != null && r.contains(x, y)) {
                    drag = 1;
                }
                break;
            case MotionEvent.ACTION_MOVE: {
                List<View> pieces = find(decor, clockType);
                if (r == null || pieces.isEmpty()) break;
                if (drag == 1) {
                    View v = pieces.get(0);
                    Matrix toScreen = new Matrix(), toView = new Matrix();
                    v.transformMatrixToGlobal(toScreen);
                    if (toScreen.invert(toView)) {
                        float[] delta = {x - lastX, y - lastY};
                        toView.mapVectors(delta);
                        layout.dx += delta[0] / v.getWidth();
                        layout.dy += delta[1] / v.getHeight();
                    }
                } else if (drag == 2) {
                    // scaling is centred horizontally, so the right edge moves half of the width change
                    layout.sx = clamp(layout.sx + 2 * (x - lastX) / (r.width() / layout.sx), 0.3f, 1.6f);
                    layout.sy = clamp(layout.sy + (y - lastY) / (r.height() / layout.sy), 0.3f, 1.6f);
                }
                break;
            }
            default:
                drag = 0;
        }
        lastX = x;
        lastY = y;
        layout.apply(find(decor, clockType));
        invalidate();
        return true;
    }

    private void close(boolean keep) {
        if (keep) {
            boolean ok = false;
            try {
                ok = layout.save(getContext());
            } catch (Throwable t) {
                XposedBridge.log(t);
            }
            Toast.makeText(getContext(), ok ? "Clock layout saved" : "Could not save, check the module log",
                    Toast.LENGTH_SHORT).show();
        } else {
            layout.load(getContext());
        }
        decor.invalidate();
        post(() -> decor.removeView(this));
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int[] at = new int[2];
        getLocationOnScreen(at);
        canvas.translate(-at[0], -at[1]);
        float width = getWidth(), height = getHeight();

        RectF r = bounds();
        if (r != null) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(0xCCFFFFFF);
            canvas.drawRoundRect(r, dp(20), dp(20), paint);
            knobX = clamp(r.right, dp(20), width - dp(20));
            knobY = clamp(r.bottom, dp(20), height - dp(20));
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(knobX, knobY, dp(11), paint);
        }
        float top = height - dp(120);
        cancel.set(width / 2 - dp(160), top, width / 2 - dp(60), top + dp(44));
        reset.set(width / 2 - dp(50), top, width / 2 + dp(50), top + dp(44));
        done.set(width / 2 + dp(60), top, width / 2 + dp(160), top + dp(44));
        pill(canvas, cancel, "Cancel");
        pill(canvas, reset, "Reset");
        pill(canvas, done, "Done");
    }

    private void pill(Canvas canvas, RectF r, String text) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE6000000);
        canvas.drawRoundRect(r, r.height() / 2, r.height() / 2, paint);
        paint.setColor(0xFFFFFFFF);
        paint.setTextSize(dp(16));
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(text, r.centerX(), r.centerY() + dp(6), paint);
    }
}
