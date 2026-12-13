package com.krishna.lockclock;

import android.content.Context;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.fonts.SystemFonts;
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
    private static final String TAG = "lockclock_fonts";

    static void addTo(ViewGroup fontTab) {
        fontTab.post(() -> {
            try {
                add(fontTab);
            } catch (Throwable t) {
                XposedBridge.log("LockClock: could not add fonts to the sheet: " + t);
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
            XposedBridge.log("LockClock: no list found in the font tab");
            return;
        }

        LinearLayout section = new LinearLayout(context);
        section.setTag(TAG);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding((int) (20 * d), (int) (8 * d), (int) (20 * d), (int) (8 * d));
        section.addView(label(context, "More fonts"));

        LinearLayout row = new LinearLayout(context);
        List<View> chips = new ArrayList<>();
        List<String> paths = paths();
        for (String path : paths) {
            TextView chip = new TextView(context);
            chip.setText(path.isEmpty() ? "Auto" : "35");
            chip.setTextSize(path.isEmpty() ? 14 : 22);
            chip.setTextColor(0xFFFFFFFF);
            chip.setGravity(Gravity.CENTER);
            try {
                if (!path.isEmpty()) chip.setTypeface(new Typeface.Builder(new File(path)).build());
            } catch (RuntimeException e) {
                continue; // a broken font file is simply not offered
            }
            chip.setBackground(background(d, path.equals(editor.layout.font)));
            chip.setOnClickListener(v -> {
                editor.layout.font = path;
                for (View other : chips) other.setBackground(background(d, other == v));
                editor.changed();
            });
            chips.add(chip);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (56 * d), (int) (56 * d));
            lp.rightMargin = (int) (8 * d);
            row.addView(chip, lp);
        }
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        // keep the sheet from treating a sideways swipe on the fonts as its own drag
        scroll.setOnTouchListener((v, e) -> {
            v.getParent().requestDisallowInterceptTouchEvent(true);
            return false;
        });
        section.addView(scroll);

        section.addView(label(context, "Width"));
        SeekBar width = new SeekBar(context);
        width.setMax(160); // 40% to 200%
        width.setProgress(Math.round(editor.layout.sx * 100) - 40);
        width.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (!fromUser) return;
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
        section.addView(width, new LinearLayout.LayoutParams(-1, (int) (40 * d)));
        column.addView(section, 0, new LinearLayout.LayoutParams(-1, -2));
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

    private static List<String> paths() {
        TreeMap<String, String> byName = new TreeMap<>();
        for (android.graphics.fonts.Font f : SystemFonts.getAvailableFonts()) {
            File file = f.getFile();
            // Noto files are mostly for other scripts and have no clock digits of their own
            if (file == null || file.getName().startsWith("Noto") || file.getName().contains("Italic")
                    || file.getName().contains("Emoji")) continue;
            byName.put(file.getName(), file.getPath());
        }
        List<String> out = new ArrayList<>();
        out.add("");
        out.addAll(byName.values());
        return out;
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
