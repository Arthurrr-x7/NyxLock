package com.arthur.nyxlock;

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
import java.util.Locale;
import java.util.Objects;
import java.util.WeakHashMap;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * The saved clock style, shared by both apps through one secure setting.
 * The digits are moved, stretched and restyled. The date moves along with them but keeps its size.
 */
final class Layout {
    static final String KEY = "nyxlock_layout2";
    static final String FONTS_KEY = "nyxlock_fonts_enabled";
    static volatile boolean fontsOn = true; // the switch in the NyxLock app
    private static final java.util.Set<String> NO_PART = new java.util.HashSet<>();
    float dx, dy, sx = 1, sy = 1; // offsets are fractions of the clock view, so they fit the scaled preview too
    int weight;                   // 0 keeps the font's own weight
    String font = "";             // "" keeps the style's own font, otherwise a font file path

    /** A digit view and the whole clock layer it belongs to. */
    static final class Digit {
        final View view;
        final View piece;
        final boolean fixed; // part of a designed layout: it can be moved but not resized or restyled

        Digit(View view, View piece, boolean fixed) {
            this.view = view;
            this.piece = piece;
            this.fixed = fixed;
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
        fontsOn = Settings.Secure.getInt(c.getContentResolver(), FONTS_KEY, 1) != 0;
        return Settings.Secure.getString(c.getContentResolver(), KEY);
    }

    void save(Context c) {
        try {
            boolean ok = Settings.Secure.putString(c.getContentResolver(), KEY, encode());
            XposedBridge.log("NyxLock: saved " + encode() + " ok=" + ok);
        } catch (Throwable t) {
            XposedBridge.log("NyxLock: save failed: " + t);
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
        // small numbers next to big ones belong to the date, not the time
        int tallest = 0;
        for (Digit d : out) if (!d.fixed) tallest = Math.max(tallest, d.view.getHeight());
        final int limit = (int) (tallest * 0.35f);
        out.removeIf(d -> !d.fixed && d.view.getHeight() < limit);
        return out;
    }

    private static void collect(View v, Class<?> clockType, View piece, List<Digit> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (piece == null && clockType.isInstance(v)) {
            // the small clocks shown next to notifications keep their stock place
            String name = v.getClass().getSimpleName();
            // the signature is a layer of its own without any digits: leave it where it is
            if (name.contains("Notification") || name.contains("Small") || name.contains("Signature")) return;
            if (isDesigned(v)) {
                collectParts(v, v, out);
                return;
            }
            piece = v;
        }
        if (piece != null && v != piece && isOtherPart(v)) return;
        boolean text = v instanceof TextView && isDigits((TextView) v);
        // some tall styles draw their digits as vector images instead of text
        boolean drawn = v.getClass().getSimpleName().endsWith("SvgView") && v.getWidth() > 0;
        if (piece != null && (text || drawn)) {
            out.add(new Digit(v, piece, false));
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int found = out.size();
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), clockType, piece, out);
            // an unknown clock style: move and resize the whole layer
            if (v == piece && out.size() == found && g.getChildCount() > 0) out.add(new Digit(v, piece, false));
        }
    }

    /** The Eastern aesthetics and Magazine styles are whole compositions. */
    private static boolean isDesigned(View clock) {
        String name = clock.getClass().getName();
        return name.startsWith("com.miui.clock.eastern.") || name.startsWith("com.miui.clock.aesthetics.")
                || name.startsWith("com.miui.clock.magazine.");
    }

    /** Everything a designed style shows, so it all moves together at its own size. */
    private static void collectParts(View v, View piece, List<Digit> out) {
        if (v.getVisibility() != View.VISIBLE || v.getWidth() == 0 || v.getHeight() == 0) return;
        if (v instanceof ViewGroup) {
            // a box with its own background has to move as one, or the background stays behind
            if (v != piece && v.getBackground() != null && v.getHeight() < piece.getHeight() * 0.9f) {
                out.add(new Digit(v, piece, true));
                return;
            }
            ViewGroup g = (ViewGroup) v;
            int found = out.size();
            for (int i = 0; i < g.getChildCount(); i++) collectParts(g.getChildAt(i), piece, out);
            if (out.size() == found && v != piece && !g.willNotDraw()) out.add(new Digit(v, piece, true));
        } else if (!(v instanceof TextView) || ((TextView) v).getText().length() > 0) {
            out.add(new Digit(v, piece, true));
        }
    }

    private static boolean idStartsWith(View v, String... words) {
        if (v.getId() == View.NO_ID) return false;
        try {
            for (String part : v.getResources().getResourceEntryName(v.getId()).toLowerCase(Locale.ROOT).split("_")) {
                for (String word : words) if (part.startsWith(word)) return true;
            }
        } catch (RuntimeException ignored) {
            // views made in code have ids without names
        }
        return false;
    }

    /** Date, weather and signature areas: never treated as the time. */
    private static boolean isOtherPart(View v) {
        String type = v.getClass().getSimpleName();
        return type.contains("TextAreaView") || type.contains("ContentAreaView")
                || idStartsWith(v, "date", "week", "signature", "battery", "weather", "lunar", "owner");
    }

    private static boolean isDigits(TextView v) {
        CharSequence text = v.getText();
        if (v.getWidth() == 0 || text == null || text.length() == 0) return false;
        // no letters, and none of the marks a date is written with
        return text.toString().matches("[^\\p{L}/.,\\-]*\\p{Nd}[^\\p{L}/.,\\-]*");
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

    /** The date views of every clock layer that holds digits. Designed styles move as a whole instead. */
    static List<View> dates(List<Digit> digits) {
        List<View> pieces = new ArrayList<>(), out = new ArrayList<>();
        for (Digit d : digits) if (!d.fixed && !pieces.contains(d.piece)) pieces.add(d.piece);
        for (View piece : pieces) {
            for (String type : new String[]{"DATE", "FULL_DATE", "FULL_DATE_WEEK", "WEEK", "FULL_WEEK"}) {
                String part = piece.getClass().getName() + " " + type;
                if (NO_PART.contains(part)) continue; // failing again on every frame made the editor slow
                try {
                    ClassLoader loader = piece.getClass().getClassLoader();
                    @SuppressWarnings({"unchecked", "rawtypes"})
                    Object value = Enum.valueOf((Class) loader.loadClass("com.miui.clock.module.ClockViewType"), type);
                    Object v = XposedHelpers.callMethod(piece, "getIClockView", value);
                    if (v instanceof View && v != piece) addDate((View) v, digits, out);
                } catch (Throwable ignored) {
                    NO_PART.add(part); // not every clock style has every part
                }
            }
            findDates(piece, piece, digits, out);
        }
        return out;
    }

    private static void findDates(View v, View piece, List<Digit> digits, List<View> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        boolean date = v != piece && (v.getClass().getSimpleName().contains("TextAreaView")
                || idStartsWith(v, "date", "week")
                || v instanceof TextView && isDateText(String.valueOf(((TextView) v).getText())));
        if (date && !holdsDigits(v, digits)) {
            addDate(v, digits, out);
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) findDates(g.getChildAt(i), piece, digits, out);
        }
    }

    /** A weekday, a month, "12/13", or a lone small number that was not counted as the time. */
    private static boolean isDateText(String s) {
        return s.matches("(?si).*\\b(mon|tue|wed|thu|fri|sat|sun)([a-z]*day)?\\b.*")
                || s.matches("(?si).*\\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\.? ?\\d{1,2}\\b.*")
                || s.matches("(?s)\\s*(\\d{1,2}\\s*)?[/.\\-]?\\s*(\\d{1,2})?\\s*") && !s.trim().isEmpty();
    }

    private static boolean holdsDigits(View v, List<Digit> digits) {
        for (Digit d : digits) if (within(d.view, v) || within(v, d.view)) return true;
        return false;
    }

    /** Skips anything that contains digits or is already covered, so nothing gets moved twice. */
    private static void addDate(View v, List<Digit> digits, List<View> out) {
        if (v.getVisibility() != View.VISIBLE || v.getWidth() == 0 || holdsDigits(v, digits)) return;
        for (View other : out) if (within(v, other) || within(other, v)) return;
        out.add(v);
    }

    private static boolean within(View child, View parent) {
        if (child == parent) return true;
        for (ViewParent p = child.getParent(); p != null; p = p.getParent()) if (p == parent) return true;
        return false;
    }

    private static RectF bounds(List<View> views) {
        RectF all = new RectF();
        for (View v : views) {
            float[] o = origin(v);
            all.union(o[0], o[1], o[0] + v.getWidth(), o[1] + v.getHeight());
        }
        return all;
    }

    /**
     * How far the date moves, in layout units. It stays right next to the moved and resized time,
     * on the side it started on, even if the style had left a wide gap between them.
     */
    float[] dateShift(List<View> dates, RectF time, View layer) {
        RectF date = bounds(dates);
        if (date.isEmpty()) return new float[]{0, 0};
        float layerW = layer.getWidth(), layerH = layer.getHeight(), gapMost = layerH * 0.02f;
        float w = time.width() * sx, h = time.height() * sy;
        RectF now = new RectF(time.centerX() - w / 2 + dx * layerW, time.top + dy * layerH, 0, 0);
        now.right = now.left + w;
        now.bottom = now.top + h;

        float top;
        if (date.bottom <= time.top + time.height() * 0.1f) {
            float gap = Math.max(0, Math.min(time.top - date.bottom, gapMost));
            top = now.top - gap - date.height();
            if (top < layerH * 0.05f) top = now.bottom + gap; // no room above the time
        } else if (date.top >= time.bottom - time.height() * 0.1f) {
            float gap = Math.max(0, Math.min(date.top - time.bottom, gapMost));
            top = now.bottom + gap;
            if (top + date.height() > layerH * 0.95f) top = now.top - gap - date.height();
        } else { // between the hour and the minutes, or beside them
            top = now.top + (date.centerY() - time.top) * sy - date.height() / 2;
        }

        float side = date.centerX() - time.centerX(), left;
        if (Math.abs(side) < time.width() * 0.08f) {
            left = now.centerX() - date.width() / 2;
        } else if (date.right <= time.left + time.width() * 0.1f) {
            left = now.left - Math.max(0, Math.min(time.left - date.right, gapMost)) - date.width();
        } else if (date.left >= time.right - time.width() * 0.1f) {
            left = now.right + Math.max(0, Math.min(date.left - time.right, gapMost));
        } else {
            left = side < 0 ? now.left + (date.left - time.left) : now.right - (time.right - date.right) - date.width();
        }
        left = Math.max(0, Math.min(left, layerW - date.width()));
        return new float[]{left - date.left, top - date.top};
    }

    /** Safe to call every frame: nothing is touched unless it differs from what is wanted. */
    void apply(List<Digit> digits) {
        RectF all = union(digits);
        for (Digit d : digits) {
            if (d.fixed) {
                // move the whole layer: moving single parts let the boxes inside it cut them off
                Matrix shift = null;
                if (moved()) {
                    shift = new Matrix();
                    shift.setTranslate(dx * d.piece.getWidth(), dy * d.piece.getHeight());
                    unclip(d.piece);
                }
                if (shift != null || moved.containsKey(d.piece)) transform(d.piece, shift);
                continue;
            }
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
                // a lower line also has to make room for the lengthened line above it
                m.postTranslate(0, (o[1] - all.top) * (sy - sy / tall));
                m.postTranslate(dx * d.piece.getWidth(), dy * d.piece.getHeight());
                unclip(d.view);
            } else if (!moved.containsKey(d.view)) {
                continue;
            }
            transform(d.view, m);
        }
        if (all == null) return;
        List<View> dates = dates(digits);
        float[] shift = moved() && !dates.isEmpty() ? dateShift(dates, all, digits.get(0).piece) : null;
        for (View date : dates) {
            Matrix m = null;
            if (shift != null) {
                m = new Matrix();
                m.setTranslate(shift[0], shift[1]);
                unclip(date);
            } else if (!moved.containsKey(date)) {
                continue;
            }
            Stretch.set(date, 1);
            transform(date, m);
        }
    }

    private static void unclip(View v) {
        for (ViewParent p = v.getParent(); p instanceof ViewGroup; p = p.getParent()) {
            if (((ViewGroup) p).getClipChildren()) ((ViewGroup) p).setClipChildren(false);
        }
    }

    private void transform(View v, Matrix m) {
        // compare with the view itself: MIUI's animations can clear the matrix behind our back
        if (!Objects.equals(m, v.getAnimationMatrix())) v.setAnimationMatrix(m);
        if (m == null) moved.remove(v);
        else moved.put(v, true);
    }

    private void applyFont(TextView v) {
        Font f = fonts.get(v);
        String use = fontsOn ? font : "";
        if (use.isEmpty() && weight == 0) {
            if (f != null) {
                restore(v, f);
                fonts.remove(v);
            }
            return;
        }
        String key = use + "|" + weight;
        boolean changedByMiui = f != null && v.getTypeface() != f.set;
        if (f != null && !changedByMiui && key.equals(f.key)) return;
        if (f == null) f = new Font();
        else if (!changedByMiui) restore(v, f);
        f.original = v.getTypeface();
        f.originalVariation = v.getFontVariationSettings();
        String variation = weight == 0 ? null : "'wght' " + weight;
        try {
            if (!use.isEmpty()) {
                v.setFontVariationSettings(null);
                v.setTypeface(typeface(variation));
            } else {
                v.setFontVariationSettings(null);
                v.setFontVariationSettings(variation);
            }
        } catch (RuntimeException e) {
            XposedBridge.log("NyxLock: font failed: " + e);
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
