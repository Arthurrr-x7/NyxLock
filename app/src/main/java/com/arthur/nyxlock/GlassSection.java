package com.arthur.nyxlock;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

import de.robv.android.xposed.XposedBridge;

/** The Liquid Glass button and its sliders, placed under Xiaomi's Effects row. */
final class GlassSection {
    private static final String TAG = "nyxlock_glass";
    private static final String[] EFFECTS = {"Solid", "Blend", "Overlap"};
    private static final int[] TINTS = {0, 0xFFFFFFFF, 0xFF202020, 0xFFFF5A5F, 0xFFFF9F43, 0xFFFFD93D,
            0xFF6BD66B, 0xFF4FD1D9, 0xFF4A90FF, 0xFFA678F0, 0xFFFF7AC3};

    static void addTo(ViewGroup fontTab) {
        // a moment later, so the Effects row is there to be found
        fontTab.postDelayed(() -> {
            try {
                add(fontTab);
            } catch (Throwable t) {
                XposedBridge.log("NyxLock: could not add Liquid Glass to the sheet: " + t);
            }
        }, 120);
    }

    private static void add(ViewGroup fontTab) {
        Editor editor = Editor.current();
        View root = fontTab.getRootView();
        if (editor == null || !Layout.glassOn || root.findViewWithTag(TAG) != null) return;
        Context context = fontTab.getContext();
        float d = context.getResources().getDisplayMetrics().density;

        LinearLayout section = new LinearLayout(context);
        section.setTag(TAG);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding((int) (20 * d), (int) (6 * d), (int) (20 * d), (int) (10 * d));
        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.VERTICAL);

        TextView button = new TextView(context);
        button.setText("Liquid Glass");
        button.setTextSize(15);
        button.setTextColor(0xFFFFFFFF);
        button.setGravity(Gravity.CENTER);
        button.setPadding((int) (20 * d), (int) (12 * d), (int) (20 * d), (int) (12 * d));
        Runnable show = () -> {
            button.setBackground(chip(d, 0x26FFFFFF, Look.selected));
            controls.setVisibility(Look.selected ? View.VISIBLE : View.GONE);
        };
        button.setOnClickListener(v -> {
            Look.selected = !Look.selected;
            show.run();
            changed(editor, context);
        });
        section.addView(button, new LinearLayout.LayoutParams(-2, -2));

        slider(controls, editor, d, "Background blur", 20, Look.blur, value -> Look.blur = value);
        slider(controls, editor, d, "Refraction", 200, Look.bend, value -> Look.bend = value);
        slider(controls, editor, d, "Transparency", 100, Look.clear, value -> Look.clear = value);
        slider(controls, editor, d, "Tint strength", 100, Look.tint, value -> Look.tint = value);
        tints(controls, editor, d);
        section.addView(controls);
        show.run();

        // picking one of Xiaomi's own fills turns the glass off
        watch(root, section, () -> {
            Look.selected = false;
            show.run();
            changed(editor, context);
        });
        place(root, fontTab, section);
    }

    private static void changed(Editor editor, Context context) {
        Look.save(context);
        editor.changed();
    }

    private static void slider(LinearLayout into, Editor editor, float d, String name, int max, int now,
                               IntConsumer set) {
        Context context = into.getContext();
        into.addView(label(context, name));
        SeekBar bar = new SeekBar(context);
        bar.setMax(max);
        bar.setProgress(now);
        bar.setProgressTintList(ColorStateList.valueOf(0xFF0A84FF));
        bar.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
        // the sheet must not take a sideways drag for its own
        bar.setOnTouchListener((v, e) -> {
            v.getParent().requestDisallowInterceptTouchEvent(true);
            return false;
        });
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar b, int value, boolean fromUser) {
                if (!fromUser) return;
                set.accept(value);
                editor.changed(); // redraws; the look itself is saved when the finger lifts
            }

            @Override
            public void onStartTrackingTouch(SeekBar b) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar b) {
                Look.save(context);
            }
        });
        into.addView(bar, new LinearLayout.LayoutParams(-1, (int) (36 * d)));
    }

    private static void tints(LinearLayout into, Editor editor, float d) {
        Context context = into.getContext();
        into.addView(label(context, "Tint colour"));
        LinearLayout row = new LinearLayout(context);
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        scroll.setOnTouchListener((v, e) -> {
            v.getParent().requestDisallowInterceptTouchEvent(true);
            return false;
        });
        List<TextView> chips = new ArrayList<>();
        for (int colour : TINTS) {
            TextView chip = new TextView(context);
            chip.setText(colour == 0 ? "Auto" : "");
            chip.setTextColor(0xFFFFFFFF);
            chip.setTextSize(11);
            chip.setGravity(Gravity.CENTER);
            chip.setBackground(chip(d, colour == 0 ? 0x26FFFFFF : colour, colour == Look.colour));
            chip.setOnClickListener(v -> {
                Look.colour = colour;
                for (int i = 0; i < chips.size(); i++) {
                    chips.get(i).setBackground(chip(d, TINTS[i] == 0 ? 0x26FFFFFF : TINTS[i], TINTS[i] == colour));
                }
                changed(editor, context);
            });
            chips.add(chip);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (40 * d), (int) (40 * d));
            lp.rightMargin = (int) (8 * d);
            row.addView(chip, lp);
        }
        into.addView(scroll);
    }

    /** Right after the Effects row if it can be found, otherwise at the top of the tab. */
    private static void place(View root, ViewGroup fontTab, View section) {
        List<TextView> found = new ArrayList<>();
        labels(root, found);
        if (!found.isEmpty()) {
            // climb to the row that holds all the effects, then to the list that holds that row
            View row = found.get(0);
            while (row.getParent() instanceof View && found.size() > 1 && !inside(found.get(1), row)) {
                row = (View) row.getParent();
            }
            while (row.getParent() instanceof View) {
                ViewParent parent = row.getParent();
                if (parent instanceof LinearLayout
                        && ((LinearLayout) parent).getOrientation() == LinearLayout.VERTICAL) {
                    LinearLayout list = (LinearLayout) parent;
                    list.addView(section, list.indexOfChild(row) + 1, new LinearLayout.LayoutParams(-1, -2));
                    return;
                }
                row = (View) parent;
            }
        }
        XposedBridge.log("NyxLock: Effects row not found, Liquid Glass goes on top");
        View fonts = fontTab.findViewWithTag(FontSection.TAG);
        if (fonts != null && fonts.getParent() instanceof LinearLayout) {
            ((LinearLayout) fonts.getParent()).addView(section, 0, new LinearLayout.LayoutParams(-1, -2));
        } else {
            fontTab.addView(section);
        }
    }

    private static boolean inside(View child, View parent) {
        for (Object p = child; p instanceof View; p = ((View) p).getParent()) if (p == parent) return true;
        return false;
    }

    private static void labels(View v, List<TextView> out) {
        if (v instanceof TextView) {
            String text = String.valueOf(((TextView) v).getText());
            for (String effect : EFFECTS) if (effect.equals(text)) out.add((TextView) v);
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) labels(g.getChildAt(i), out);
        }
    }

    /** Tells when Solid or Blend is tapped, without taking the tap away from Xiaomi. */
    private static void watch(View root, View section, Runnable off) {
        Editor.onEffectTap = (x, y) -> {
            if (!Look.selected || !section.isShown()) return;
            List<TextView> found = new ArrayList<>();
            labels(root, found);
            for (TextView t : found) {
                if ("Overlap".contentEquals(t.getText())) continue; // depth works together with glass
                int[] at = new int[2];
                t.getLocationOnScreen(at);
                if (x >= at[0] && x < at[0] + t.getWidth() && y >= at[1] && y < at[1] + t.getHeight()) off.run();
            }
        };
    }

    private static TextView label(Context context, String text) {
        TextView v = new TextView(context);
        v.setText(text);
        v.setTextColor(0x99FFFFFF);
        v.setTextSize(13);
        float d = context.getResources().getDisplayMetrics().density;
        v.setPadding(0, (int) (10 * d), 0, (int) (4 * d));
        return v;
    }

    private static GradientDrawable chip(float d, int colour, boolean selected) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(colour);
        g.setCornerRadius(14 * d);
        if (selected) g.setStroke((int) (2.5f * d), 0xFF0A84FF);
        return g;
    }
}
