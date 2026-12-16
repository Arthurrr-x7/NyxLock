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
    static java.util.function.BiConsumer<Float, Float> onEffectTap;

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
    private String entry, entryLook; // the style to go back to if Cancel is tapped
    private int mode;
    private float downX, downY, lastX, lastY, rawDx, rawDy;
    private boolean snapX, snapY; // the clock is being held on a centre line
    private boolean replaying;
    private boolean sheet;         // Xiaomi's pop-up panel is open: we stay out of its way
    private boolean previewing;    // full screen preview
    private boolean settling;      // a control changed the clock: keep the push back from the edge
    private long nextRefresh;
    private List<Layout.Digit> last = new ArrayList<>(); // the digits seen by the last refresh
    private float appliedDx, appliedDy;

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
        entryLook = Look.encode();
        layout.decode(entry);
        layout.editing = true;
        decor.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                // with the panel open there is nothing to follow closely, and scanning it every frame lags
                if (!sheet || android.os.SystemClock.uptimeMillis() >= nextRefresh) refresh();
            } catch (Throwable t) {
                XposedBridge.log(t);
            }
            return true;
        });
    }

    /** Called when the editor writes its template, so Apply always stores our style too. */
    void commit() {
        entry = layout.encode();
        entryLook = Look.encode();
        layout.save(activity);
        Look.save(activity);
    }

    /** Call before changing a value, so it belongs to the clock being edited. */
    void adopt() {
        List<Layout.Digit> digits = last.isEmpty() ? digits() : last;
        if (digits.isEmpty() || layout.isFor(digits.get(0).piece)) return;
        layout.adopt(digits.get(0).piece);
        rawDx = rawDy = appliedDx = appliedDy = 0;
    }

    /** Called by the controls in Xiaomi's sheet. */
    void changed() {
        settling = true;
        refresh();
        settling = false;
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

    float widgetsTop, previewScale; // for the widget box; 0 while there is nowhere to show it

    private void refresh() {
        nextRefresh = android.os.SystemClock.uptimeMillis() + 150;
        sheet = previewing = false;
        scan(decor);
        List<Layout.Digit> digits = digits();
        last = digits;
        layout.apply(digits);
        Liquid.apply(digits);
        appliedDx = layout.dx;
        appliedDy = layout.dy;
        // pushed back from an edge while dragging: remember where it really is
        if ((mode == MOVE || mode == RESIZE || settling) && !digits.isEmpty()) {
            View piece = digits.get(0).piece;
            float x = layout.keep[0] / piece.getWidth(), y = layout.keep[1] / piece.getHeight();
            layout.dx += x;
            layout.dy += y;
            appliedDx = layout.dx;
            appliedDy = layout.dy;
            rawDx += x;
            rawDy += y;
        }
        fixed = !digits.isEmpty() && digits.get(0).fixed;
        View fonts = decor.findViewWithTag(FontSection.TAG);
        if (fonts != null && (fonts.getVisibility() == GONE) != fixed) fonts.setVisibility(fixed ? GONE : VISIBLE);
        View width = decor.findViewWithTag(FontSection.WIDTH_TAG);
        if (width != null) width.setVisibility(layout.resizable ? VISIBLE : GONE);
        RectF nextFrame = new RectF(), nextDigits = new RectF();
        boolean nextStock = false;
        List<View> stock = new ArrayList<>();
        findBoxes(decor, stock);
        if (previewing || stock.isEmpty()) restoreBoxes();
        if (!digits.isEmpty() && !sheet && !previewing && !stock.isEmpty()) {
            View piece = digits.get(0).piece;
            RectF before = untouched(layout.base, piece);
            nextDigits = untouched(layout.shown, piece);
            float moveX = nextDigits.left - before.left, moveY = nextDigits.top - before.top;
            View time = null;
            if (fixed) {
                // every box around a part of the style moves with it
                for (View v : stock) {
                    RectF to = laidOut(v);
                    if (!RectF.intersects(to, before)) continue;
                    to.offset(moveX, moveY);
                    place(v, to);
                    nextFrame.union(to);
                    nextStock = true;
                }
            } else {
                time = boxAround(stock, before);
                nextFrame.set(nextDigits);
                nextFrame.inset(-dp(8), -dp(6));
                if (time != null) {
                    place(time, nextFrame);
                    nextStock = true;
                }
            }
            if (nextFrame.isEmpty()) {
                nextFrame.set(nextDigits);
                nextFrame.inset(-dp(8), -dp(6));
            }
            // the date's own box follows the date
            List<View> dates = fixed ? new ArrayList<>() : Layout.dates(digits);
            boolean styled = layout.moved() && layout.isFor(piece);
            float[] dateBy = !styled || dates.isEmpty() ? null : layout.dateMove(dates, piece);
            for (View date : dates) {
                float[] o = Layout.origin(date);
                RectF dateBefore = untouched(new RectF(o[0], o[1], o[0] + date.getWidth(), o[1] + date.getHeight()), piece);
                View dateBox = boxAround(stock, dateBefore);
                if (dateBox == null || dateBox == time) continue;
                float[] shift = dateBy != null ? dateBy.clone() : new float[2];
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
        // where the widget box goes: under the time, and under the date if that sits below it
        widgetsTop = 0;
        if (!fixed && !sheet && !previewing && !nextDigits.isEmpty()) {
            View piece = digits.get(0).piece;
            float[] unit = {0, 1};
            toScreen(piece).mapVectors(unit);
            previewScale = Math.abs(unit[1]);
            widgetsTop = nextDigits.bottom;
            int[] at = new int[2];
            for (View date : Layout.dates(digits)) {
                date.getLocationOnScreen(at);
                if (at[1] > nextDigits.top) widgetsTop = Math.max(widgetsTop, at[1] + date.getHeight() * previewScale);
            }
        }
    }

    /** Looks for the pop-up panel and for the full screen preview, which has an Exit button. */
    private void scan(View v) {
        if (v.getVisibility() != VISIBLE || v.getAlpha() == 0) return;
        if (Layout.isSheet(v)) {
            if (v.getGlobalVisibleRect(new Rect())) sheet = true;
        } else if (v instanceof TextView) {
            if ("Exit".contentEquals(((TextView) v).getText())) previewing = true;
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) scan(g.getChildAt(i));
        }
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
        if (last.isEmpty()) return;
        View piece = last.get(0).piece;
        RectF spot = untouched(layout.base, piece);
        float[] tap = {spot.centerX(), spot.centerY()};
        if (fixed) {
            RectF to = untouched(layout.shown, piece);
            tap = new float[]{x - (to.left - spot.left), y - (to.top - spot.top)};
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
        // the panel's own controls must get every touch
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            sheet = previewing = false;
            scan(decor);
        }
        if (sheet) {
            mode = NONE;
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = e.getRawX();
                downY = e.getRawY();
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP && onEffectTap != null
                    && Math.hypot(e.getRawX() - downX, e.getRawY() - downY) < dp(12)) {
                onEffectTap.accept(e.getRawX(), e.getRawY());
            }
            return false;
        }
        float x = e.getRawX(), y = e.getRawY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                mode = NONE;
                downX = lastX = x;
                downY = lastY = y;
                rawDx = layout.dx;
                rawDy = layout.dy;
                snapX = snapY = false;
                if (frame.isEmpty()) return false; // includes the full screen preview
                float[] h = handle();
                if (layout.resizable && Math.hypot(x - h[0], y - h[1]) < dp(30)) mode = RESIZE;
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
                    adopt();
                    mode = MOVE;
                }
                if (mode == MOVE) move(x - lastX, y - lastY);
                if (mode == RESIZE && !digitsOnScreen.isEmpty()) {
                    // scaling is centred horizontally, so the right edge moves half of the width change
                    adopt();
                    float wide = layout.sx, high = layout.sy;
                    layout.sx = clamp(wide + 2 * (x - lastX) / (digitsOnScreen.width() / wide), 0.4f, 2f);
                    // dragging down makes it taller; much flatter than wide would squash the digits
                    layout.sy = clamp(high + (y - lastY) / (digitsOnScreen.height() / high), layout.sx * 0.8f, 7f);
                }
                lastX = x;
                lastY = y;
                if (mode == MOVE || mode == RESIZE) {
                    invalidate(); // the refresh before the next frame follows the finger
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP: {
                snapX = snapY = false;
                invalidate();
                int was = mode;
                // measure once more with the final position, so what is saved matches what is shown
                if (was == MOVE || was == RESIZE) refresh();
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
        List<Layout.Digit> digits = last;
        if (digits.isEmpty() || layout.shown.isEmpty()) return;
        View piece = digits.get(0).piece;
        Matrix toPiece = new Matrix();
        if (!toScreen(piece).invert(toPiece)) return;
        float[] delta = {x, y};
        toPiece.mapVectors(delta); // allows for the preview being scaled down
        rawDx += delta[0] / piece.getWidth();
        rawDy += delta[1] / piece.getHeight();

        View page = Layout.page(piece);
        float[] o = Layout.origin(page);
        float centreDx = appliedDx + (o[0] + page.getWidth() / 2f - layout.shown.centerX()) / piece.getWidth();
        float centreDy = appliedDy + (o[1] + page.getHeight() / 2f - layout.shown.centerY()) / piece.getHeight();
        boolean nowX = Math.abs(rawDx - centreDx) * piece.getWidth() < 0.025f * page.getWidth();
        boolean nowY = Math.abs(rawDy - centreDy) * piece.getHeight() < 0.015f * page.getHeight();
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
        List<Layout.Digit> digits = last;
        if (digits.isEmpty()) return;
        View page = Layout.page(digits.get(0).piece);
        RectF preview = new RectF(0, 0, page.getWidth(), page.getHeight());
        toScreen(page).mapRect(preview);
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
            Look.decode(entryLook);
            Look.save(activity);
        } else if (hasText(decor, "Apply", x, y)) {
            entry = layout.encode();
            entryLook = Look.encode();
            layout.save(activity);
            Look.save(activity);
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
        if (sheet || frame.isEmpty()) return;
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
        if (!layout.resizable) return;
        // thick curved handle on the bottom right corner, kept on screen when the clock is very tall
        float[] h = handle();
        paint.setStrokeWidth(dp(5));
        paint.setColor(0xFFFFFFFF);
        canvas.drawArc(h[0] - 2 * corner, h[1] - 2 * corner, h[0], h[1], 10, 70, false, paint);
    }
}
