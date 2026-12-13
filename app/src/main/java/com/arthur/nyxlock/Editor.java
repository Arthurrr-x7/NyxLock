package com.arthur.nyxlock;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

import de.robv.android.xposed.XposedBridge;

/**
 * Uses the editor's own box around the time: it follows the clock, can be dragged, and gets a corner
 * handle for resizing. A plain tap still opens Xiaomi's sheet. Changes are saved when the finger lifts.
 */
final class Editor extends View {
    private static final int NONE = 0, PENDING = 1, MOVE = 2, RESIZE = 3;
    private static final String STOCK_BOX = "com.miui.keyguard.editor.view.KgFrame";
    private static WeakReference<Editor> current = new WeakReference<>(null);

    private final Activity activity;
    private final ViewGroup decor;
    private final Class<?> clockType;
    final Layout layout = new Layout();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF frame = new RectF(), digitsOnScreen = new RectF(); // screen coordinates
    private boolean stockBox; // the frame is Xiaomi's own box, so we only draw the handle
    private boolean fixed;    // a designed style: it can only be moved
    /** Per box: the bounds the editor laid out, then the bounds we last gave it. */
    private final WeakHashMap<View, Rect[]> boxes = new WeakHashMap<>();
    private String entry; // the style to go back to if Cancel is tapped
    private int mode;
    private float downX, downY, lastX, lastY, rawDx, rawDy;
    private boolean snapX, snapY; // the clock is being held on a centre line
    private boolean replaying;

    static void attach(Activity activity, Class<?> clockType) {
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        Editor editor = of(activity);
        if (editor == null) {
            editor = new Editor(activity, decor, clockType);
            editor.setElevation(editor.dp(20));
            decor.addView(editor, new FrameLayout.LayoutParams(-1, -1));
            XposedBridge.log("NyxLock: editor attached to " + activity.getClass().getSimpleName());
        }
        current = new WeakReference<>(editor);
    }

    static Editor current() {
        return current.get();
    }

    static Editor of(Activity activity) {
        View v = activity.getWindow().getDecorView().findViewWithTag("nyxlock_editor");
        return v instanceof Editor ? (Editor) v : null;
    }

    private Editor(Activity activity, ViewGroup decor, Class<?> clockType) {
        super(activity);
        this.activity = activity;
        this.decor = decor;
        this.clockType = clockType;
        setTag("nyxlock_editor");
        entry = Layout.read(activity);
        layout.decode(entry);
        decor.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                refresh();
            } catch (Throwable t) {
                XposedBridge.log(t);
            }
            return true;
        });
    }

    /** Called when the editor writes its template, so Apply always stores our style too. */
    void commit() {
        entry = layout.encode();
        layout.save(activity);
    }

    /** Called by the controls in Xiaomi's sheet. */
    void changed() {
        refresh();
        layout.save(activity);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private static Matrix toScreen(View v) {
        Matrix m = new Matrix();
        v.transformMatrixToGlobal(m);
        return m;
    }

    /** The clock layers in the preview being edited; neighbouring previews sit off to the side. */
    private List<Layout.Digit> digits() {
        List<Layout.Digit> out = new ArrayList<>();
        int screen = getResources().getDisplayMetrics().widthPixels;
        for (Layout.Digit d : Layout.find(decor, clockType)) {
            float[] centre = {d.piece.getWidth() / 2f, d.piece.getHeight() / 2f};
            toScreen(d.piece).mapPoints(centre);
            if (centre[0] > 0 && centre[0] < screen) out.add(d);
        }
        return out;
    }

    /** Where the digits would be without our changes, within their clock layer's screen position. */
    private static RectF untouched(RectF box, View piece) {
        float[] o = Layout.origin(piece);
        RectF r = new RectF(box);
        r.offset(-o[0], -o[1]);
        toScreen(piece).mapRect(r);
        return r;
    }

    private void refresh() {
        layout.apply(Layout.find(decor, clockType));
        List<Layout.Digit> digits = digits();
        RectF box = Layout.union(digits);
        fixed = box != null && digits.get(0).fixed;
        View fonts = decor.findViewWithTag(FontSection.TAG);
        if (fonts != null && (fonts.getVisibility() == GONE) != fixed) fonts.setVisibility(fixed ? GONE : VISIBLE);
        RectF nextFrame = new RectF(), nextDigits = new RectF();
        boolean nextStock = false;
        List<View> stock = new ArrayList<>();
        findBoxes(decor, stock);
        // the full screen preview has an Exit button and should show nothing of ours
        boolean preview = hasShownText(decor, "Exit");
        if (preview || stock.isEmpty()) restoreBoxes();
        if (box != null && fixed && !preview && !stock.isEmpty()) {
            View piece = digits.get(0).piece;
            RectF content = untouched(box, piece);
            float[] shift = {layout.dx * piece.getWidth(), layout.dy * piece.getHeight()};
            toScreen(piece).mapVectors(shift);
            nextDigits.set(content);
            nextDigits.offset(shift[0], shift[1]);
            // every box around a part of the style moves with it
            for (View v : stock) {
                RectF to = laidOut(v);
                if (!RectF.intersects(to, content)) continue;
                to.offset(shift[0], shift[1]);
                place(v, to);
                nextFrame.union(to);
                nextStock = true;
            }
            if (!nextStock) {
                nextFrame.set(nextDigits);
                nextFrame.inset(-dp(10), -dp(8));
            }
        } else if (box != null && !preview && !stock.isEmpty()) {
            View piece = digits.get(0).piece;
            RectF changed = new RectF(box);
            Matrix m = new Matrix();
            m.setScale(layout.sx, layout.sy, box.centerX(), box.top);
            m.postTranslate(layout.dx * piece.getWidth(), layout.dy * piece.getHeight());
            m.mapRect(changed);
            RectF before = untouched(box, piece);
            nextDigits = untouched(changed, piece);

            View time = boxAround(stock, before);
            if (time != null) {
                nextFrame.set(nextDigits);
                nextFrame.inset(-dp(12), -dp(8));
                place(time, nextFrame);
                nextStock = true;
            } else {
                nextFrame.set(nextDigits);
                nextFrame.inset(-dp(10), -dp(8));
            }
            // the date's own box follows the date
            List<View> dates = Layout.dates(digits);
            float[] dateBy = dates.isEmpty() ? null : layout.dateShift(dates, box, piece);
            for (View date : dates) {
                float[] o = Layout.origin(date);
                RectF dateBefore = untouched(new RectF(o[0], o[1], o[0] + date.getWidth(), o[1] + date.getHeight()), piece);
                View dateBox = boxAround(stock, dateBefore);
                if (dateBox == null || dateBox == time) continue;
                float[] shift = layout.moved() ? dateBy.clone() : new float[2];
                toScreen(piece).mapVectors(shift);
                RectF to = laidOut(dateBox);
                to.offset(shift[0], shift[1]);
                place(dateBox, to);
            }
        }
        if (!nextFrame.equals(frame) || nextStock != stockBox) {
            frame.set(nextFrame);
            stockBox = nextStock;
            invalidate();
        }
        digitsOnScreen.set(nextDigits);
    }

    private static boolean hasShownText(View v, String text) {
        if (v.getVisibility() != VISIBLE || v.getAlpha() == 0) return false;
        if (v instanceof TextView) return text.contentEquals(((TextView) v).getText()) && v.isShown();
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (hasShownText(g.getChildAt(i), text)) return true;
        }
        return false;
    }

    /** Gives every box back the bounds the editor chose. */
    private void restoreBoxes() {
        for (java.util.Map.Entry<View, Rect[]> e : boxes.entrySet()) {
            Rect r = e.getValue()[0];
            e.getKey().setLeftTopRightBottom(r.left, r.top, r.right, r.bottom);
        }
        boxes.clear();
    }

    /** The editor only opens its sheet for the clock's original spot, so a tap is repeated there. */
    private void tapOriginal(float x, float y) {
        List<Layout.Digit> digits = digits();
        RectF box = Layout.union(digits);
        if (box == null) return;
        View piece = digits.get(0).piece;
        RectF spot = untouched(box, piece);
        float[] tap = {spot.centerX(), spot.centerY()};
        if (fixed) {
            float[] shift = {layout.dx * piece.getWidth(), layout.dy * piece.getHeight()};
            toScreen(piece).mapVectors(shift);
            tap = new float[]{x - shift[0], y - shift[1]};
        }
        restoreBoxes();
        long now = android.os.SystemClock.uptimeMillis();
        int[] window = new int[2];
        decor.getLocationOnScreen(window);
        replaying = true;
        try {
            for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
                MotionEvent e = MotionEvent.obtain(now, now, action,
                        tap[0] - window[0], tap[1] - window[1], 0);
                activity.dispatchTouchEvent(e);
                e.recycle();
            }
        } finally {
            replaying = false;
        }
    }

    private static void findBoxes(View v, List<View> out) {
        if (v.getVisibility() != VISIBLE || v.getAlpha() == 0) return;
        if (v.getClass().getName().equals(STOCK_BOX)) {
            out.add(v);
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) findBoxes(g.getChildAt(i), out);
        }
    }

    /** The box the editor drew around this spot: the one covering most of it. */
    private View boxAround(List<View> stock, RectF spot) {
        View best = null;
        float bestArea = spot.width() * spot.height() * 0.3f;
        for (View v : stock) {
            RectF r = laidOut(v);
            if (!r.intersect(spot)) continue;
            float area = r.width() * r.height();
            if (area > bestArea) {
                best = v;
                bestArea = area;
            }
        }
        return best;
    }

    /** The bounds the editor gave the box, on screen, ignoring where we moved it since. */
    private RectF laidOut(View v) {
        Rect now = new Rect(v.getLeft(), v.getTop(), v.getRight(), v.getBottom());
        Rect[] state = boxes.get(v);
        if (state == null || !now.equals(state[1])) {
            state = new Rect[]{now, now};
            boxes.put(v, state);
        }
        RectF r = new RectF(state[0]);
        if (v.getParent() instanceof View) toScreen((View) v.getParent()).mapRect(r);
        return r;
    }

    /** Changes the box's real bounds, so it can also be tapped where it is now. */
    private void place(View v, RectF screen) {
        if (!(v.getParent() instanceof View)) return;
        Matrix back = new Matrix();
        if (!toScreen((View) v.getParent()).invert(back)) return;
        RectF r = new RectF(screen);
        back.mapRect(r);
        Rect bounds = new Rect();
        r.round(bounds);
        boxes.get(v)[1] = bounds;
        if (v.getLeft() != bounds.left || v.getTop() != bounds.top || v.getRight() != bounds.right
                || v.getBottom() != bounds.bottom) {
            v.setLeftTopRightBottom(bounds.left, bounds.top, bounds.right, bounds.bottom);
        }
    }

    private float[] handle() {
        return new float[]{clamp(frame.right, dp(24), getWidth() - dp(24)),
                clamp(frame.bottom, dp(24), getHeight() - dp(48))};
    }

    /** Sees every touch before the editor does. Returns true to keep it from the editor. */
    boolean onActivityTouch(MotionEvent e) {
        if (replaying) return false;
        float x = e.getRawX(), y = e.getRawY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                mode = NONE;
                downX = lastX = x;
                downY = lastY = y;
                rawDx = layout.dx;
                rawDy = layout.dy;
                snapX = snapY = false;
                if (frame.isEmpty()) return false;
                float[] h = handle();
                if (!fixed && Math.hypot(x - h[0], y - h[1]) < dp(30)) mode = RESIZE;
                else if (frame.contains(x, y)) mode = PENDING;
                return mode != NONE; // a plain tap is repeated on the original spot when the finger lifts
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                if (mode == PENDING) mode = NONE; // two fingers zoom the wallpaper
                return mode != NONE;
            case MotionEvent.ACTION_MOVE:
                if (mode == PENDING) {
                    if (Math.hypot(x - downX, y - downY) < ViewConfiguration.get(activity).getScaledTouchSlop()) return true;
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    mode = MOVE;
                }
                if (mode == MOVE) move(x - lastX, y - lastY);
                if (mode == RESIZE && !digitsOnScreen.isEmpty()) {
                    // scaling is centred horizontally, so the right edge moves half of the width change
                    float wide = layout.sx, high = layout.sy;
                    layout.sx = clamp(wide + 2 * (x - lastX) / (digitsOnScreen.width() / wide), 0.4f, 2f);
                    // dragging down makes it taller; much flatter than wide would squash the digits
                    layout.sy = clamp(high + (y - lastY) / (digitsOnScreen.height() / high), layout.sx * 0.8f, 7f);
                }
                lastX = x;
                lastY = y;
                if (mode == MOVE || mode == RESIZE) {
                    refresh();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP: {
                snapX = snapY = false;
                invalidate();
                int was = mode;
                mode = NONE;
                if (was == MOVE || was == RESIZE) {
                    layout.save(activity);
                    return true;
                }
                if (was == PENDING) {
                    tapOriginal(x, y);
                    return true;
                }
                if (Math.hypot(x - downX, y - downY) < dp(12)) watchEditorButtons(x, y);
                return false;
            }
            default: {
                snapX = snapY = false;
                invalidate();
                boolean ours = mode == MOVE || mode == RESIZE;
                mode = NONE;
                return ours;
            }
        }
    }

    private void move(float x, float y) {
        List<Layout.Digit> digits = digits();
        RectF all = Layout.union(digits);
        if (all == null) return;
        View piece = digits.get(0).piece;
        Matrix toPiece = new Matrix();
        if (!toScreen(piece).invert(toPiece)) return;
        float[] delta = {x, y};
        toPiece.mapVectors(delta); // allows for the preview being scaled down
        rawDx += delta[0] / piece.getWidth();
        rawDy += delta[1] / piece.getHeight();

        float[] o = Layout.origin(piece);
        float centreDx = (o[0] + piece.getWidth() / 2f - all.centerX()) / piece.getWidth();
        float high = (fixed ? 1 : layout.sy) * all.height();
        float centreDy = (o[1] + piece.getHeight() / 2f - all.top - high / 2) / piece.getHeight();
        boolean nowX = Math.abs(rawDx - centreDx) < 0.025f, nowY = Math.abs(rawDy - centreDy) < 0.015f;
        if (nowX && !snapX || nowY && !snapY) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        snapX = nowX;
        snapY = nowY;
        layout.dx = snapX ? centreDx : rawDx;
        layout.dy = snapY ? centreDy : rawDy;
        invalidate();
    }

    /** Yellow lines through the middle of the preview while the clock is snapped to them. */
    private void drawGuides(Canvas canvas) {
        if (!snapX && !snapY) return;
        List<Layout.Digit> digits = digits();
        if (digits.isEmpty()) return;
        View piece = digits.get(0).piece;
        RectF preview = new RectF(0, 0, piece.getWidth(), piece.getHeight());
        toScreen(piece).mapRect(preview);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(0xFFFFD60A);
        if (snapX) canvas.drawLine(preview.centerX(), preview.top, preview.centerX(), preview.bottom, paint);
        if (snapY) canvas.drawLine(preview.left, preview.centerY(), preview.right, preview.centerY(), paint);
    }

    /** Cancel undoes this visit's changes, Apply makes them the new starting point. */
    private void watchEditorButtons(float x, float y) {
        String cancel = activity.getString(android.R.string.cancel);
        if (hasText(decor, cancel, x, y)) {
            layout.decode(entry);
            layout.save(activity);
        } else if (hasText(decor, "Apply", x, y)) {
            entry = layout.encode();
            layout.save(activity);
        }
    }

    private static boolean hasText(View v, String text, float x, float y) {
        if (v.getVisibility() != VISIBLE) return false;
        if (v instanceof TextView && text.equalsIgnoreCase(((TextView) v).getText().toString())) {
            int[] at = new int[2];
            v.getLocationOnScreen(at);
            return new Rect(at[0], at[1], at[0] + v.getWidth(), at[1] + v.getHeight()).contains((int) x, (int) y);
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (hasText(g.getChildAt(i), text, x, y)) return true;
            }
        }
        return false;
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (frame.isEmpty()) return;
        int[] at = new int[2];
        getLocationOnScreen(at);
        canvas.translate(-at[0], -at[1]);
        drawGuides(canvas);

        float corner = dp(18);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        if (!stockBox) {
            paint.setStrokeWidth(dp(1.5f));
            paint.setColor(0xCCFFFFFF);
            canvas.drawRoundRect(frame, corner, corner, paint);
        }
        if (fixed) return;
        // thick curved handle on the bottom right corner, kept on screen when the clock is very tall
        float[] h = handle();
        paint.setStrokeWidth(dp(5));
        paint.setColor(0xFFFFFFFF);
        canvas.drawArc(h[0] - 2 * corner, h[1] - 2 * corner, h[0], h[1], 10, 70, false, paint);
    }
}
