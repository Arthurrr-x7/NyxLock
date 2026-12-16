package com.arthur.nyxlock;

import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.util.List;
import java.util.Objects;

import de.robv.android.xposed.XposedBridge;

/**
 * The widget row under the time on the real lock screen. It only shows information: touches pass
 * through, so nothing opens while the phone is locked.
 */
final class Widgets {
    static final String KEY = "nyxlock_widget_items";
    static final String STYLE = "nyxlock_widget_blend";
    static volatile String saved;
    static boolean blend; // Blend instead of Liquid Glass
    int bottom;           // where the row ends on screen, 0 if there is none

    private FrameLayout overlay;
    private String built, lastLook;
    private long nextText;

    void apply(ViewGroup container, float top) {
        View root = container.getRootView();
        String wanted = saved;
        if (!(root instanceof ViewGroup) || wanted == null || wanted.isEmpty() && overlay == null) return;
        Context context = container.getContext();
        long now = SystemClock.uptimeMillis();
        if (!Objects.equals(wanted, built) || overlay == null
                || overlay.getParent() != null && overlay.getParent() != root) {
            remove();
            build(context, (ViewGroup) root, wanted);
        }
        if (now >= nextText) {
            nextText = now + 5000; // the providers are not free to ask
            blend = Settings.Secure.getInt(context.getContentResolver(), STYLE, 0) != 0;
            for (int i = 0; i < overlay.getChildCount(); i++) ((Tile) overlay.getChildAt(i)).refresh();
        }
        Backdrop.refresh(context);
        arrange(context, top);
        String look = blend + " " + Backdrop.version;
        if (!look.equals(lastLook)) {
            lastLook = look;
            for (int i = 0; i < overlay.getChildCount(); i++) overlay.getChildAt(i).invalidate();
        }
        float alpha = 1;
        for (View v = container; v != root && v.getParent() instanceof View; v = (View) v.getParent()) {
            alpha *= v.getAlpha();
        }
        if (overlay.getAlpha() != alpha) overlay.setAlpha(alpha);
        if (overlay.getVisibility() != View.VISIBLE) overlay.setVisibility(View.VISIBLE);
    }

    /** Four units across 86% of the screen, centred under the time. */
    private void arrange(Context context, float top) {
        float d = context.getResources().getDisplayMetrics().density;
        int screenW = context.getResources().getDisplayMetrics().widthPixels;
        int screenH = context.getResources().getDisplayMetrics().heightPixels;
        float unit = screenW * 0.86f / Items.UNITS, gap = 8 * d;
        float y = Math.min(top + 12 * d, screenH * 0.76f);
        int units = 0;
        for (int i = 0; i < overlay.getChildCount(); i++) units += ((Tile) overlay.getChildAt(i)).item.units();
        float x = (screenW - units * unit) / 2;
        bottom = 0;
        for (int i = 0; i < overlay.getChildCount(); i++) {
            Tile tile = (Tile) overlay.getChildAt(i);
            float to = x + gap / 2;
            if (tile.getTranslationX() != to) tile.setTranslationX(to);
            if (tile.getTranslationY() != y) tile.setTranslationY(y);
            x += tile.item.units() * unit;
            bottom = Math.round(y + unit);
        }
    }

    void hide() {
        bottom = 0;
        if (overlay != null && overlay.getVisibility() != View.GONE) overlay.setVisibility(View.GONE);
    }

    private void remove() {
        if (overlay != null && overlay.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) overlay.getParent();
            View old = overlay;
            old.setVisibility(View.GONE);
            parent.post(() -> parent.removeView(old)); // not while the frame is being drawn
        }
        overlay = null;
    }

    private void build(Context context, ViewGroup root, String wanted) {
        FrameLayout made = new FrameLayout(context) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent event) {
                return false;
            }
        };
        made.setTag(KEY); // the keypad search skips it
        overlay = made;
        built = wanted;
        nextText = 0;
        lastLook = null;
        root.post(() -> {
            if (overlay != made) return;
            try {
                float d = context.getResources().getDisplayMetrics().density;
                int unit = Math.round(context.getResources().getDisplayMetrics().widthPixels * 0.86f / Items.UNITS);
                int gap = Math.round(8 * d);
                List<Items.Item> items = Items.decode(wanted);
                for (Items.Item item : items) {
                    made.addView(new Tile(context, item, true),
                            new FrameLayout.LayoutParams(item.units() * unit - gap, unit - gap));
                }
                root.addView(made, new ViewGroup.LayoutParams(-1, -1));
            } catch (Throwable t) {
                XposedBridge.log(t); // an error here would otherwise restart System UI
            }
        });
    }
}
