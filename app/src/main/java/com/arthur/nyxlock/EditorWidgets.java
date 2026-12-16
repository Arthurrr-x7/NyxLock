package com.arthur.nyxlock;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XposedBridge;

/**
 * The dashed "+ Widget" frame under the time in the lock screen editor. Changes are shown at once and
 * saved when Apply is pressed; leaving with Cancel drops them.
 */
final class EditorWidgets {
    private static final String TAG = "nyxlock_widget_box";
    private static List<Items.Item> pending;
    private static WeakReference<LinearLayout> shown = new WeakReference<>(null);
    private static boolean changed;

    static void attach(Activity activity) {
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        if (decor.findViewWithTag(TAG) != null) return;
        float d = activity.getResources().getDisplayMetrics().density;
        pending = Items.decode(Settings.Secure.getString(activity.getContentResolver(), Widgets.KEY));
        changed = false;
        LinearLayout box = new LinearLayout(activity);
        box.setTag(TAG);
        box.setGravity(Gravity.CENTER);
        GradientDrawable edge = new GradientDrawable();
        edge.setCornerRadius(18 * d);
        edge.setColor(0x14FFFFFF);
        edge.setStroke(Math.round(1.2f * d), 0x99FFFFFF, 6 * d, 4 * d);
        box.setBackground(edge);
        box.setElevation(20 * d);
        box.setVisibility(View.GONE);
        decor.addView(box, new FrameLayout.LayoutParams(-2, -2));
        shown = new WeakReference<>(box);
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

    private static void follow(Activity activity, LinearLayout box, float d) {
        Editor editor = Editor.of(activity);
        boolean show = editor != null && editor.widgetsTop > 0;
        int visibility = show ? View.VISIBLE : View.GONE;
        if (box.getVisibility() != visibility) box.setVisibility(visibility);
        if (!show) return;
        View parent = (View) box.getParent();
        ViewGroup.LayoutParams p = box.getLayoutParams();
        int wide = Math.round(parent.getWidth() * editor.previewScale * 0.9f);
        if (p.width != wide && wide > 0) {
            p.width = wide;
            box.setLayoutParams(p);
            fill(activity, box);
            return;
        }
        int[] own = new int[2];
        parent.getLocationOnScreen(own);
        float x = (parent.getWidth() - box.getWidth()) / 2f - box.getLeft();
        float y = editor.widgetsTop + 8 * d - own[1] - box.getTop();
        if (Math.abs(box.getTranslationX() - x) > 0.5f) box.setTranslationX(x);
        if (Math.abs(box.getTranslationY() - y) > 0.5f) box.setTranslationY(y);
    }

    /** Whether a touch is on the editor's Apply button. */
    static void touched(Activity activity, MotionEvent e) {
        if (changed && e.getActionMasked() == MotionEvent.ACTION_UP
                && onApply(activity.getWindow().getDecorView(), e.getRawX(), e.getRawY())) {
            commit(activity);
        }
    }

    private static boolean onApply(View v, float x, float y) {
        if (v.getVisibility() != View.VISIBLE) return false;
        if (v instanceof TextView && "Apply".contentEquals(((TextView) v).getText())) {
            int[] at = new int[2];
            v.getLocationOnScreen(at);
            float slack = 16 * v.getResources().getDisplayMetrics().density;
            return x >= at[0] - slack && x <= at[0] + v.getWidth() + slack
                    && y >= at[1] - slack && y <= at[1] + v.getHeight() + slack;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (onApply(g.getChildAt(i), x, y)) return true;
        }
        return false;
    }

    static void commit(Context c) {
        if (pending == null || !changed) return;
        try {
            Settings.Secure.putString(c.getContentResolver(), Widgets.KEY, Items.encode(pending));
            changed = false;
        } catch (Throwable t) {
            XposedBridge.log("NyxLock: could not save widgets: " + t);
            Toast.makeText(c, "Could not save widgets", Toast.LENGTH_LONG).show();
        }
    }

    private static void add(Activity a, Items.Item item) {
        if (Items.used(pending) + item.units() > Items.UNITS) {
            Toast.makeText(a, "No room: remove a widget first", Toast.LENGTH_SHORT).show();
            return;
        }
        pending.add(item);
        changed = true;
        LinearLayout box = shown.get();
        if (box != null) fill(a, box);
    }

    /** The chosen widgets as live tiles, then the add button while there is room. */
    private static void fill(Activity a, LinearLayout box) {
        box.removeAllViews();
        float d = a.getResources().getDisplayMetrics().density;
        int wide = box.getLayoutParams().width > 0 ? box.getLayoutParams().width : Math.round(280 * d);
        int pad = Math.round(4 * d), unit = (wide - 2 * pad) / Items.UNITS;
        box.setPadding(pad, pad, pad, pad);
        box.setMinimumHeight(unit + 2 * pad);
        for (Items.Item item : new ArrayList<>(pending)) {
            Tile tile = new Tile(a, item, false);
            tile.badge = true;
            tile.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    boolean onBadge = e.getX() < 24 * d && e.getY() < 24 * d;
                    if (!onBadge && (item.kind.startsWith("device") || item.kind.startsWith("event"))) {
                        configure(a, item);
                    } else if (onBadge) {
                        pending.remove(item);
                        changed = true;
                        fill(a, box);
                    }
                }
                return true;
            });
            box.addView(tile, new LinearLayout.LayoutParams(item.units() * unit, unit));
        }
        if (Items.used(pending) < Items.UNITS) {
            TextView plus = new TextView(a);
            plus.setText(pending.isEmpty() ? "＋ Widget" : "＋");
            plus.setTextSize(14);
            plus.setTextColor(0xFFFFFFFF);
            plus.setGravity(Gravity.CENTER);
            plus.setOnClickListener(v -> WidgetSheet.show(a, item -> add(a, item)));
            box.addView(plus, new LinearLayout.LayoutParams(
                    pending.isEmpty() ? wide - 2 * pad : unit, unit));
        }
    }

    private static void configure(Activity a, Items.Item item) {
        List<String[]> choices = item.kind.startsWith("device") ? Data.devices() : Data.calendars(a);
        if (choices.isEmpty()) {
            Toast.makeText(a, "Nothing to choose from here", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[choices.size()];
        for (int i = 0; i < names.length; i++) names[i] = String.valueOf(choices.get(i)[1]);
        new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(item.kind.startsWith("device") ? "Device" : "Calendar")
                .setItems(names, (dialog, which) -> {
                    item.extra = choices.get(which)[0];
                    changed = true;
                    LinearLayout box = shown.get();
                    if (box != null) fill(a, box);
                }).show();
    }
}
