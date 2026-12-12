package com.krishna.lockclock;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

import de.robv.android.xposed.XposedHelpers;

/**
 * Position, size and font of the clock, shared by both apps through one secure setting.
 * Offsets are fractions of the clock layer's size, so they also fit the scaled editor preview.
 * Only the digits are stretched; the date is moved along with them at its normal size.
 */
final class Layout {
    static final String KEY = "lockclock_layout";
    static final String[] FONT_NAMES = {"Original", "Sans", "Black", "Condensed", "Thin", "Serif", "Mono", "Casual", "Cursive"};
    private static final String[] FAMILIES = {null, "sans-serif", "sans-serif-black", "sans-serif-condensed",
            "sans-serif-thin", "serif", "monospace", "casual", "cursive"};
    private static final Typeface[] TYPEFACES = new Typeface[FAMILIES.length];

    float dx, dy, sx = 1, sy = 1;
    int font;
    private final WeakHashMap<View, Boolean> moved = new WeakHashMap<>();
    private final WeakHashMap<TextView, Typeface> originals = new WeakHashMap<>();

    void load(Context c) {
        reset();
        try {
            String s = Settings.Secure.getString(c.getContentResolver(), KEY);
            if (s == null) return;
            String[] p = s.split(",");
            float a = Float.parseFloat(p[0]), b = Float.parseFloat(p[1]);
            float x = Float.parseFloat(p[2]), y = Float.parseFloat(p[3]);
            int f = p.length > 4 ? Integer.parseInt(p[4]) : 0;
            dx = a;
            dy = b;
            sx = x;
            sy = y;
            font = f >= 0 && f < FAMILIES.length ? f : 0;
        } catch (RuntimeException ignored) {
            // a damaged value just means the stock layout
        }
    }

    String encode() {
        return dx + "," + dy + "," + sx + "," + sy + "," + font;
    }

    boolean save(Context c) {
        return Settings.Secure.putString(c.getContentResolver(), KEY, encode());
    }

    void reset() {
        dx = dy = 0;
        sx = sy = 1;
        font = 0;
    }

    private boolean transformed() {
        return dx != 0 || dy != 0 || sx != 1 || sy != 1;
    }

    /** The views of one set of clock layers. Depth wallpapers split the clock into two layers. */
    static final class Parts {
        final List<View> digits = new ArrayList<>();
        final List<View> dates = new ArrayList<>();
        /** Untransformed bounds of all digits, in layout coordinates. Null if nothing is drawn. */
        RectF box;
    }

    static Parts parts(List<View> pieces) {
        Parts out = new Parts();
        for (View piece : pieces) {
            List<View> digits = new ArrayList<>(), dates = new ArrayList<>();
            walk(piece, digits, dates);
            if (digits.isEmpty()) {
                query(piece, digits, "FULL_TIME", "FULL_HOUR", "FULL_MINUTE", "HOUR1", "HOUR2", "MIN1", "MIN2");
            }
            if (digits.isEmpty()) digits.add(piece); // unknown clock style: transform the whole layer
            query(piece, dates, "DATE", "FULL_DATE", "FULL_DATE_WEEK", "WEEK", "FULL_WEEK");
            for (View v : digits) if (!out.digits.contains(v)) out.digits.add(v);
            for (View v : dates) if (!out.dates.contains(v)) out.dates.add(v);
        }
        // a date candidate that holds digits (or sits inside them) would get stretched or moved twice
        for (int i = out.dates.size() - 1; i >= 0; i--) {
            View date = out.dates.get(i);
            boolean clash = false;
            for (View digit : out.digits) clash |= within(digit, date) || within(date, digit);
            for (View other : out.dates) clash |= other != date && within(date, other);
            if (clash) out.dates.remove(i);
        }
        RectF all = new RectF();
        for (View v : out.digits) all.union(bounds(v));
        out.box = all.isEmpty() ? null : all;
        return out;
    }

    private static boolean within(View child, View parent) {
        if (child == parent) return true;
        for (ViewParent p = child.getParent(); p != null; p = p.getParent()) {
            if (p == parent) return true;
        }
        return false;
    }

    private static void walk(View v, List<View> digits, List<View> dates) {
        if (v.getVisibility() != View.VISIBLE || v.getAlpha() == 0) return;
        if (v.getClass().getSimpleName().contains("TextAreaView")) {
            dates.add(v);
            return;
        }
        for (Class<?> c = v.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getName().equals("com.miui.clock.MiuiTextGlassView")) {
                if (v.getWidth() > 0 && v.getHeight() > 0) digits.add(v);
                return;
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) walk(g.getChildAt(i), digits, dates);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void query(View piece, List<View> out, String... types) {
        for (String type : types) {
            try {
                Class type_ = piece.getClass().getClassLoader().loadClass("com.miui.clock.module.ClockViewType");
                Object v = XposedHelpers.callMethod(piece, "getIClockView", Enum.valueOf(type_, type));
                if (v instanceof View && !out.contains(v) && ((View) v).getVisibility() == View.VISIBLE
                        && ((View) v).getWidth() > 0) {
                    out.add((View) v);
                }
            } catch (Throwable ignored) {
                // not every clock style has every part
            }
        }
    }

    static RectF bounds(View v) {
        float[] o = origin(v);
        return new RectF(o[0] + v.getPaddingLeft(), o[1] + v.getPaddingTop(),
                o[0] + v.getWidth() - v.getPaddingRight(), o[1] + v.getHeight() - v.getPaddingBottom());
    }

    static float[] origin(View v) {
        float x = 0, y = 0;
        while (true) {
            x += v.getLeft() + v.getTranslationX();
            y += v.getTop() + v.getTranslationY();
            if (!(v.getParent() instanceof View)) return new float[]{x, y};
            v = (View) v.getParent();
            x -= v.getScrollX();
            y -= v.getScrollY();
        }
    }

    /** Where the digit box ends up, in layout coordinates. */
    RectF transform(RectF box, View layer) {
        Matrix m = new Matrix();
        m.setScale(sx, sy, box.centerX(), box.top);
        m.postTranslate(dx * layer.getWidth(), dy * layer.getHeight());
        RectF out = new RectF(box);
        m.mapRect(out);
        return out;
    }

    void apply(List<View> pieces) {
        if (pieces.isEmpty()) return;
        Parts parts = parts(pieces);
        for (View v : parts.digits) if (v instanceof TextView) applyFont((TextView) v);
        RectF box = parts.box;
        if (box == null) return;
        View layer = pieces.get(0);
        float tx = dx * layer.getWidth(), ty = dy * layer.getHeight();
        for (View v : parts.digits) {
            Matrix m = null;
            if (transformed()) {
                float[] o = origin(v);
                m = new Matrix();
                m.setScale(sx, sy, box.centerX() - o[0], box.top - o[1]);
                m.postTranslate(tx, ty);
            }
            set(v, m);
        }
        for (View v : parts.dates) {
            Matrix m = null;
            if (transformed()) {
                RectF date = bounds(v);
                float side = date.centerX() - box.centerX();
                float edge = Math.abs(side) < box.width() * 0.08f ? box.centerX() : side < 0 ? box.left : box.right;
                m = new Matrix();
                m.setTranslate((sx - 1) * (edge - box.centerX()) + tx,
                        date.centerY() < box.top ? ty : (sy - 1) * box.height() + ty);
            }
            set(v, m);
        }
    }

    private void set(View v, Matrix m) {
        Matrix current = v.getAnimationMatrix();
        if (m == null) {
            if (moved.remove(v) != null) v.setAnimationMatrix(null);
            return;
        }
        for (ViewParent p = v.getParent(); p instanceof ViewGroup; p = p.getParent()) {
            if (((ViewGroup) p).getClipChildren()) ((ViewGroup) p).setClipChildren(false);
        }
        // compare with the view itself: MIUI's transitions may clear it, and setting it always would never idle
        if (!m.equals(current)) v.setAnimationMatrix(m);
        moved.put(v, true);
    }

    private void applyFont(TextView v) {
        if (font == 0) {
            Typeface original = originals.remove(v);
            if (original != null) v.setTypeface(original);
            return;
        }
        if (TYPEFACES[font] == null) TYPEFACES[font] = Typeface.create(FAMILIES[font], Typeface.NORMAL);
        if (v.getTypeface() == TYPEFACES[font]) return;
        if (!originals.containsKey(v)) originals.put(v, v.getTypeface());
        v.setTypeface(TYPEFACES[font]);
    }
}
