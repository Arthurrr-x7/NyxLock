package com.arthur.nyxlock;

import android.content.Context;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.fonts.SystemFonts;
import android.graphics.text.PositionedGlyphs;
import android.graphics.text.TextRunShaper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import de.robv.android.xposed.XposedBridge;

/** The phone's fonts and a width slider, placed inside Xiaomi's own Font tab. */
final class FontSection {
    static final String TAG = "nyxlock_fonts";
    static final String WIDTH_TAG = "nyxlock_width";

    static void addTo(ViewGroup fontTab) {
        fontTab.post(() -> {
            try {
                add(fontTab);
            } catch (Throwable t) {
                XposedBridge.log("NyxLock: could not add fonts to the sheet: " + t);
            }
        });
    }

    private static void add(ViewGroup fontTab) {
        Editor editor = Editor.current();
        if (editor == null || fontTab.findViewWithTag(TAG) != null) return;
        LinearLayout column = column(fontTab);
        Context context = fontTab.getContext();
        float d = context.getResources().getDisplayMetrics().density;
        if (column == null) {
            XposedBridge.log("NyxLock: no list found in the font tab");
            return;
        }

        LinearLayout section = new LinearLayout(context);
        section.setTag(TAG);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding((int) (20 * d), (int) (8 * d), (int) (20 * d), (int) (8 * d));
        LinearLayout row = Layout.fontsOn ? fontRow(section, context, editor, d) : null;

        LinearLayout wide = new LinearLayout(context);
        wide.setTag(WIDTH_TAG);
        wide.setOrientation(LinearLayout.VERTICAL);
        wide.setVisibility(editor.layout.resizable ? View.VISIBLE : View.GONE);
        wide.addView(label(context, "Width"));
        SeekBar width = new SeekBar(context);
        width.setMax(160); // 40% to 200%
        width.setProgress(Math.round(editor.layout.sx * 100) - 40);
        width.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (!fromUser) return;
                editor.adopt();
                editor.layout.sx = (value + 40) / 100f;
                editor.changed();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
        style(width, d);
        wide.addView(width, new LinearLayout.LayoutParams(-1, (int) (40 * d)));
        section.addView(wide);
        column.addView(section, 0, new LinearLayout.LayoutParams(-1, -2));
        if (row != null) fill(row, editor, d);
    }

    private static LinearLayout fontRow(LinearLayout section, Context context, Editor editor, float d) {
        section.addView(label(context, "More fonts"));
        LinearLayout row = new LinearLayout(context);
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        // keep the sheet from treating a sideways swipe on the fonts as its own drag
        scroll.setOnTouchListener((v, e) -> {
            v.getParent().requestDisallowInterceptTouchEvent(true);
            return false;
        });
        section.addView(scroll);
        return row;
    }

    /** Opening font files is slow, so it happens in the background, once. */
    private static void fill(LinearLayout row, Editor editor, float d) {
        new Thread(() -> {
            try {
                List<Choice> fonts = load();
                row.post(() -> addChips(row, fonts, editor, d));
            } catch (Throwable t) {
                XposedBridge.log("NyxLock: could not load fonts: " + t);
            }
        }).start();
    }

    private static void addChips(LinearLayout row, List<Choice> fonts, Editor editor, float d) {
        List<View> chips = new ArrayList<>();
        List<Choice> all = new ArrayList<>();
        all.add(new Choice("", null));
        all.addAll(fonts);
        for (Choice font : all) {
            TextView chip = new TextView(row.getContext());
            chip.setText(font.path.isEmpty() ? "Auto" : "35");
            chip.setTextSize(font.path.isEmpty() ? 14 : 22);
            chip.setTextColor(0xFFFFFFFF);
            chip.setGravity(Gravity.CENTER);
            if (font.face != null) chip.setTypeface(font.face);
            chip.setBackground(background(d, font.path.equals(editor.layout.font)));
            chip.setOnClickListener(v -> {
                editor.adopt();
                editor.layout.font = font.path;
                for (View other : chips) other.setBackground(background(d, other == v));
                editor.changed();
            });
            chips.add(chip);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (56 * d), (int) (56 * d));
            lp.rightMargin = (int) (8 * d);
            row.addView(chip, lp);
        }
    }

    /** A thick rounded bar with a white knob, like the slider already in this sheet. */
    private static void style(SeekBar bar, float d) {
        int height = (int) (28 * d);
        GradientDrawable track = pill(0x33FFFFFF, height), fill = pill(0xFF0A84FF, height);
        LayerDrawable layers = new LayerDrawable(new Drawable[]{track,
                new ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL)});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        layers.setLayerHeight(0, height);
        layers.setLayerHeight(1, height);
        layers.setLayerGravity(0, Gravity.CENTER_VERTICAL);
        layers.setLayerGravity(1, Gravity.CENTER_VERTICAL);
        bar.setProgressDrawable(layers);
        bar.setProgressTintList(null);
        GradientDrawable knob = pill(0xFFFFFFFF, height);
        knob.setSize((int) (22 * d), (int) (22 * d));
        bar.setThumb(knob);
        bar.setThumbTintList(null);
        bar.setSplitTrack(false);
        bar.setPadding((int) (14 * d), 0, (int) (14 * d), 0);
    }

    private static GradientDrawable pill(int colour, int height) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(colour);
        g.setCornerRadius(height / 2f);
        return g;
    }

    /** The first vertical list inside the font tab, or the list the tab itself sits in. */
    private static LinearLayout column(ViewGroup root) {
        List<View> queue = new ArrayList<>();
        queue.add(root);
        for (int i = 0; i < queue.size(); i++) {
            View v = queue.get(i);
            if (v instanceof LinearLayout && ((LinearLayout) v).getOrientation() == LinearLayout.VERTICAL) {
                return (LinearLayout) v;
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int c = 0; c < g.getChildCount(); c++) queue.add(g.getChildAt(c));
            }
        }
        return root.getParent() instanceof LinearLayout ? (LinearLayout) root.getParent() : null;
    }

    private static final class Choice {
        final String path;
        final Typeface face;

        Choice(String path, Typeface face) {
            this.path = path;
            this.face = face;
        }
    }

    private static List<Choice> cache;

    /** One font per family, in name order, and only fonts that draw their own digits. */
    private static synchronized List<Choice> load() {
        if (cache != null) return cache;
        TreeMap<String, File> families = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (android.graphics.fonts.Font f : SystemFonts.getAvailableFonts()) {
            File file = f.getFile();
            if (file == null || file.getName().contains("Italic") || file.getName().contains("Emoji")) continue;
            String family = file.getName().split("[-_.\\[]")[0];
            File kept = families.get(family);
            // the regular cut stands for the family; otherwise the shortest name, to stay the same every time
            if (kept == null || rank(file).compareTo(rank(kept)) < 0) families.put(family, file);
        }
        List<Choice> own = new ArrayList<>(), all = new ArrayList<>();
        for (File file : families.values()) {
            try {
                Typeface face = new Typeface.Builder(file).build();
                if (face == null) continue;
                Choice choice = new Choice(file.getPath(), face);
                all.add(choice);
                if (drawsDigits(face, file)) own.add(choice);
            } catch (RuntimeException ignored) {
                // a broken font file is simply not offered
            }
        }
        cache = own.isEmpty() ? all : own;
        return cache;
    }

    private static String rank(File file) {
        String name = file.getName();
        return (name.contains("Regular") ? "0" : "1") + String.format(java.util.Locale.ROOT, "%03d", name.length()) + name;
    }

    /** False for fonts of other scripts, whose digits would come from the system font and look alike. */
    private static boolean drawsDigits(Typeface face, File file) {
        Paint paint = new Paint();
        paint.setTypeface(face);
        PositionedGlyphs glyphs = TextRunShaper.shapeTextRun("0123456789", 0, 10, 0, 10, 0, 0, false, paint);
        for (int i = 0; i < glyphs.glyphCount(); i++) {
            File used = glyphs.getFont(i).getFile();
            if (used != null && !used.equals(file)) return false;
        }
        return true;
    }

    private static TextView label(Context context, String text) {
        TextView v = new TextView(context);
        v.setText(text);
        v.setTextColor(0x99FFFFFF);
        v.setTextSize(13);
        float d = context.getResources().getDisplayMetrics().density;
        v.setPadding(0, (int) (6 * d), 0, (int) (8 * d));
        return v;
    }

    private static GradientDrawable background(float d, boolean selected) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x26FFFFFF);
        g.setCornerRadius(14 * d);
        if (selected) g.setStroke((int) (2 * d), 0xFF0A84FF);
        return g;
    }
}
