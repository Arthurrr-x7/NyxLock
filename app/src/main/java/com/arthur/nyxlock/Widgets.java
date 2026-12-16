package com.arthur.nyxlock;

import android.app.AlarmManager;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import de.robv.android.xposed.XposedBridge;

/**
 * Widgets placed anywhere on the real lock screen: our own small ones and any installed app's.
 * They only show information. Touches pass through, so nothing can be opened while locked.
 */
final class Widgets {
    static final String KEY = "nyxlock_widget_items";
    private static final String IDS = "nyxlock_widget_ids";
    private static final int HOST = 0x4E59;
    static volatile String saved; // written by the editor's widget box
    static final String STYLE = "nyxlock_widget_blend";
    static boolean blend; // Blend instead of Liquid Glass
    int bottom; // where the widgets end on screen, 0 if there are none
    private static AppWidgetHost host;

    private FrameLayout overlay;
    private String built, lastLook;
    private long nextText, retry;
    private boolean unbound;

    /** Centred rows that follow the time. */
    private void arrange(Context context, float top) {
        float d = context.getResources().getDisplayMetrics().density;
        int screenW = context.getResources().getDisplayMetrics().widthPixels;
        int screenH = context.getResources().getDisplayMetrics().heightPixels;
        float gap = 10 * d, room = screenW * 0.9f;
        float y = Math.min(top + 12 * d, screenH * 0.78f);
        bottom = 0;
        int count = overlay.getChildCount();
        for (int i = 0; i < count; ) {
            float wide = -gap, high = 0;
            int end = i;
            while (end < count) {
                ViewGroup.LayoutParams p = overlay.getChildAt(end).getLayoutParams();
                if (end > i && wide + gap + p.width > room) break;
                wide += gap + p.width;
                high = Math.max(high, p.height);
                end++;
            }
            float x = (screenW - wide) / 2;
            for (; i < end; i++) {
                View v = overlay.getChildAt(i);
                if (v.getTranslationX() != x) v.setTranslationX(x);
                if (v.getTranslationY() != y) v.setTranslationY(y);
                x += v.getLayoutParams().width + gap;
            }
            y += high + gap;
            bottom = Math.round(y);
        }
    }

    void apply(ViewGroup container, float top) {
        View root = container.getRootView();
        String wanted = saved;
        if (!(root instanceof ViewGroup) || wanted == null || wanted.isEmpty() && (built == null || built.isEmpty())) {
            return;
        }
        Context context = container.getContext();
        blend = Settings.Secure.getInt(context.getContentResolver(), STYLE, 0) != 0;
        long now = SystemClock.uptimeMillis();
        boolean stale = !Objects.equals(wanted, built) || overlay == null
                || overlay.getParent() != null && overlay.getParent() != root || unbound && now >= retry;
        if (stale) {
            remove();
            build(context, (ViewGroup) root, wanted);
        }
        if (now >= nextText) {
            nextText = now + 1000;
            fill(context);
        }
        arrange(context, top);
        String look = blend + " " + Backdrop.version;
        if (!look.equals(lastLook)) {
            lastLook = look;
            for (int i = 0; i < overlay.getChildCount(); i++) overlay.getChildAt(i).invalidate();
        }
        // fade with the clock, for example while the notification shade is pulled down
        float alpha = 1;
        for (View v = container; v != root && v.getParent() instanceof View; v = (View) v.getParent()) {
            alpha *= v.getAlpha();
        }
        if (overlay.getAlpha() != alpha) overlay.setAlpha(alpha);
        if (overlay.getVisibility() != View.VISIBLE) overlay.setVisibility(View.VISIBLE);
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
        made.setTag(KEY); // the keypad search skips it: calendars are full of numbers
        made.setClipChildren(false);
        overlay = made;
        built = wanted;
        nextText = 0;
        lastLook = null;
        // views are made after this frame, as binding an app's widget talks to the system
        root.post(() -> {
            if (overlay != made) return;
            try {
                fillOverlay(context, made, Items.decode(wanted));
            } catch (Throwable t) {
                XposedBridge.log(t); // an error here would otherwise restart System UI
            }
            root.addView(made, new ViewGroup.LayoutParams(-1, -1));
            nextText = 0;
        });
    }

    private void fillOverlay(Context context, FrameLayout into, List<Items.Item> items) {
        float density = context.getResources().getDisplayMetrics().density;
        Map<String, Integer> ids = readIds(context);
        Map<String, Integer> kept = new HashMap<>();
        unbound = false;
        for (Items.Item item : items) {
            int w = Math.round(item.w * density), h = Math.round(item.h * density);
            View view = null;
            if (item.key.startsWith(Items.APP)) {
                try {
                    view = appWidget(context, item, ids, kept);
                } catch (Throwable t) {
                    XposedBridge.log("NyxLock: widget " + item.key + " failed: " + t);
                }
            }
            if (view == null) {
                TextView tile = new TextView(context);
                tile.setTag(item.key);
                tile.setGravity(Gravity.CENTER);
                tile.setTextColor(0xFFFFFFFF);
                tile.setTextSize(14);
                tile.setShadowLayer(4 * density, 0, density, 0x66000000);
                tile.setBackground(new Plate(tile, item.w, item.h, Math.min(22, item.h / 2), 14, true));
                view = tile;
            }
            into.addView(view, new FrameLayout.LayoutParams(w, h));
        }
        // give back the ids of widgets that were taken off
        for (Map.Entry<String, Integer> old : ids.entrySet()) {
            if (host != null && !kept.containsKey(old.getKey())) host.deleteAppWidgetId(old.getValue());
        }
        writeIds(context, kept);
    }

    private View appWidget(Context context, Items.Item item, Map<String, Integer> ids, Map<String, Integer> kept) {
        Context app = context.getApplicationContext();
        AppWidgetManager manager = AppWidgetManager.getInstance(app);
        if (host == null) {
            host = new AppWidgetHost(app, HOST);
            host.startListening();
        }
        ComponentName provider = ComponentName.unflattenFromString(item.key.substring(Items.APP.length()));
        Integer id = ids.get(item.key);
        AppWidgetProviderInfo info = id == null ? null : manager.getAppWidgetInfo(id);
        if (info == null) {
            id = host.allocateAppWidgetId();
            if (!manager.bindAppWidgetIdIfAllowed(id, provider)) {
                host.deleteAppWidgetId(id);
                unbound = true; // the app grants this with root; try again shortly
                retry = SystemClock.uptimeMillis() + 5000;
                XposedBridge.log("NyxLock: not allowed to add " + item.key);
                return null;
            }
            info = manager.getAppWidgetInfo(id);
        }
        kept.put(item.key, id);
        android.appwidget.AppWidgetHostView view = host.createView(app, id, info);
        view.updateAppWidgetSize(null, item.w, item.h, item.w, item.h);
        return view;
    }

    private static Map<String, Integer> readIds(Context context) {
        Map<String, Integer> ids = new HashMap<>();
        String s = Settings.Secure.getString(context.getContentResolver(), IDS);
        if (s == null) return ids;
        for (String part : s.split(";")) {
            int at = part.lastIndexOf('=');
            try {
                if (at > 0) ids.put(part.substring(0, at), Integer.parseInt(part.substring(at + 1)));
            } catch (NumberFormatException ignored) {
                // that widget is bound again
            }
        }
        return ids;
    }

    private static void writeIds(Context context, Map<String, Integer> ids) {
        StringBuilder s = new StringBuilder();
        for (Map.Entry<String, Integer> e : ids.entrySet()) {
            s.append(e.getKey()).append('=').append(e.getValue()).append(';');
        }
        try {
            Settings.Secure.putString(context.getContentResolver(), IDS, s.toString());
        } catch (Throwable t) {
            XposedBridge.log("NyxLock: could not save widget ids: " + t);
        }
    }

    private void fill(Context context) {
        List<View> tiles = new ArrayList<>();
        for (int i = 0; i < overlay.getChildCount(); i++) tiles.add(overlay.getChildAt(i));
        for (View view : tiles) {
            if (!(view instanceof TextView) || !(view.getTag() instanceof String)) continue;
            TextView tile = (TextView) view;
            String kind = (String) tile.getTag();
            String text;
            if (kind.equals("battery")) {
                BatteryManager battery = context.getSystemService(BatteryManager.class);
                text = (battery.isCharging() ? "Charging" : "Battery") + "\n"
                        + battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + "%";
            } else if (kind.equals("date")) {
                text = DateFormat.format("EEEE\nd MMM", new Date()).toString();
            } else if (kind.equals("alarm")) {
                AlarmManager.AlarmClockInfo next =
                        context.getSystemService(AlarmManager.class).getNextAlarmClock();
                text = "Alarm\n" + (next == null ? "None"
                        : DateFormat.getTimeFormat(context).format(new Date(next.getTriggerTime())));
            } else {
                text = "Restart System UI\nfrom NyxLock";
            }
            if (!text.contentEquals(tile.getText())) tile.setText(text);
        }
    }
}
