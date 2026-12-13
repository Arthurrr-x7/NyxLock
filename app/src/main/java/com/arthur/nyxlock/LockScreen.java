package com.arthur.nyxlock;

import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import java.util.List;
import java.util.Objects;

import de.robv.android.xposed.XposedBridge;

/** Applies the saved style on the real lock screen. No touch handling here. */
final class LockScreen {
    private final Layout layout = new Layout();
    private final Class<?> clockType;
    private ViewGroup container;
    private final java.util.Set<View> watched =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    private String saved, lastReport;
    private long nextRead;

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
                    XposedBridge.log("NyxLock: lock screen received " + s);
                }
            }
            List<Layout.Digit> digits = digits();
            layout.apply(digits);
            String report = digits.size() + " digit views, style " + layout.encode();
            if (!report.equals(lastReport)) {
                lastReport = report;
                XposedBridge.log("NyxLock: lock screen has " + report);
            }
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
        return true;
    };

    LockScreen(Class<?> clockType) {
        this.clockType = clockType;
    }

    /** Every container gets its own listener, so a second one (such as a preview) cannot take over. */
    void attach(ViewGroup c) {
        nextRead = 0;
        if (!watched.add(c)) return;
        c.getViewTreeObserver().addOnPreDrawListener(() -> {
            if (c.isAttachedToWindow() && c.isShown()) {
                container = c;
                preDraw.onPreDraw();
            }
            return true;
        });
        c.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                watched.remove(c);
                c.removeOnAttachStateChangeListener(this);
            }
        });
    }

    /** Searches the whole window, because depth wallpapers put clock layers outside the container. */
    private List<Layout.Digit> digits() {
        View root = container.getRootView();
        return Layout.find(root, clockType);
    }

    /** Pushes notifications down when the clock reaches lower. They never move up, the date stays put. */
    int adjustBottom(int bottom) {
        try {
            if (!layout.moved() || bottom <= 0 || container == null) return bottom;
            List<Layout.Digit> digits = digits();
            RectF all = Layout.union(digits);
            if (all == null) return bottom;
            float down = layout.dy * digits.get(0).piece.getHeight();
            // a designed style can fill the screen, so only the distance it was moved down counts
            float lowest = digits.get(0).fixed ? bottom + Math.max(0, down) : all.top + all.height() * layout.sy + down;
            int max = (int) (container.getResources().getDisplayMetrics().heightPixels * 0.65f);
            return Math.max(bottom, (int) Math.min(lowest, max));
        } catch (Throwable t) {
            XposedBridge.log(t);
            return bottom;
        }
    }
}
