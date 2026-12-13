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

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.WeakHashMap;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * The saved clock style, shared by both apps through one secure setting.
 * The digits are moved, stretched and restyled. The date moves along with them but keeps its size.
 */
final class Layout {
    static final String KEY = "lockclock_layout2";
    float dx, dy, sx = 1, sy = 1; // offsets are fractions of the clock view, so they fit the scaled preview too
    int weight;                   // 0 keeps the font's own weight
    String font = "";             // "" keeps the style's own font, otherwise a font file path

    /** A digit view and the whole clock layer it belongs to. */
    static final class Digit {
        final View view;
        final View piece;

        Digit(View view, View piece) {
            this.view = view;
            this.piece = piece;
        }
    }

    private static final class Font {
        Typeface original, set;
        String originalVariation, key;
    }

    private final WeakHashMap<View, Font> fonts = new WeakHashMap<>();
    private final WeakHashMap<View, Boolean> moved = new WeakHashMap<>();
    private final HashMap<String, Typeface> cache = new HashMap<>();

    String encode() {
        return dx + "," + dy + "," + sx + "," + sy + "," + weight + "," + font;
    }

    void decode(String s) {
        reset();
        if (s == null) return;
        try {
            String[] p = s.split(",", 6);
            float a = Float.parseFloat(p[0]), b = Float.parseFloat(p[1]);
            float x = Float.parseFloat(p[2]), y = Float.parseFloat(p[3]);
            int w = Integer.parseInt(p[4]);
            dx = a;
            dy = b;
            sx = x;
            sy = y;
            weight = w;
            font = p[5];
        } catch (RuntimeException ignored) {
            // a damaged value just means the stock style
        }
    }

    static String read(Context c) {
        return Settings.Secure.getString(c.getContentResolver(), KEY);
    }

    void save(Context c) {
        try {
            boolean ok = Settings.Secure.putString(c.getContentResolver(), KEY, encode());
            XposedBridge.log("LockClock: saved " + encode() + " ok=" + ok);
        } catch (Throwable t) {
            XposedBridge.log("LockClock: save failed: " + t);
        }
    }

    void reset() {
        dx = dy = 0;
        sx = sy = 1;
        weight = 0;
        font = "";
    }

    boolean moved() {
        return dx != 0 || dy != 0 || sx != 1 || sy != 1;
    }

    static List<Digit> find(View root, Class<?> clockType) {
        List<Digit> out = new ArrayList<>();
        collect(root, clockType, null, out);
        return out;
    }

    private static void collect(View v, Class<?> clockType, View piece, List<Digit> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (piece == null && clockType.isInstance(v)) {
            // the small clocks shown next to notifications keep their stock place
            String name = v.getClass().getSimpleName();
            if (name.contains("Notification") || name.contains("Small")) return;
            piece = v;
        }
        boolean text = v instanceof TextView && isDigits((TextView) v);
        // some tall styles draw their digits as vector images instead of text
        boolean drawn = v.getClass().getSimpleName().endsWith("SvgView") && v.getWidth() > 0;
        if (piece != null && (text || drawn)) {
            out.add(new Digit(v, piece));
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int found = out.size();
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), clockType, piece, out);
            // an unknown clock style: move and resize the whole layer
            if (v == piece && out.size() == found && g.getChildCount() > 0) out.add(new Digit(v, piece));
        }
    }

    private static boolean isDigits(TextView v) {
        CharSequence text = v.getText();
        if (v.getWidth() == 0 || text == null || text.length() == 0) return false;
        if (v.getClass().getName().equals("com.miui.clock.MiuiTextGlassView")) return true;
        return text.toString().matches("[0-9:∶ \\n]+");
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

    /** Untransformed bounds of all digits, in layout coordinates. */
    static RectF union(List<Digit> digits) {
        RectF all = new RectF();
        for (Digit d : digits) {
            float[] o = origin(d.view);
            all.union(o[0], o[1], o[0] + d.view.getWidth(), o[1] + d.view.getHeight());
        }
        return all.isEmpty() ? null : all;
    }

    /** The date views of every clock layer that holds digits. */
    static List<View> dates(List<Digit> digits) {
        List<View> pieces = new ArrayList<>(), out = new ArrayList<>();
        for (Digit d : digits) if (!pieces.contains(d.piece)) pieces.add(d.piece);
        for (View piece : pieces) {
            for (String type : new String[]{"DATE", "FULL_DATE", "FULL_DATE_WEEK", "WEEK", "FULL_WEEK"}) {
                try {
                    ClassLoader loader = piece.getClass().getClassLoader();
                    @SuppressWarnings({"unchecked", "rawtypes"})
                    Object value = Enum.valueOf((Class) loader.loadClass("com.miui.clock.module.ClockViewType"), type);
                    Object v = XposedHelpers.callMethod(piece, "getIClockView", value);
                    if (v instanceof View) addDate((View) v, digits, out);
                } catch (Throwable ignored) {
                    // not every clock style has every part
                }
            }
            findDates(piece, digits, out);
        }
        return out;
    }

    private static void findDates(View v, List<Digit> digits, List<View> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        boolean date = v.getClass().getSimpleName().contains("TextAreaView")
                || v instanceof TextView && String.valueOf(((TextView) v).getText())
                        .matches("(?si).*\\b(mon|tue|wed|thu|fri|sat|sun)([a-z]*day)?\\b.*");
        if (date) {
            addDate(v, digits, out);
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) findDates(g.getChildAt(i), digits, out);
        }
    }

    /** Skips anything that contains digits or is already covered, so nothing gets moved twice. */
    private static void addDate(View v, List<Digit> digits, List<View> out) {
        if (v.getVisibility() != View.VISIBLE || v.getWidth() == 0) return;
        for (Digit d : digits) if (within(d.view, v) || within(v, d.view)) return;
        for (View other : out) if (within(v, other) || within(other, v)) return;
        out.add(v);
    }

    private static boolean within(View child, View parent) {
        if (child == parent) return true;
        for (ViewParent p = child.getParent(); p != null; p = p.getParent()) if (p == parent) return true;
        return false;
    }

    /** How far a date moves, in layout units: it follows the edge of the digits it is lined up with. */
    float[] dateShift(View date, RectF box, View layer) {
        float[] o = origin(date);
        float centreX = o[0] + date.getWidth() / 2f, centreY = o[1] + date.getHeight() / 2f;
        float side = centreX - box.centerX();
        float edge = Math.abs(side) < box.width() * 0.08f ? box.centerX() : side < 0 ? box.left : box.right;
        return new float[]{
                (sx - 1) * (edge - box.centerX()) + dx * layer.getWidth(),
                (centreY < box.top ? 0 : (sy - 1) * box.height()) + dy * layer.getHeight()};
    }

    /** Safe to call every frame: nothing is touched unless it differs from what is wanted. */
    void apply(List<Digit> digits) {
        RectF all = union(digits);
        for (Digit d : digits) {
            boolean text = d.view instanceof TextView;
            if (text) applyFont((TextView) d.view);
            // taller than wide: text keeps its proportions and Stretch lengthens the strokes instead
            float tall = text && Stretch.supports(d.view) && sy > sx * 1.02f ? sy / sx : 1;
            Stretch.set(d.view, tall);
            Matrix m = null;
            if (moved() && all != null) {
                float[] o = origin(d.view);
                m = new Matrix();
                // one shared pivot keeps hour and minute layers together
                m.setScale(sx, sy / tall, all.centerX() - o[0], all.top - o[1]);
                m.postTranslate(dx * d.piece.getWidth(), dy * d.piece.getHeight());
                for (ViewParent p = d.view.getParent(); p instanceof ViewGroup; p = p.getParent()) {
                    if (((ViewGroup) p).getClipChildren()) ((ViewGroup) p).setClipChildren(false);
                }
            } else if (!moved.containsKey(d.view)) {
                continue;
            }
            // compare with the view itself: MIUI's animations can clear the matrix behind our back
            if (!Objects.equals(m, d.view.getAnimationMatrix())) d.view.setAnimationMatrix(m);
            if (m == null) moved.remove(d.view);
            else moved.put(d.view, true);
        }
        if (all == null) return;
        for (View date : dates(digits)) {
            Matrix m = null;
            if (moved()) {
                float[] shift = dateShift(date, all, digits.get(0).piece);
                m = new Matrix();
                m.setTranslate(shift[0], shift[1]);
                for (ViewParent p = date.getParent(); p instanceof ViewGroup; p = p.getParent()) {
                    if (((ViewGroup) p).getClipChildren()) ((ViewGroup) p).setClipChildren(false);
                }
            } else if (!moved.containsKey(date)) {
                continue;
            }
            if (!Objects.equals(m, date.getAnimationMatrix())) date.setAnimationMatrix(m);
            if (m == null) moved.remove(date);
            else moved.put(date, true);
        }
    }

    private void applyFont(TextView v) {
        Font f = fonts.get(v);
        if (font.isEmpty() && weight == 0) {
            if (f != null) {
                restore(v, f);
                fonts.remove(v);
            }
            return;
        }
        String key = font + "|" + weight;
        boolean changedByMiui = f != null && v.getTypeface() != f.set;
        if (f != null && !changedByMiui && key.equals(f.key)) return;
        if (f == null) f = new Font();
        else if (!changedByMiui) restore(v, f);
        f.original = v.getTypeface();
        f.originalVariation = v.getFontVariationSettings();
        String variation = weight == 0 ? null : "'wght' " + weight;
        try {
            if (!font.isEmpty()) {
                v.setFontVariationSettings(null);
                v.setTypeface(typeface(variation));
            } else {
                v.setFontVariationSettings(null);
                v.setFontVariationSettings(variation);
            }
        } catch (RuntimeException e) {
            XposedBridge.log("LockClock: font failed: " + e);
        }
        f.set = v.getTypeface();
        f.key = key;
        fonts.put(v, f);
    }

    private Typeface typeface(String variation) {
        String key = font + "|" + variation;
        Typeface t = cache.get(key);
        if (t == null) {
            Typeface.Builder b = new Typeface.Builder(new File(font));
            if (variation != null) b.setFontVariationSettings(variation);
            t = b.build();
            cache.put(key, t);
        }
        return t;
    }

    private static void restore(TextView v, Font f) {
        v.setFontVariationSettings(null);
        v.setTypeface(f.original);
        if (f.originalVariation != null) v.setFontVariationSettings(f.originalVariation);
    }
}
