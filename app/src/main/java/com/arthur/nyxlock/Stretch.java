package com.arthur.nyxlock;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.Layout;
import android.util.DisplayMetrics;
import android.view.View;
import android.widget.TextView;

import java.util.HashMap;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Makes digits taller the way tall phone clocks do: only two narrow bands of each glyph are
 * lengthened, so curves and stroke thickness keep their shape.
 */
final class Stretch {
    private static final String GLASS = "com.miui.clock.MiuiTextGlassView";
    private static final WeakHashMap<View, Float> TALL = new WeakHashMap<>();
    private static final HashMap<String, float[]> ROWS = new HashMap<>();
    /** Views made taller for their stretched digits: the height the style gave them, then ours. */
    private static final WeakHashMap<View, int[]> GROWN = new WeakHashMap<>();
    private static final java.util.Set<Integer> SHAPES = new java.util.HashSet<>();
    private static boolean hooked;
    static boolean plain; // Ink is measuring the digits as they were before stretching
    static boolean measuring; // Ink wants the digits' shape, so the glass is left out
    static void hook(ClassLoader loader) {
        try {
            XposedHelpers.findAndHookMethod(GLASS, loader, "onDraw", Canvas.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    View view = (View) p.thisObject;
                    Float tall = TALL.get(view);
                    if (plain || tall == null) return;
                    try {
                        TextView text = (TextView) view;
                        draw(text, (Canvas) p.args[0], tall, text.getCurrentTextColor());
                        p.setResult(null);
                    } catch (Throwable t) {
                        XposedBridge.log(t); // MIUI's own drawing runs instead
                    }
                }
            });
            hooked = true;
        } catch (Throwable t) {
            XposedBridge.log("NyxLock: tall digits unavailable: " + t);
        }
    }

    static boolean supports(View v) {
        if (!hooked) return false;
        for (Class<?> c = v.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getName().equals(GLASS)) return true;
        }
        return false;
    }

    /**
     * Tall clock fonts have a narrow 0. Ordinary and serif fonts (0.7 of the height and up) come apart
     * when their strokes are lengthened, so they keep their size.
     */
    static boolean narrow(TextView v) {
        Rect zero = new Rect();
        v.getPaint().getTextBounds("0", 0, 1, zero);
        if (zero.height() == 0) return false;
        float shape = zero.width() / (float) zero.height();
        if (SHAPES.add(Math.round(shape * 100))) XposedBridge.log("NyxLock: digit shape " + shape);
        return shape < 0.6f;
    }

    static float tall(View v) {
        Float t = TALL.get(v);
        return t == null ? 1 : t;
    }

    static void set(View v, float tall) {
        room(v, tall);
        Float old = TALL.get(v);
        if (tall == 1) {
            if (old == null) return;
            TALL.remove(v);
        } else {
            if (old != null && Math.abs(old - tall) < 0.005f) return;
            TALL.put(v, tall);
        }
        v.invalidate();
    }

    /**
     * Where the view's top left corner is on the full page, including how far we moved it, and then how
     * many screen pixels one of its own pixels covers across and down once it has been resized.
     */
    static float[] place(View v) {
        View page = com.arthur.nyxlock.Layout.page(v);
        float[] at = {0, 0, 100, 100}; // the corner, and a second point to measure the size by
        for (View step = v; step != page && step.getParent() instanceof View; step = (View) step.getParent()) {
            Matrix moved = step.getAnimationMatrix();
            if (moved != null) moved.mapPoints(at);
            step.getMatrix().mapPoints(at);
            View parent = (View) step.getParent();
            at[0] += step.getLeft() - parent.getScrollX();
            at[1] += step.getTop() - parent.getScrollY();
            at[2] += step.getLeft() - parent.getScrollX(); // both points, or the size comes out wrong
            at[3] += step.getTop() - parent.getScrollY();
        }
        DisplayMetrics screen = v.getResources().getDisplayMetrics();
        at[0] *= screen.widthPixels / (float) Math.max(1, page.getWidth());
        at[1] *= screen.heightPixels / (float) Math.max(1, page.getHeight());
        float kx = (at[2] * screen.widthPixels / Math.max(1, page.getWidth()) - at[0]) / 100;
        float ky = (at[3] * screen.heightPixels / Math.max(1, page.getHeight()) - at[1]) / 100;
        at[2] = kx;
        at[3] = ky;
        return at;
    }

    static void draw(TextView v, Canvas canvas, float tall, int ink) {
        Layout layout = v.getLayout();
        Paint paint = v.getPaint();
        int colour = paint.getColor();
        paint.setColor(ink);
        Rect zero = new Rect();
        paint.getTextBounds("0", 0, 1, zero);
        float height = zero.height(), extra = (tall - 1) * height;
        String text = v.getText().toString();
        for (int line = 0; line < layout.getLineCount(); line++) {
            float baseline = v.getTotalPaddingTop() + layout.getLineBaseline(line) + line * extra;
            for (int i = layout.getLineStart(line); i < layout.getLineEnd(line); i++) {
                char c = text.charAt(i);
                if (Character.isWhitespace(c)) continue;
                float x = v.getTotalPaddingLeft() + layout.getPrimaryHorizontal(i);
                Path glyph = new Path();
                paint.getTextPath(text, i, i + 1, x, baseline, glyph);
                if (Character.isDigit(c)) {
                    float[] at = rows(paint, c, glyph, baseline + zero.top, height);
                    lengthen(canvas, paint, glyph, x, baseline + zero.top, height, extra, at);
                } else {
                    glyph.offset(0, extra / 2); // the colon moves to the middle and keeps round dots
                    canvas.drawPath(glyph, paint);
                }
            }
        }
        paint.setColor(colour);
    }

    /**
     * Anything below the view's own bottom edge gets cut off, so the view is made tall enough. Its real
     * bounds grow, so blend styles draw it at full sharpness. The text stays where it was, because a
     * TextView places it by the height it was measured with.
     */
    private static void room(View v, float tall) {
        int[] grown = GROWN.get(v);
        if (grown != null && v.getHeight() != grown[1]) grown = null; // a new layout undid it
        int own = grown != null ? grown[0] : v.getHeight();
        int want = own;
        if (tall != 1 && v instanceof TextView && ((TextView) v).getLayout() != null) {
            TextView text = (TextView) v;
            Layout layout = text.getLayout();
            Rect zero = new Rect();
            text.getPaint().getTextBounds("0", 0, 1, zero);
            int lines = layout.getLineCount();
            want = Math.max(own, (int) Math.ceil(text.getTotalPaddingTop() + layout.getLineBaseline(lines - 1)
                    + lines * (tall - 1) * zero.height() + zero.height() * 0.05f));
        }
        if (want != v.getHeight()) v.setBottom(v.getTop() + want);
        if (want == own) GROWN.remove(v);
        else GROWN.put(v, new int[]{own, want});
    }

    /**
     * Draws the glyph in five horizontal slices. Two very thin ones are pulled long and the other
     * three are only shifted down, so the glyph stays whole and its curves keep their shape.
     */
    private static void lengthen(Canvas canvas, Paint paint, Path glyph, float x, float top, float height,
                                 float extra, float[] at) {
        float thin = Math.max(1, height * 0.01f);
        float a = top + at[0] * height, b = top + at[1] * height;
        float left = x - height * 2, right = x + height * 3;
        slice(canvas, paint, glyph, left, right, top - height, a, top - height, a);
        slice(canvas, paint, glyph, left, right, a, a + thin, a, a + thin + extra / 2);
        slice(canvas, paint, glyph, left, right, a + thin, b, a + thin + extra / 2, b + extra / 2);
        slice(canvas, paint, glyph, left, right, b, b + thin, b + extra / 2, b + thin + extra);
        slice(canvas, paint, glyph, left, right, b + thin, top + height * 2, b + thin + extra, top + height * 2 + extra);
    }

    /** Draws the part of the glyph between two heights so that it fills the two new heights. */
    private static void slice(Canvas canvas, Paint paint, Path glyph, float left, float right,
                              float from, float to, float newFrom, float newTo) {
        canvas.save();
        canvas.translate(0, newFrom);
        canvas.scale(1, (newTo - newFrom) / (to - from));
        canvas.translate(0, -from);
        canvas.clipRect(left, from, right, to);
        canvas.drawPath(glyph, paint);
        canvas.restore();
    }

    /** Where to pull each digit: rows with little ink that look like the rows around them. */
    private static float[] rows(Paint paint, char c, Path glyph, float top, float height) {
        String key = c + "|" + paint.getTextSize() + "|" + System.identityHashCode(paint.getTypeface());
        float[] found = ROWS.get(key);
        if (found != null) return found;
        RectF bounds = new RectF();
        glyph.computeBounds(bounds, true);
        int w = 64, h = 100;
        Bitmap picture = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
        Canvas canvas = new Canvas(picture);
        canvas.scale(w / Math.max(1, bounds.width()), h / height);
        canvas.translate(-bounds.left, -top);
        canvas.drawPath(glyph, new Paint(Paint.ANTI_ALIAS_FLAG));
        int[][] ink = new int[h][w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) ink[y][x] = picture.getPixel(x, y) >>> 24;
        }
        picture.recycle();
        found = new float[]{best(ink, 18, 44), best(ink, 56, 82)};
        ROWS.put(key, found);
        return found;
    }

    private static float best(int[][] ink, int from, int to) {
        int row = from;
        long lowest = Long.MAX_VALUE;
        for (int y = from; y <= to; y++) {
            long score = 0;
            for (int x = 0; x < ink[y].length; x++) {
                score += ink[y][x] + 4 * (Math.abs(ink[y][x] - ink[y - 1][x]) + Math.abs(ink[y][x] - ink[y + 1][x]));
            }
            if (score < lowest) {
                lowest = score;
                row = y;
            }
        }
        return row / 100f;
    }
}
