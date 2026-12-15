package com.arthur.nyxlock;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import de.robv.android.xposed.XposedBridge;

/** A "Widgets" button next to Wallpaper, Depth and Effects in the lock screen editor. */
final class EditorWidgets {
    private static final String TAG = "nyxlock_widgets_button";

    static void attach(Activity activity) {
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        if (decor.findViewWithTag(TAG) != null) return;
        float d = activity.getResources().getDisplayMetrics().density;

        LinearLayout button = new LinearLayout(activity);
        button.setTag(TAG);
        button.setOrientation(LinearLayout.VERTICAL);
        button.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView icon = new TextView(activity);
        icon.setText("\u229e");
        icon.setTextSize(22);
        icon.setTextColor(0xFFFFFFFF);
        icon.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(0x26FFFFFF);
        icon.setBackground(circle);
        button.addView(icon, new LinearLayout.LayoutParams((int) (48 * d), (int) (48 * d)));
        TextView label = new TextView(activity);
        label.setText("Widgets");
        label.setTextSize(12);
        label.setTextColor(0x99FFFFFF);
        label.setGravity(Gravity.CENTER);
        button.addView(label);
        button.setVisibility(View.GONE);
        button.setElevation(21 * d);
        button.setOnClickListener(v -> Arrange.show(activity,
                Items.decode(Settings.Secure.getString(activity.getContentResolver(), Widgets.KEY)),
                items -> {
                    try {
                        Settings.Secure.putString(activity.getContentResolver(), Widgets.KEY, Items.encode(items));
                        Toast.makeText(activity, "Widgets saved", Toast.LENGTH_SHORT).show();
                    } catch (Throwable t) {
                        XposedBridge.log("NyxLock: could not save widgets: " + t);
                        Toast.makeText(activity, "Could not save. Use the NyxLock app.", Toast.LENGTH_LONG).show();
                    }
                }));
        decor.addView(button, new FrameLayout.LayoutParams((int) (72 * d), -2));

        TextView[] effects = new TextView[1];
        long[] next = new long[1];
        decor.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                long now = SystemClock.uptimeMillis();
                if ((effects[0] == null || !effects[0].isShown()) && now >= next[0]) {
                    next[0] = now + 500;
                    effects[0] = find(decor);
                }
                follow(button, effects[0], d);
            } catch (Throwable t) {
                XposedBridge.log(t);
            }
            return true;
        });
    }

    /** Sits level with the Effects button, one step to its right; hidden whenever that is. */
    private static void follow(View button, TextView effects, float d) {
        boolean show = effects != null && effects.isShown();
        for (View v = effects; show && v.getParent() instanceof View; v = (View) v.getParent()) {
            show = v.getAlpha() > 0.5f;
        }
        int visibility = show ? View.VISIBLE : View.GONE;
        if (button.getVisibility() != visibility) button.setVisibility(visibility);
        if (!show || button.getWidth() == 0) return;
        int[] at = new int[2], own = new int[2];
        effects.getLocationOnScreen(at);
        ((View) button.getParent()).getLocationOnScreen(own);
        float x = at[0] - own[0] + effects.getWidth() / 2f + 66 * d - button.getWidth() / 2f;
        float y = at[1] - own[1] + effects.getHeight() - button.getHeight();
        x -= button.getLeft();
        y -= button.getTop();
        if (Math.abs(button.getTranslationX() - x) > 0.5f) button.setTranslationX(x);
        if (Math.abs(button.getTranslationY() - y) > 0.5f) button.setTranslationY(y);
    }

    private static TextView find(View v) {
        if (v instanceof TextView) {
            return "Effects".contentEquals(((TextView) v).getText()) && v.isShown() ? (TextView) v : null;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                TextView found = find(g.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }
}
