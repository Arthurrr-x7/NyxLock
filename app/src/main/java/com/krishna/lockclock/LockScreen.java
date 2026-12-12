package com.krishna.lockclock;

import android.content.Context;
import android.database.ContentObserver;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Applies the saved layout on the real lock screen. No touch handling here. */
final class LockScreen {
    private final Layout layout = new Layout();
    private ViewGroup container;
    private ContentObserver observer;
    private int lastCount = -1;

    private final ViewTreeObserver.OnPreDrawListener preDraw = () -> {
        try {
            layout.apply(pieces());
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
        return true;
    };

    void attach(ViewGroup c) {
        container = c;
        Context context = c.getContext();
        layout.load(context);
        if (observer == null) {
            observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean self) {
                    layout.load(context);
                    container.invalidate();
                    XposedBridge.log("LockClock: new layout received");
                }
            };
            context.getContentResolver().registerContentObserver(Settings.Secure.getUriFor(Layout.KEY), false, observer);
        }
        c.getViewTreeObserver().removeOnPreDrawListener(preDraw);
        c.getViewTreeObserver().addOnPreDrawListener(preDraw);
    }

    private List<View> pieces() {
        List<View> out = new ArrayList<>(2);
        for (String field : new String[]{"mMiuiClockController", "mMiuiSecondaryClockController"}) {
            Object controller = XposedHelpers.getObjectField(container, field);
            if (controller == null) continue;
            Object v = XposedHelpers.getObjectField(controller, "mClockView");
            // a removed secondary clock keeps its view reference but has no parent
            if (v instanceof View && ((View) v).getParent() != null) out.add((View) v);
        }
        if (out.size() != lastCount) {
            lastCount = out.size();
            XposedBridge.log("LockClock: clock layers on lock screen: " + lastCount);
        }
        return out;
    }

    int adjustBottom(int bottom) {
        try {
            if (!layout.customised() || bottom <= 0 || container == null) return bottom;
            List<View> pieces = pieces();
            RectF all = Layout.union(pieces);
            if (all == null) return bottom;
            float moved = all.top + (bottom - all.top) * layout.sy + layout.dy * pieces.get(0).getHeight();
            int max = (int) (container.getResources().getDisplayMetrics().heightPixels * 0.65f);
            return (int) Math.max(0, Math.min(moved, Math.max(max, bottom)));
        } catch (Throwable t) {
            XposedBridge.log(t);
            return bottom;
        }
    }
}
