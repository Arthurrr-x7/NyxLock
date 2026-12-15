package com.arthur.nyxlock;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.regex.Pattern;

import de.robv.android.xposed.XposedBridge;

/** A round background behind each number on the PIN screen, the same as the corner shortcuts. */
final class Keypad {
    private static final Pattern NAME = Pattern.compile("(?i)numpadkey|numberkey|numkey|pinkey|^key_?[0-9]$");
    private final List<View> keys = new ArrayList<>();
    private final WeakHashMap<View, Drawable> set = new WeakHashMap<>();
    private final WeakHashMap<View, Long> places = new WeakHashMap<>();
    private long nextScan;
    private int lastCount = -1;
    private String lastLook;
    boolean showing;

    void apply(View root) {
        long now = SystemClock.uptimeMillis();
        if (now >= nextScan) {
            nextScan = now + 300;
            keys.clear();
            scan(root, keys);
            if (keys.size() < 9) keys.clear(); // a lone number somewhere is not a keypad
            if (keys.size() != lastCount) {
                lastCount = keys.size();
                XposedBridge.log("NyxLock: keypad has " + keys.size() + " keys"
                        + (keys.isEmpty() ? "" : ", such as " + keys.get(0).getClass().getName()));
            }
            if (!keys.isEmpty()) Backdrop.refresh(root.getContext());
        }
        showing = !keys.isEmpty() && visible(keys.get(0));
        if (!showing) return;
        String look = Liquid.on() + " " + Backdrop.version;
        boolean changed = !look.equals(lastLook);
        lastLook = look;
        float density = root.getResources().getDisplayMetrics().density;
        for (View key : keys) {
            Drawable ours = set.get(key);
            Drawable current = key.getBackground();
            if (ours == null || current != ours) {
                // keep the key's own background on top, so it still lights up when pressed
                Plate plate = new Plate(key, 72, 72, 36, 14);
                ours = current == null || current instanceof Plate ? plate
                        : new LayerDrawable(new Drawable[]{plate, current});
                key.setBackground(ours);
                set.put(key, ours);
                for (View p = key; p != root && p.getParent() instanceof ViewGroup; p = (View) p.getParent()) {
                    ((ViewGroup) p.getParent()).setClipChildren(false);
                }
            }
            // redrawn when it slides, as the glass shows what is behind it
            int[] at = new int[2];
            key.getLocationOnScreen(at);
            long place = (long) at[0] << 32 | at[1] & 0xFFFFFFFFL;
            Long old = places.put(key, place);
            if (changed || old == null || old != place) key.invalidate();
        }
    }

    private static boolean visible(View v) {
        if (!v.isShown() || !v.isAttachedToWindow()) return false;
        float alpha = 1;
        while (true) {
            alpha *= v.getAlpha();
            if (!(v.getParent() instanceof View)) return alpha > 0.05f;
            v = (View) v.getParent();
        }
    }

    private static void scan(View v, List<View> out) {
        if (v.getVisibility() != View.VISIBLE || Widgets.KEY.equals(v.getTag())) return;
        DisplayMetrics screen = v.getResources().getDisplayMetrics();
        boolean small = v.getWidth() > 0 && v.getWidth() <= screen.widthPixels * 0.34f
                && v.getHeight() <= screen.heightPixels * 0.15f;
        if (small && (NAME.matcher(v.getClass().getSimpleName()).find() || NAME.matcher(id(v)).find())) {
            out.add(v);
            return;
        }
        if (small && (digit(v.getContentDescription()) || v instanceof TextView && digit(((TextView) v).getText()))) {
            // the key is the largest key-sized box around the number
            View key = v;
            while (key.getParent() instanceof View) {
                View up = (View) key.getParent();
                if (up.getWidth() > screen.widthPixels * 0.34f || up.getHeight() > screen.heightPixels * 0.15f) break;
                key = up;
            }
            if (!out.contains(key)) out.add(key);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) scan(g.getChildAt(i), out);
        }
    }

    private static boolean digit(CharSequence s) {
        return s != null && s.length() == 1 && Character.isDigit(s.charAt(0));
    }

    private static String id(View v) {
        if (v.getId() == View.NO_ID) return "";
        try {
            return v.getResources().getResourceEntryName(v.getId());
        } catch (RuntimeException e) {
            return "";
        }
    }
}
