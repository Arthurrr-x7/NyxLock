package com.arthur.nyxlock;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.provider.Settings;
import android.util.DisplayMetrics;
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
import java.util.regex.Pattern;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * The saved clock style, shared by both apps through one secure setting.
 * The digits are moved, stretched and restyled. The date moves along with them but keeps its size.
 */
final class Layout {
    static final String KEY = "nyxlock_layout3";
    static final String FONTS_KEY = "nyxlock_fonts_enabled";
    static final String GLASS_KEY = "nyxlock_glass_enabled";
    static volatile boolean fontsOn, glassOn; // the switches in the NyxLock app
    private static final java.util.Set<String> NO_PART = new java.util.HashSet<>();
    private static final HashMap<Integer, String[]> ID_PARTS = new HashMap<>();
    private static final Pattern TIME = Pattern.compile("[^\\p{L}/.,\\-]*\\p{Nd}[^\\p{L}/.,\\-]*");
    private static final Pattern DATE = Pattern.compile("(?si).*\\b((mon|tue|wed|thu|fri|sat|sun)([a-z]*day)?\\b"
            + "|(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\.? ?\\d{1,2}\\b).*");
    private static final Pattern NUMBER = Pattern.compile("\\s*(\\d{1,2}\\s*)?[/.\\-]?\\s*(\\d{1,2})?\\s*");
    float dx, dy, sx = 1, sy = 1; // offsets are fractions of the clock view, so they fit the scaled preview too
    int weight;                   // 0 keeps the font's own weight
    String font = "";             // "" keeps the style's own font, otherwise a font file path
    /** The kind of clock this was made on. Other kinds keep their stock place, so nothing lands off screen. */
    String family = "";
    /** Set by apply: the time's painted area before and after our changes, and how far it was pushed back. */
    final RectF base = new RectF(), shown = new RectF();
    final float[] keep = new float[2];
    /**
     * How far the editor moved the date, as fractions of the clock view. The lock screen uses the same
     * numbers instead of measuring again, because it cannot always measure the digits the same way.
     */
    private float dateX = Float.NaN, dateY = Float.NaN;
    boolean editing; // true in the editor, which does the measuring
    /** Set by apply: only tall clock designs can be resized. The others are just moved around. */
    boolean resizable;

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
        String s = family + ";" + dx + "," + dy + "," + sx + "," + sy + "," + weight + "," + font;
        return Float.isNaN(dateX) ? s : s + "|" + dateX + "|" + dateY;
    }

    void decode(String s) {
        reset();
        if (s == null || s.indexOf(';') < 0) return;
        try {
            String[] date = s.split("\\|");
            s = date[0];
            if (date.length == 3) {
                dateX = Float.parseFloat(date[1]);
                dateY = Float.parseFloat(date[2]);
            }
            family = s.substring(0, s.indexOf(';'));
            String[] p = s.substring(s.indexOf(';') + 1).split(",", 6);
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
        fontsOn = Settings.Secure.getInt(c.getContentResolver(), FONTS_KEY, 0) != 0;
        glassOn = Settings.Secure.getInt(c.getContentResolver(), GLASS_KEY, 0) != 0;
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

    static String familyOf(View piece) {
        String name = piece.getClass().getName();
        return name.substring(0, Math.max(0, name.lastIndexOf('.')));
    }

    boolean isFor(View piece) {
        return familyOf(piece).equals(family);
    }

    /** Call before changing anything: a new kind of clock starts from its stock look. */
    void adopt(View piece) {
        String now = familyOf(piece);
        if (now.equals(family)) return;
        reset();
        family = now;
    }

    void reset() {
        family = "";
        dateX = dateY = Float.NaN;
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
        for (Digit d : out) if (!d.fixed) tallest = Math.max(tallest, d.view.getMeasuredHeight());
        final int limit = (int) (tallest * 0.35f);
        out.removeIf(d -> !d.fixed && d.view.getMeasuredHeight() < limit);
        return out;
    }

    private static void collect(View v, Class<?> clockType, View piece, List<Digit> out) {
        if (v.getVisibility() != View.VISIBLE || isSheet(v)) return;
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

    /** The contents of the editor's pop-up panel (Clock, Font, colours). */
    static boolean isSheet(View v) {
        for (Class<?> c = v.getClass(); c != null && c != View.class && c != ViewGroup.class; c = c.getSuperclass()) {
            String name = c.getName();
            if (name.equals("miuix.bottomsheet.BottomSheetDragHandleView")) return true;
            if (!name.startsWith("com.miui.keyguard.editor.")) continue;
            if (name.endsWith("FontFilterView") || name.endsWith("EditorDialogTitleView")
                    || name.endsWith("EditorDialogNoTitleBarView") || name.endsWith("EditorDialogHorizontalRecyclerView")
                    || name.endsWith("StyleSelectorView")) return true;
        }
        return false;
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
        String[] parts = ID_PARTS.get(v.getId());
        if (parts == null) {
            try {
                parts = v.getResources().getResourceEntryName(v.getId()).toLowerCase(Locale.ROOT).split("_");
            } catch (RuntimeException e) {
                parts = new String[0]; // views made in code have ids without names
            }
            ID_PARTS.put(v.getId(), parts);
        }
        for (String part : parts) for (String word : words) if (part.startsWith(word)) return true;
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
        return TIME.matcher(text).matches();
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

    /** The full screen page the clock sits on. A small clock's own layer covers only the top of it. */
    static View page(View v) {
        DisplayMetrics screen = v.getResources().getDisplayMetrics();
        // never past a scaled view: that is the editor's preview, and it is a whole page itself
        while ((v.getHeight() < screen.heightPixels * 0.9f || v.getWidth() < screen.widthPixels * 0.9f)
                && v.getScaleX() == 1 && v.getParent() instanceof View) {
            v = (View) v.getParent();
        }
        return v;
    }

    private static boolean canResize(Digit d) {
        if (d.fixed) return false;
        if (familyOf(d.piece).contains(".oversize")) return true; // Xiaomi's own tall style
        return d.view instanceof TextView && Stretch.supports(d.view) && Stretch.narrow((TextView) d.view);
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
        return DATE.matcher(s).matches() || NUMBER.matcher(s).matches() && !s.trim().isEmpty();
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
    float[] dateShift(List<View> dates, RectF time, RectF now, View layer) {
        RectF date = bounds(dates);
        if (date.isEmpty()) return new float[]{0, 0};
        View page = page(layer);
        float[] corner = origin(page);
        float pageTop = corner[1] + page.getHeight() * 0.05f, pageBottom = corner[1] + page.getHeight() * 0.95f;
        float gapMost = page.getHeight() * 0.02f;
        float grown = time.height() > 0 ? now.height() / time.height() : 1;

        float top;
        if (date.bottom <= time.top + time.height() * 0.1f) {
            float gap = Math.max(0, Math.min(time.top - date.bottom, gapMost));
            top = now.top - gap - date.height();
            if (top < pageTop) top = now.bottom + gap; // no room above the time
        } else if (date.top >= time.bottom - time.height() * 0.1f) {
            float gap = Math.max(0, Math.min(date.top - time.bottom, gapMost));
            top = now.bottom + gap;
            if (top + date.height() > pageBottom) top = now.top - gap - date.height();
        } else { // between the hour and the minutes, or beside them
            top = now.top + (date.centerY() - time.top) * grown - date.height() / 2;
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
        left = Math.max(corner[0], Math.min(left, corner[0] + page.getWidth() - date.width()));
        return new float[]{left - date.left, top - date.top};
    }

    /**
     * Styles one preview's (or the lock screen's) digits. Safe to call every frame: nothing is touched
     * unless it differs from what is wanted.
     */
    void apply(List<Digit> found) {
        List<Digit> digits = new ArrayList<>();
        for (Digit d : found) {
            if (familyOf(d.piece).equals(family)) digits.add(d);
            else restoreStock(d);
        }
        base.setEmpty();
        shown.setEmpty();
        keep[0] = keep[1] = 0;
        for (Digit d : digits) if (!d.fixed && d.view instanceof TextView) applyFont((TextView) d.view);
        resizable = !found.isEmpty();
        for (Digit d : digits.isEmpty() ? found : digits) resizable &= canResize(d);
        // a size saved with a tall font is kept, but not forced onto a font that cannot take it
        float sx = resizable ? this.sx : 1, sy = resizable ? this.sy : 1;
        RectF all = union(digits);
        if (all == null) {
            // nothing of ours here, but the editor still needs to know where the time is
            for (Digit d : found) base.union(area(d, 1));
            shown.set(base);
            return;
        }
        View layer = digits.get(0).piece;
        Matrix[] matrices = new Matrix[digits.size()];
        for (int i = 0; i < matrices.length; i++) {
            Digit d = digits.get(i);
            View v = d.view;
            boolean text = !d.fixed && v instanceof TextView;
            // taller than wide: text keeps its proportions and Stretch lengthens the strokes instead
            float tall = text && Stretch.supports(v) && sy > sx * 1.02f ? sy / sx : 1;
            Stretch.set(v, tall);
            float[] o = origin(v);
            Matrix m = new Matrix();
            if (!d.fixed) {
                // one shared pivot keeps hour and minute layers together
                m.setScale(sx, sy / tall, all.centerX() - o[0], all.top - o[1]);
                // a lower line also has to make room for the lengthened line above it
                m.postTranslate(0, (o[1] - all.top) * (sy - sy / tall));
            }
            m.postTranslate(dx * d.piece.getWidth(), dy * d.piece.getHeight());
            matrices[i] = m;
            base.union(area(d, 1));
            RectF to = d.fixed ? new RectF(0, 0, v.getWidth(), v.getHeight()) : Ink.of(v, tall);
            m.mapRect(to);
            to.offset(o[0], o[1]);
            shown.union(to);
        }
        if (editing && moved()) keepInside(layer, digits.get(0).fixed);
        for (int i = 0; i < matrices.length; i++) {
            Digit d = digits.get(i);
            // designed styles move as a whole layer: moving single parts let the boxes inside cut them off
            View target = d.fixed ? d.piece : d.view;
            Matrix m = null;
            if (moved()) {
                m = d.fixed ? new Matrix() : matrices[i];
                if (d.fixed) m.setTranslate(dx * d.piece.getWidth(), dy * d.piece.getHeight());
                m.postTranslate(keep[0], keep[1]);
                unclip(target);
            } else if (!moved.containsKey(target)) {
                continue;
            }
            transform(target, m);
        }
        List<View> dates = dates(digits);
        float[] shift = moved() && !dates.isEmpty() ? dateMove(dates, layer) : null;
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

    /** Glass applies to any clock drawn as text, moved or not. Call after apply, so it sees the new place. */
    static void glaze(List<Digit> digits) {
        for (Digit d : digits) if (!d.fixed) Stretch.glass(d.view, glassOn);
    }

    /** The editor measures where the date goes; the lock screen repeats what the editor saved. */
    float[] dateMove(List<View> dates, View layer) {
        if (!editing && !Float.isNaN(dateX)) {
            return new float[]{dateX * layer.getWidth(), dateY * layer.getHeight()};
        }
        float[] shift = dateShift(dates, base, shown, layer);
        if (editing) {
            dateX = shift[0] / layer.getWidth();
            dateY = shift[1] / layer.getHeight();
        }
        return shift;
    }

    private static RectF area(Digit d, float tall) {
        float[] o = origin(d.view);
        RectF r = d.fixed ? new RectF(0, 0, d.view.getWidth(), d.view.getHeight()) : Ink.of(d.view, tall);
        r.offset(o[0], o[1]);
        return r;
    }

    /** Never lets the time leave the screen: fills keep with the push needed and moves shown by it. */
    private void keepInside(View layer, boolean designed) {
        View page = page(layer);
        float[] o = origin(page);
        keep[0] = push(shown.left - o[0], shown.right - o[0], page.getWidth(), designed);
        keep[1] = push(shown.top - o[1], shown.bottom - o[1], page.getHeight(), designed);
        shown.offset(keep[0], keep[1]);
    }

    private static float push(float from, float to, float room, boolean designed) {
        // a designed or oversized clock may hang over the edge, but its middle stays on screen
        if (designed || to - from >= room) {
            float middle = (from + to) / 2;
            return Math.max(0, Math.min(room, middle)) - middle;
        }
        return from < 0 ? -from : to > room ? room - to : 0;
    }

    private void restoreStock(Digit d) {
        Stretch.set(d.view, 1);
        View target = d.fixed ? d.piece : d.view;
        if (moved.containsKey(target)) transform(target, null);
        Font f = fonts.remove(d.view);
        if (f != null) restore((TextView) d.view, f);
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
