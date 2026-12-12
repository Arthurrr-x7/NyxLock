package com.krishna.lockclock;

import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Applies the saved layout on the real lock screen. No touch handling here. */
final class LockScreen {
    private final Layout layout = new Layout();
    private final Set<ViewGroup> containers = Collections.newSetFromMap(new WeakHashMap<>());
    private ContentObserver observer;
    private String lastReport = "";

    void attach(ViewGroup c) {
        Context context = c.getContext();
        layout.load(context);
        containers.add(c);
        c.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (!c.isAttachedToWindow()) return true;
                try {
                    List<View> pieces = pieces(c);
                    layout.apply(pieces);
                    report(pieces);
                } catch (Throwable t) {
                    XposedBridge.log(t);
                }
                return true;
            }
        });
        if (observer != null) return;
        try {
            observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean self) {
                    layout.load(context);
                    for (ViewGroup each : containers) each.invalidate();
                    XposedBridge.log("LockClock: new layout received " + layout.encode());
                }
            };
            context.getContentResolver().registerContentObserver(Settings.Secure.getUriFor(Layout.KEY), false, observer);
        } catch (Throwable t) {
            XposedBridge.log("LockClock: cannot watch the setting: " + t);
        }
    }

    /** Logged only when it changes, to show what the lock screen is really doing. */
    private void report(List<View> pieces) {
        Layout.Parts parts = Layout.parts(pieces);
        StringBuilder s = new StringBuilder("LockClock: layers=" + pieces.size() + " layout=" + layout.encode());
        for (View v : parts.digits) s.append(" digit=").append(v.getClass().getSimpleName());
        for (View v : parts.dates) s.append(" date=").append(v.getClass().getSimpleName());
        if (s.toString().equals(lastReport)) return;
        lastReport = s.toString();
        XposedBridge.log(lastReport);
    }

    private static List<View> pieces(ViewGroup container) {
        List<View> out = new ArrayList<>(2);
        for (String field : new String[]{"mMiuiClockController", "mMiuiSecondaryClockController"}) {
            Object controller = XposedHelpers.getObjectField(container, field);
            if (controller == null) continue;
            Object v = XposedHelpers.getObjectField(controller, "mClockView");
            // a removed secondary clock keeps its view reference but has no parent
            if (v instanceof View && ((View) v).getParent() != null) out.add((View) v);
        }
        return out;
    }

    int adjustBottom(ViewGroup container, int bottom) {
        try {
            if (bottom <= 0) return bottom;
            List<View> pieces = pieces(container);
            if (pieces.isEmpty()) return bottom;
            Layout.Parts parts = Layout.parts(pieces);
            if (parts.box == null) return bottom;
            float moved = bottom + (layout.sy - 1) * parts.box.height() + layout.dy * pieces.get(0).getHeight();
            int max = (int) (container.getResources().getDisplayMetrics().heightPixels * 0.65f);
            return (int) Math.max(0, Math.min(moved, Math.max(max, bottom)));
        } catch (Throwable t) {
            XposedBridge.log(t);
            return bottom;
        }
    }
}
