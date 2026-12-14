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
    static boolean measuring; // Ink wants the digits' shape, so the glass shading is left out
    private static final WeakHashMap<View, Pane> PANES = new WeakHashMap<>();

    /** One view's shaded digits, kept until something it was made from changes. */
    private static final class Pane {
        String key, outline; // everything drawn, and the part that decides the digits' shape
        Glass.Shape shape;
        Bitmap picture;
    }

    static void hook(ClassLoader loader) {
        try {
            XposedHelpers.findAndHookMethod(GLASS, loader, "onDraw", Canvas.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    View view = (View) p.thisObject;
                    Float tall = TALL.get(view);
                    boolean glass = PANES.containsKey(view) && !measuring;
                    if (plain || tall == null && !glass) return;
                    try {
                        TextView text = (TextView) view;
                        float stretch = tall == null ? 1 : tall;
                        if (glass) glass(text, (Canvas) p.args[0], stretch);
                        else draw(text, (Canvas) p.args[0], stretch, text.getCurrentTextColor());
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

    /** Turns the glass look on or off. Called every frame, because moving changes what shows through. */
    static void glass(View v, boolean on) {
        if (!on || !supports(v)) {
            if (PANES.remove(v) != null) v.invalidate();
            return;
        }
        Pane pane = PANES.get(v);
        if (pane == null) PANES.put(v, pane = new Pane());
        Backdrop.refresh(v.getContext());
        if (!key((TextView) v, TALL.get(v)).equals(pane.key)) v.invalidate();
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

    /** Where the view's top left corner is on the full page, including how far we moved it. */
    private static float[] place(View v) {
        View page = com.arthur.nyxlock.Layout.page(v);
        float[] at = {0, 0};
        for (View step = v; step != page && step.getParent() instanceof View; step = (View) step.getParent()) {
            Matrix moved = step.getAnimationMatrix();
            if (moved != null) moved.mapPoints(at);
            step.getMatrix().mapPoints(at);
            View parent = (View) step.getParent();
            at[0] += step.getLeft() - parent.getScrollX();
            at[1] += step.getTop() - parent.getScrollY();
        }
        DisplayMetrics screen = v.getResources().getDisplayMetrics();
        at[0] *= screen.widthPixels / (float) Math.max(1, page.getWidth());
        at[1] *= screen.heightPixels / (float) Math.max(1, page.getHeight());
        return at;
    }

    private static String outline(TextView v, Float tall) {
        return v.getText() + " " + v.getWidth() + "x" + v.getHeight() + " " + tall + " " + v.getTextSize() + " "
                + System.identityHashCode(v.getTypeface());
    }

    private static String key(TextView v, Float tall) {
        float[] at = place(v);
        return outline(v, tall) + " " + v.getCurrentTextColor() + " " + Math.round(at[0] / 2) + ","
                + Math.round(at[1] / 2) + " " + Backdrop.version;
    }

    /** Draws the digits as a shape, then paints that shape as glass over the wallpaper behind it. */
    private static void glass(TextView v, Canvas canvas, float tall) {
        Pane pane = PANES.get(v);
        int w = v.getWidth(), h = v.getHeight();
        if (w < 1 || h < 1) return;
        String outline = outline(v, TALL.get(v));
        if (!outline.equals(pane.outline)) {
            Bitmap picture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            draw(v, new Canvas(picture), tall, 0xFFFFFFFF);
            int[] cover = new int[w * h];
            picture.getPixels(cover, 0, w, 0, 0, w, h);
            picture.recycle();
            for (int i = 0; i < cover.length; i++) cover[i] >>>= 24;
            pane.shape = Glass.shape(cover, w, h);
            pane.outline = outline;
            pane.key = null;
        }
        String key = key(v, TALL.get(v));
        if (!key.equals(pane.key)) {
            float[] at = place(v);
            int[] painted = Glass.paint(pane.shape, v.getCurrentTextColor(), Backdrop.pixels, Backdrop.width,
                    Backdrop.height, at[0] / Backdrop.SHRINK, at[1] / Backdrop.SHRINK, 1f / Backdrop.SHRINK);
            pane.picture = Bitmap.createBitmap(painted, w, h, Bitmap.Config.ARGB_8888);
            pane.key = key;
        }
        canvas.drawBitmap(pane.picture, null, new RectF(0, 0, w, h), new Paint(Paint.FILTER_BITMAP_FLAG));
    }

    private static void draw(TextView v, Canvas canvas, float tall, int ink) {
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
