package com.arthur.nyxlock;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

import de.robv.android.xposed.XposedBridge;

/** The "+ Widget" box under the time in the lock screen editor, as on ColorOS. */
final class EditorWidgets {
    private static final String TAG = "nyxlock_widget_box";
    private static final int MOST = 4;

    static void attach(Activity activity) {
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        if (decor.findViewWithTag(TAG) != null) return;
        float d = activity.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(activity);
        box.setTag(TAG);
        box.setGravity(Gravity.CENTER);
        GradientDrawable edge = new GradientDrawable();
        edge.setCornerRadius(16 * d);
        edge.setColor(0x14FFFFFF);
        edge.setStroke((int) Math.max(1, d), 0x66FFFFFF);
        box.setBackground(edge);
        box.setElevation(20 * d);
        box.setVisibility(View.GONE);
        decor.addView(box, new FrameLayout.LayoutParams(-2, (int) (52 * d)));
        fill(activity, box);
        decor.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                follow(activity, box, d);
            } catch (Throwable t) {
                XposedBridge.log(t);
            }
            return true;
        });
    }

    private static void follow(Activity activity, View box, float d) {
        Editor editor = Editor.of(activity);
        boolean show = editor != null && editor.widgetsTop > 0;
        int visibility = show ? View.VISIBLE : View.GONE;
        if (box.getVisibility() != visibility) box.setVisibility(visibility);
        if (!show) return;
        View parent = (View) box.getParent();
        ViewGroup.LayoutParams p = box.getLayoutParams();
        int wide = Math.round(parent.getWidth() * editor.previewScale * 0.86f);
        if (p.width != wide) {
            p.width = wide;
            box.setLayoutParams(p);
            return;
        }
        int[] own = new int[2];
        parent.getLocationOnScreen(own);
        float x = (parent.getWidth() - box.getWidth()) / 2f - box.getLeft();
        float y = editor.widgetsTop + 8 * d - own[1] - box.getTop();
        if (Math.abs(box.getTranslationX() - x) > 0.5f) box.setTranslationX(x);
        if (Math.abs(box.getTranslationY() - y) > 0.5f) box.setTranslationY(y);
    }

    private static List<Items.Item> items(Activity a) {
        return Items.decode(Settings.Secure.getString(a.getContentResolver(), Widgets.KEY));
    }

    private static void save(Activity a, LinearLayout box, List<Items.Item> items) {
        try {
            Settings.Secure.putString(a.getContentResolver(), Widgets.KEY, Items.encode(items));
        } catch (Throwable t) {
            XposedBridge.log("NyxLock: could not save widgets: " + t);
            Toast.makeText(a, "Could not save widgets", Toast.LENGTH_LONG).show();
        }
        fill(a, box);
    }

    /** A chip for each chosen widget (tap to remove), then the add button. */
    private static void fill(Activity a, LinearLayout box) {
        box.removeAllViews();
        List<Items.Item> items = items(a);
        for (Items.Item item : items) {
            chip(a, box, "\u2212 " + Catalog.shortName(a, item.key), v -> {
                List<Items.Item> now = items(a);
                now.removeIf(i -> i.key.equals(item.key));
                save(a, box, now);
            });
        }
        if (items.size() < MOST) {
            chip(a, box, items.isEmpty() ? "\uff0b Widget" : "\uff0b", v -> WidgetSheet.show(a, items(a), item -> {
                List<Items.Item> now = items(a);
                now.add(item);
                save(a, box, now);
            }));
        }
    }

    private static void chip(Activity a, LinearLayout box, String label, View.OnClickListener tap) {
        float d = a.getResources().getDisplayMetrics().density;
        TextView chip = new TextView(a);
        chip.setText(label);
        chip.setTextSize(12);
        chip.setTextColor(0xFFFFFFFF);
        chip.setSingleLine();
        chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chip.setMaxWidth((int) (90 * d));
        chip.setPadding((int) (8 * d), (int) (8 * d), (int) (8 * d), (int) (8 * d));
        chip.setOnClickListener(tap);
        box.addView(chip);
    }
}
