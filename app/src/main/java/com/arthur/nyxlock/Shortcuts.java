package com.arthur.nyxlock;

import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import de.robv.android.xposed.XposedBridge;

/**
 * A round background behind the two corner shortcuts: frosted with Xiaomi's effects, glass with Liquid
 * Glass. Its look is fixed, so the clock's tint and sliders never change it.
 */
final class Shortcuts {
    private static final Pattern NAME = Pattern.compile(
            "(?i)shortcut|affordance|bottom_?area|bottom_?button|start_button|end_button|left_?view|camera");
    private final List<View> found = new ArrayList<>();
    private long nextScan;
    private String lastLook, lastReport;

    /** Called every frame on the lock screen. */
    void apply(View root) {
        long now = SystemClock.uptimeMillis();
        if (now >= nextScan) {
            nextScan = now + 1000;
            found.clear();
            StringBuilder seen = new StringBuilder();
            scan(root, seen);
            Backdrop.refresh(root.getContext());
            String report = found.size() + " shortcuts; corner views:" + seen;
            if (!report.equals(lastReport)) {
                lastReport = report;
                XposedBridge.log("NyxLock: " + report);
            }
        }
        String look = Liquid.on() + " " + Backdrop.version;
        boolean changed = !look.equals(lastLook);
        lastLook = look;
        for (View v : found) {
            if (!(v.getBackground() instanceof Plate)) {
                v.setBackground(new Plate(v, 52, 52, 26, 2));
                for (View p = v; p.getParent() instanceof ViewGroup; p = (View) p.getParent()) {
                    ((ViewGroup) p.getParent()).setClipChildren(false);
                }
            } else if (changed) {
                v.invalidate();
            }
        }
    }

    private void scan(View v, StringBuilder seen) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof ImageView && ((ImageView) v).getDrawable() != null && inCorner(v)) {
            seen.append(' ').append(v.getClass().getName()).append('/').append(id(v));
            View step = v;
            for (int i = 0; i < 4; i++) {
                if (NAME.matcher(step.getClass().getSimpleName() + " " + id(step)).find()) {
                    found.add(v);
                    break;
                }
                if (!(step.getParent() instanceof View)) break;
                step = (View) step.getParent();
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) scan(g.getChildAt(i), seen);
        }
    }

    private static boolean inCorner(View v) {
        DisplayMetrics screen = v.getResources().getDisplayMetrics();
        float w = v.getWidth(), h = v.getHeight(), most = 110 * screen.density;
        if (w < 16 * screen.density || h < 16 * screen.density || w > most || h > most) return false;
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        float x = at[0] + w / 2, y = at[1] + h / 2;
        return y > screen.heightPixels * 0.82f && y < screen.heightPixels
                && (x > 0 && x < screen.widthPixels * 0.25f
                || x > screen.widthPixels * 0.75f && x < screen.widthPixels);
    }

    private static String id(View v) {
        if (v.getId() == View.NO_ID) return "-";
        try {
            return v.getResources().getResourceEntryName(v.getId());
        } catch (RuntimeException e) {
            return "-";
        }
    }
}
