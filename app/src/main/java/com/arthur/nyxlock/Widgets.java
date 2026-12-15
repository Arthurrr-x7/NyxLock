package com.arthur.nyxlock;

import android.app.AlarmManager;
import android.content.Context;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Date;
import java.util.List;

/** A row of small widgets under the clock on the real lock screen. Touches pass through them. */
final class Widgets {
    static final String KEY = "nyxlock_widgets";
    static final int BATTERY = 1, DATE = 2, ALARM = 4;
    static volatile int chosen; // the switches in the NyxLock app

    private LinearLayout row;
    private int built;
    private long nextText;
    private String lastLook;
    private int bottom; // how far down the screen the row reaches, 0 when there is none

    void apply(ViewGroup container, Layout layout, List<Layout.Digit> digits) {
        View root = container.getRootView();
        if (chosen == 0 || !(root instanceof ViewGroup) || layout.shown.isEmpty()) {
            remove();
            return;
        }
        Context context = container.getContext();
        float density = context.getResources().getDisplayMetrics().density;
        if (row == null || built != chosen || row.getParent() != null && row.getParent() != root) {
            remove();
            build(context, (ViewGroup) root, density);
        }
        long now = SystemClock.uptimeMillis();
        if (now >= nextText) {
            nextText = now + 1000;
            fill(context);
        }
        String look = Liquid.on() + " " + Backdrop.version;
        if (!look.equals(lastLook)) {
            lastLook = look;
            for (int i = 0; i < row.getChildCount(); i++) row.getChildAt(i).invalidate();
        }

        // below the time and the date, but never down among the shortcuts
        float low = layout.shown.bottom;
        for (View date : Layout.dates(digits)) {
            low = Math.max(low, Stretch.place(date)[1] + date.getHeight());
        }
        int screenW = context.getResources().getDisplayMetrics().widthPixels;
        int screenH = context.getResources().getDisplayMetrics().heightPixels;
        float top = Math.min(low + 14 * density, screenH * 0.72f);
        bottom = (int) (top + row.getHeight() + 8 * density);
        float x = (screenW - row.getWidth()) / 2f - row.getLeft(), y = top - row.getTop();
        if (row.getTranslationX() != x || row.getTranslationY() != y) {
            row.setTranslationX(x);
            row.setTranslationY(y);
            // the glass shows what is behind it, so it is drawn again where it now sits
            for (int i = 0; i < row.getChildCount(); i++) row.getChildAt(i).invalidate();
        }

        // fade with the clock, for example while the notification shade is pulled down
        float alpha = 1;
        for (View v = container; v != root && v.getParent() instanceof View; v = (View) v.getParent()) {
            alpha *= v.getAlpha();
        }
        if (row.getAlpha() != alpha) row.setAlpha(alpha);
        if (row.getVisibility() != View.VISIBLE) row.setVisibility(View.VISIBLE);
    }

    int bottom() {
        return row != null && row.getVisibility() == View.VISIBLE ? bottom : 0;
    }

    void hide() {
        if (row != null && row.getVisibility() != View.GONE) row.setVisibility(View.GONE);
    }

    private void remove() {
        if (row != null && row.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) row.getParent();
            LinearLayout old = row;
            parent.post(() -> parent.removeView(old)); // not while the frame is being drawn
        }
        row = null;
    }

    private void build(Context context, ViewGroup root, float density) {
        LinearLayout made = new LinearLayout(context);
        for (int kind = BATTERY; kind <= ALARM; kind <<= 1) {
            if ((chosen & kind) == 0) continue;
            TextView tile = new TextView(context);
            tile.setTag(kind);
            tile.setGravity(Gravity.CENTER);
            tile.setTextColor(0xFFFFFFFF);
            tile.setTextSize(14);
            tile.setShadowLayer(4 * density, 0, density, 0x66000000);
            tile.setBackground(new Plate(tile, 100, 62, 22));
            made.addView(tile, new LinearLayout.LayoutParams((int) (108 * density), (int) (66 * density)));
        }
        row = made;
        built = chosen;
        nextText = 0;
        root.post(() -> {
            if (row == made && made.getParent() == null) {
                root.addView(made, new ViewGroup.LayoutParams(-2, -2));
            }
        });
    }

    private void fill(Context context) {
        for (int i = 0; i < row.getChildCount(); i++) {
            TextView tile = (TextView) row.getChildAt(i);
            int kind = (Integer) tile.getTag();
            String text;
            if (kind == BATTERY) {
                BatteryManager battery = context.getSystemService(BatteryManager.class);
                text = (battery.isCharging() ? "Charging" : "Battery") + "\n"
                        + battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + "%";
            } else if (kind == DATE) {
                text = DateFormat.format("EEEE\nd MMM", new Date()).toString();
            } else {
                AlarmManager.AlarmClockInfo next =
                        context.getSystemService(AlarmManager.class).getNextAlarmClock();
                text = "Alarm\n" + (next == null ? "None"
                        : DateFormat.getTimeFormat(context).format(new Date(next.getTriggerTime())));
            }
            if (!text.contentEquals(tile.getText())) tile.setText(text);
        }
    }
}
