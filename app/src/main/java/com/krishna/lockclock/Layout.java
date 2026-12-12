package com.krishna.lockclock;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import java.util.List;
import java.util.WeakHashMap;

/**
 * Position and size of the clock, shared by both apps through one secure setting.
 * The offsets are fractions of the clock view's size, so they also fit the scaled editor preview.
 */
final class Layout {
    static final String KEY = "lockclock_layout";
    float dx, dy, sx = 1, sy = 1;
    private final WeakHashMap<View, Matrix> applied = new WeakHashMap<>();

    void load(Context c) {
        reset();
        try {
            String s = Settings.Secure.getString(c.getContentResolver(), KEY);
            if (s == null) return;
            String[] p = s.split(",");
            float a = Float.parseFloat(p[0]), b = Float.parseFloat(p[1]);
            float x = Float.parseFloat(p[2]), y = Float.parseFloat(p[3]);
            dx = a;
            dy = b;
            sx = x;
            sy = y;
        } catch (RuntimeException ignored) {
            // a damaged value just means the stock layout
        }
    }

    boolean save(Context c) {
        return Settings.Secure.putString(c.getContentResolver(), KEY, dx + "," + dy + "," + sx + "," + sy);
    }

    void reset() {
        dx = dy = 0;
        sx = sy = 1;
    }

    boolean customised() {
        return dx != 0 || dy != 0 || sx != 1 || sy != 1;
    }

    /**
     * Depth wallpapers split the clock into several layers (hours in one, minutes in another).
     * All of them are scaled around one shared point so they stay together.
     */
    void apply(List<View> pieces) {
        RectF all = union(pieces);
        for (View v : pieces) {
            Matrix m = null;
            if (customised() && all != null) {
                float[] o = origin(v);
                m = new Matrix();
                m.setScale(sx, sy, all.centerX() - o[0], all.top - o[1]);
                m.postTranslate(dx * v.getWidth(), dy * v.getHeight());
                for (ViewParent p = v.getParent(); p instanceof ViewGroup; p = p.getParent()) {
                    if (((ViewGroup) p).getClipChildren()) ((ViewGroup) p).setClipChildren(false);
                }
            }
            // setAnimationMatrix schedules a redraw, so only call it when something changed
            Matrix old = applied.get(v);
            if (m == null ? old == null : m.equals(old)) continue;
            v.setAnimationMatrix(m);
            applied.put(v, m);
        }
    }

    /** Untransformed bounds of everything the pieces draw, in layout coordinates. */
    static RectF union(List<View> pieces) {
        RectF all = new RectF();
        for (View v : pieces) {
            RectF r = content(v);
            if (r.isEmpty()) continue;
            float[] o = origin(v);
            r.offset(o[0], o[1]);
            all.union(r);
        }
        return all.isEmpty() ? null : all;
    }

    private static float[] origin(View v) {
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

    /** Bounds of what one clock piece draws, in its own coordinates. */
    static RectF content(View piece) {
        RectF out = new RectF();
        collect(piece, 0, 0, piece, out);
        return out;
    }

    private static void collect(View v, float x, float y, View root, RectF out) {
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
}
