package com.arthur.nyxlock;

import android.graphics.drawable.Drawable;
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
    private long nextScan;
    private int lastCount = -1;
    private float radius;
    private boolean wasLiquid;
    boolean showing;

    void apply(View root) {
        long now = SystemClock.uptimeMillis();
        boolean scanned = false;
        if (now >= nextScan) {
            nextScan = now + 300;
            scanned = true;
            keys.clear();
            scan(root, keys);
            dropInner(keys);
            if (keys.size() < 9) keys.clear(); // a lone number somewhere is not a keypad
            if (keys.size() != lastCount) {
                lastCount = keys.size();
                XposedBridge.log("NyxLock: keypad has " + keys.size() + " keys"
                        + (keys.isEmpty() ? "" : ", such as " + keys.get(0).getClass().getName()));
            }
        }
        showing = !keys.isEmpty() && visible(keys.get(0));
        if (!showing) return;
        boolean liquid = Liquid.on();
        float density = root.getResources().getDisplayMetrics().density;
        // measured again every scan, but not while the pad is still scaling in: that is what left
        // the circles small, with the letters under the numbers sticking out of them
        if (scanned && (radius <= 0 || settled(root))) radius = radius(density);
        for (View key : keys) {
            Drawable ours = set.get(key);
            if (ours == null || key.getBackground() != ours) {
                // the key's own background goes: theirs was a solid circle that turned ours white
                ours = new KeyCircle(radius, density);
                key.setBackground(ours);
                set.put(key, ours);
                for (View p = key; p != root && p.getParent() instanceof ViewGroup; p = (View) p.getParent()) {
                    ((ViewGroup) p.getParent()).setClipChildren(false);
                }
            }
            ((KeyCircle) ours).setRadius(radius);
            if (liquid != wasLiquid) key.invalidate();
        }
        wasLiquid = liquid;
    }

    /** True when no key, nor anything holding it, is scaled, so positions on screen are the real ones. */
    private boolean settled(View root) {
        for (View key : keys) {
            for (View v = key; ; v = (View) v.getParent()) {
                if (Math.abs(v.getScaleX() - 1) > 0.02f || Math.abs(v.getScaleY() - 1) > 0.02f) return false;
                if (v == root || !(v.getParent() instanceof View)) break;
            }
        }
        return true;
    }

    /** A number and the key around it can both be found; only the key should get a circle. */
    private static void dropInner(List<View> found) {
        for (int i = found.size() - 1; i >= 0; i--) {
            View one = found.get(i);
            for (View other : found) {
                if (other == one) continue;
                boolean inside = false;
                for (Object p = one.getParent(); p instanceof View && !inside; p = ((View) p).getParent()) {
                    inside = p == other;
                }
                if (inside) {
                    found.remove(i);
                    break;
                }
            }
        }
    }

    /** As big as fits without two circles touching. */
    private float radius(float density) {
        float nearest = 80 * density;
        int[] a = new int[2], b = new int[2];
        for (int i = 0; i < keys.size(); i++) {
            View one = keys.get(i);
            one.getLocationOnScreen(a);
            for (int j = i + 1; j < keys.size(); j++) {
                View two = keys.get(j);
                two.getLocationOnScreen(b);
                float apart = (float) Math.hypot(a[0] + one.getWidth() / 2f - b[0] - two.getWidth() / 2f,
                        a[1] + one.getHeight() / 2f - b[1] - two.getHeight() / 2f);
                if (apart > 20 * density) nearest = Math.min(nearest, apart);
            }
        }
        return nearest * 0.42f;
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
