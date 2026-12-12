package com.krishna.lockclock;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XposedBridge;

/**
 * Selection box drawn over the clock in Xiaomi's editor: drag inside to move, drag the corner handle
 * to resize, "Aa" for font and width. Nothing is saved until the editor's own Apply.
 */
final class EditorOverlay extends View {
    private static final String TAG = "lockclock_overlay";
    private static WeakReference<EditorOverlay> current = new WeakReference<>(null);

    private final Layout layout = new Layout();
    private final Class<?> clockType;
    private final ViewGroup decor;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF lastDrawn = new RectF();
    private View panel;
    private SeekBar widthBar;
    private int drag; // 0 none, 1 move, 2 resize, 3 font button
    private boolean moving, passThrough, dirty, snapX, snapY;
    private float downX, downY, lastX, lastY, rawDx, rawDy;

    static void attach(Activity activity, Class<?> clockType) {
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        View old = decor.findViewWithTag(TAG);
        if (old != null) {
            current = new WeakReference<>((EditorOverlay) old);
            return;
        }
        EditorOverlay overlay = new EditorOverlay(activity, clockType, decor);
        overlay.setTag(TAG);
        overlay.layout.load(activity);
        overlay.setElevation(overlay.dp(30));
        decor.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        current = new WeakReference<>(overlay);
        decor.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                overlay.layout.apply(overlay.pieces());
                RectF now = overlay.screenBox();
                if (now == null) now = new RectF();
                if (!now.equals(overlay.lastDrawn)) overlay.invalidate(); // only on change, so the screen can idle
            } catch (Throwable t) {
                XposedBridge.log(t);
            }
            return true;
        });
    }

    /** Called when the editor's Apply runs. */
    static void commit() {
        EditorOverlay o = current.get();
        if (o == null || !o.dirty) return;
        try {
            boolean ok = o.layout.save(o.getContext());
            XposedBridge.log("LockClock: saved on apply=" + ok + " " + o.layout.encode());
            o.dirty = !ok;
        } catch (Throwable t) {
            XposedBridge.log("LockClock: save failed: " + t);
        }
    }

    private EditorOverlay(Context c, Class<?> clockType, ViewGroup decor) {
        super(c);
        this.clockType = clockType;
        this.decor = decor;
    }

    private List<View> pieces() {
        List<View> out = new ArrayList<>();
        collect(decor, out);
        return out;
    }

    private void collect(View v, List<View> out) {
        if (v.getVisibility() != VISIBLE || v.getAlpha() == 0) return;
        if (clockType.isInstance(v)) {
            // skip the neighbouring templates peeking in from the sides of the carousel
            Rect seen = new Rect();
            if (v.getGlobalVisibleRect(seen) && seen.width() > decor.getWidth() / 3) out.add(v);
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
        }
    }

    /** Maps the first clock layer's layout coordinates to the screen, including the preview scaling. */
    private static Matrix toScreen(View layer) {
        Matrix m = new Matrix();
        layer.transformMatrixToGlobal(m);
        float[] o = Layout.origin(layer);
        m.preTranslate(-o[0], -o[1]);
        return m;
    }

    private RectF screenBox() {
        List<View> pieces = pieces();
        if (pieces.isEmpty()) return null;
        RectF box = Layout.parts(pieces).box;
        if (box == null) return null;
        RectF r = layout.transform(box, pieces.get(0));
        toScreen(pieces.get(0)).mapRect(r);
        r.inset(-dp(10), -dp(8));
        return r;
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private float[] handle(RectF r) {
        return new float[]{Math.min(r.right, getWidth() - dp(20)), Math.min(r.bottom, getHeight() - dp(20))};
    }

    private float[] fontButton(RectF r) {
        return new float[]{Math.max(r.left, dp(20)), Math.min(r.bottom, getHeight() - dp(20))};
    }

    private static boolean near(float x, float y, float[] p, float radius) {
        return Math.hypot(x - p[0], y - p[1]) < radius;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (passThrough) return false;
        float x = e.getRawX(), y = e.getRawY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                // second way to catch Apply, in case the editor's method names differ
                if (hitsApply(decor, x, y)) {
                    commit();
                    return false;
                }
                RectF r = screenBox();
                if (r == null) return false;
                if (near(x, y, handle(r), dp(28))) drag = 2;
                else if (near(x, y, fontButton(r), dp(24))) drag = 3;
                else if (r.contains(x, y)) drag = 1;
                else return false; // everything else belongs to the editor
                moving = false;
                downX = lastX = x;
                downY = lastY = y;
                rawDx = layout.dx;
                rawDy = layout.dy;
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!moving) {
                    if (Math.hypot(x - downX, y - downY) < ViewConfiguration.get(getContext()).getScaledTouchSlop()) return true;
                    moving = true;
                }
                if (drag == 1) move(x - lastX, y - lastY);
                if (drag == 2) resize(x - lastX, y - lastY);
                lastX = x;
                lastY = y;
                break;
            }
            case MotionEvent.ACTION_UP:
                if (!moving && drag == 3) togglePanel();
                if (!moving && drag == 1) tapThrough(e.getX(), e.getY()); // a plain tap still opens Xiaomi's sheet
                // fall through
            default:
                drag = 0;
                snapX = snapY = false;
        }
        invalidate();
        return true;
    }

    private void tapThrough(float x, float y) {
        passThrough = true;
        long now = android.os.SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent e = MotionEvent.obtain(now, now, action, x, y, 0);
            decor.dispatchTouchEvent(e);
            e.recycle();
        }
        passThrough = false;
    }

    private static boolean hitsApply(View v, float x, float y) {
        if (v.getVisibility() != VISIBLE) return false;
        if (v instanceof TextView && "Apply".contentEquals(((TextView) v).getText())) {
            Rect r = new Rect();
            return v.getGlobalVisibleRect(r) && r.contains((int) x, (int) y);
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (hitsApply(g.getChildAt(i), x, y)) return true;
        }
        return false;
    }

    /** Drags the clock, holding it on the centre lines when it gets close. */
    private void move(float screenX, float screenY) {
        List<View> pieces = pieces();
        if (pieces.isEmpty()) return;
        View layer = pieces.get(0);
        RectF box = Layout.parts(pieces).box;
        Matrix inverse = new Matrix();
        if (box == null || !toScreen(layer).invert(inverse)) return;
        float[] delta = {screenX, screenY};
        inverse.mapVectors(delta);
        rawDx += delta[0] / layer.getWidth();
        rawDy += delta[1] / layer.getHeight();

        float[] o = Layout.origin(layer);
        float centreDx = (o[0] + layer.getWidth() / 2f - box.centerX()) / layer.getWidth();
        float centreDy = (o[1] + layer.getHeight() / 2f - box.top - layout.sy * box.height() / 2) / layer.getHeight();
        boolean nowX = Math.abs(rawDx - centreDx) < 0.025f, nowY = Math.abs(rawDy - centreDy) < 0.015f;
        if (nowX && !snapX || nowY && !snapY) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        snapX = nowX;
        snapY = nowY;
        layout.dx = snapX ? centreDx : rawDx;
        layout.dy = snapY ? centreDy : rawDy;
        changed();
    }

    private void resize(float screenX, float screenY) {
        RectF r = screenBox();
        if (r == null) return;
        r.inset(dp(10), dp(8));
        // the box is scaled around its top centre, so the right edge moves half of the width change
        layout.sx = clamp(layout.sx + 2 * screenX / (r.width() / layout.sx), 0.3f, 1.6f);
        layout.sy = clamp(layout.sy + screenY / (r.height() / layout.sy), 0.3f, 1.6f);
        if (widthBar != null) widthBar.setProgress(Math.round(layout.sx * 100) - 30);
        changed();
    }

    private void changed() {
        dirty = true;
        layout.apply(pieces());
        invalidate();
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private TextView chip(String text, View.OnClickListener click) {
        TextView t = new TextView(getContext());
        t.setText(text);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);
        t.setPadding((int) dp(14), (int) dp(9), (int) dp(14), (int) dp(9));
        t.setBackground(round(0x33FFFFFF, 20));
        t.setOnClickListener(click);
        return t;
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private void togglePanel() {
        if (panel != null) {
            decor.removeView(panel);
            panel = null;
            widthBar = null;
            return;
        }
        LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) dp(16), (int) dp(14), (int) dp(16), (int) dp(24));
        box.setBackground(round(0xF2141414, 24));
        box.setClickable(true);

        LinearLayout fonts = new LinearLayout(getContext());
        for (int i = 0; i < Layout.FONT_NAMES.length; i++) {
            final int index = i;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = (int) dp(8);
            fonts.addView(chip(Layout.FONT_NAMES[i], v -> {
                layout.font = index;
                changed();
            }), lp);
        }
        HorizontalScrollView scroll = new HorizontalScrollView(getContext());
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(fonts);
        box.addView(scroll);

        TextView label = new TextView(getContext());
        label.setText("Width");
        label.setTextColor(0xB3FFFFFF);
        label.setPadding(0, (int) dp(14), 0, (int) dp(4));
        box.addView(label);
        widthBar = new SeekBar(getContext());
        widthBar.setMax(130); // 30% to 160%
        widthBar.setProgress(Math.round(layout.sx * 100) - 30);
        widthBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (!fromUser) return;
                layout.sx = (value + 30) / 100f;
                changed();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
        box.addView(widthBar, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout buttons = new LinearLayout(getContext());
        buttons.setGravity(Gravity.END);
        buttons.setPadding(0, (int) dp(12), 0, 0);
        buttons.addView(chip("Reset", v -> {
            layout.reset();
            widthBar.setProgress(70);
            changed();
        }));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = (int) dp(8);
        buttons.addView(chip("Close", v -> togglePanel()), lp);
        box.addView(buttons);

        box.setElevation(dp(40));
        decor.addView(box, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        panel = box;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        RectF r = screenBox();
        lastDrawn.setEmpty();
        if (r == null) return;
        lastDrawn.set(r);
        float[] handle = handle(r), font = fontButton(r);
        int[] at = new int[2];
        getLocationOnScreen(at);
        canvas.translate(-at[0], -at[1]);

        float radius = dp(18);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(dp(1.5f));
        paint.setColor(0xCCFFFFFF);
        canvas.drawRoundRect(r, radius, radius, paint);
        paint.setStrokeWidth(dp(5)); // the thick corner arc to drag
        paint.setColor(0xFFFFFFFF);
        canvas.drawArc(r.right - 2 * radius, r.bottom - 2 * radius, r.right, r.bottom, 5, 80, false, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xCC000000);
        canvas.drawCircle(font[0], font[1], dp(14), paint);
        paint.setColor(0xFFFFFFFF);
        paint.setTextSize(dp(13));
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("Aa", font[0], font[1] + dp(5), paint);

        List<View> pieces = pieces();
        if ((snapX || snapY) && !pieces.isEmpty()) {
            float[] o = Layout.origin(pieces.get(0));
            RectF screen = new RectF(o[0], o[1], o[0] + pieces.get(0).getWidth(), o[1] + pieces.get(0).getHeight());
            toScreen(pieces.get(0)).mapRect(screen);
            paint.setStrokeWidth(dp(1));
            paint.setColor(0xFFFFD60A);
            if (snapX) canvas.drawLine(screen.centerX(), screen.top, screen.centerX(), screen.bottom, paint);
            if (snapY) canvas.drawLine(screen.left, screen.centerY(), screen.right, screen.centerY(), paint);
        }
    }
}
