package com.krishna.lockclock;

import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import java.util.List;
import java.util.Objects;

import de.robv.android.xposed.XposedBridge;

/** Applies the saved style on the real lock screen. No touch handling here. */
final class LockScreen {
    private final Layout layout = new Layout();
    private final Class<?> clockType;
    private ViewGroup container;
    private String saved, lastReport;
    private long nextRead;
    private boolean dumped;

    private final ViewTreeObserver.OnPreDrawListener preDraw = () -> {
        try {
            // re-read at most twice a second, so a save in the editor always arrives
            long now = SystemClock.uptimeMillis();
            if (now >= nextRead) {
                nextRead = now + 500;
                String s = Layout.read(container.getContext());
                if (!Objects.equals(s, saved)) {
                    saved = s;
                    layout.decode(s);
                    XposedBridge.log("LockClock: lock screen received " + s);
                }
            }
            List<Layout.Digit> digits = digits();
            layout.apply(digits);
            if (!dumped && digits.isEmpty() && container.isShown()) {
                dumped = true; // once per System UI start, so the log stays readable
                XposedBridge.log("LockClock: no digits found, view tree follows");
                dump(container.getRootView(), 0, false);
            }
            String report = digits.size() + " digit views, style " + layout.encode();
            if (!report.equals(lastReport)) {
                lastReport = report;
                XposedBridge.log("LockClock: lock screen has " + report);
            }
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
        return true;
    };

    LockScreen(Class<?> clockType) {
        this.clockType = clockType;
    }

    void attach(ViewGroup c) {
        container = c;
        nextRead = 0;
        c.getViewTreeObserver().removeOnPreDrawListener(preDraw);
        c.getViewTreeObserver().addOnPreDrawListener(preDraw);
    }

    /** Searches the whole window, because depth wallpapers put clock layers outside the container. */
    private List<Layout.Digit> digits() {
        View root = container.getRootView();
        return Layout.find(root, clockType);
    }

    /** Lists the views inside clock layers, to show how an unsupported style draws its digits. */
    private void dump(View v, int depth, boolean inClock) {
        if (v.getVisibility() != View.VISIBLE) return;
        boolean clock = inClock || clockType.isInstance(v);
        if (clock) {
            XposedBridge.log("LockClock: tree " + depth + " " + v.getClass().getName()
                    + " " + v.getWidth() + "x" + v.getHeight() + (v instanceof TextView ? " text" : ""));
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) dump(g.getChildAt(i), depth + 1, clock);
        }
    }

    /** Pushes notifications down when the clock reaches lower. They never move up, the date stays put. */
    int adjustBottom(int bottom) {
        try {
            if (!layout.moved() || bottom <= 0 || container == null) return bottom;
            List<Layout.Digit> digits = digits();
            RectF all = Layout.union(digits);
            if (all == null) return bottom;
            float lowest = all.top + all.height() * layout.sy + layout.dy * digits.get(0).piece.getHeight();
            int max = (int) (container.getResources().getDisplayMetrics().heightPixels * 0.65f);
            return Math.max(bottom, (int) Math.min(lowest, max));
        } catch (Throwable t) {
            XposedBridge.log(t);
            return bottom;
        }
    }
}
