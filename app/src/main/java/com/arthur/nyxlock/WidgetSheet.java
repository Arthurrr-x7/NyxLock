package com.arthur.nyxlock;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.function.Consumer;

/**
 * The "Add widget" sheet: live quick picks, then one row per app that opens to its widgets. It stays
 * open while widgets are added, so the frame above updates as you tap.
 */
final class WidgetSheet {
    /** Name, the packages whose icon to show, and the widget kinds. */
    private static final String[][] APPS = {
            {"Phone", "com.android.contacts,com.android.dialer,com.google.android.dialer", "phone"},
            {"My Devices", "com.milink.service,com.xiaomi.bluetooth,com.android.settings", "device,device2"},
            {"Calculator", "com.miui.calculator,com.google.android.calculator", "calculator"},
            {"Recorder", "com.android.soundrecorder,com.miui.soundrecorder", "recorder"},
            {"Clock", "com.android.deskclock,com.google.android.deskclock", "alarm,alarm2,battery,battery2"},
            {"Step tracker", "com.mi.health,com.miui.health", "steps,steps2"},
            {"Calendar", "com.android.calendar,com.xiaomi.calendar,com.google.android.calendar", "event2,date,date2"},
            {"Notes", "com.miui.notes", "notes"},
            {"Weather", "com.miui.weather2", "weather,weather2"}};
    private final Context context;
    private final Consumer<Items.Item> picked;
    private final float d;

    static void show(Context context, Consumer<Items.Item> picked) {
        new WidgetSheet(context, picked).open();
    }

    private WidgetSheet(Context context, Consumer<Items.Item> picked) {
        this.context = context;
        this.picked = picked;
        d = context.getResources().getDisplayMetrics().density;
    }

    private void open() {
        DisplayMetrics screen = context.getResources().getDisplayMetrics();
        Dialog dialog = new Dialog(context, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        LinearLayout sheet = new LinearLayout(context);
        sheet.setOrientation(LinearLayout.VERTICAL);
        float r = 28 * d;
        GradientDrawable back = new GradientDrawable();
        back.setColor(0xFF1C1C1E);
        back.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackground(back);

        View handle = new View(context);
        handle.setBackground(round(0x40FFFFFF, 2));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams((int) (36 * d), (int) (4 * d));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.topMargin = (int) (8 * d);
        sheet.addView(handle, hp);

        TextView title = text("Add widget", 17, 0xFFFFFFFF);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, (int) (16 * d), 0, (int) (14 * d));
        sheet.addView(title, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding((int) (16 * d), 0, (int) (16 * d), (int) (28 * d));
        styleChoice(list);
        quickPicks(list);
        for (String[] app : APPS) app(list, app);
        list.setLayoutTransition(new android.animation.LayoutTransition()); // rows slide open

        ScrollView scroll = new ScrollView(context);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(list);
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, (int) (screen.heightPixels * 0.56f)));

        dialog.setContentView(sheet);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(0));
        window.setGravity(Gravity.BOTTOM);
        window.setWindowAnimations(android.R.style.Animation_InputMethod); // slides up and down
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setDimAmount(0.2f); // the frame above stays visible
        dialog.show();
    }

    private void styleChoice(LinearLayout list) {
        LinearLayout row = new LinearLayout(context);
        row.setBackground(round(0x14FFFFFF, 18));
        row.setPadding((int) (3 * d), (int) (3 * d), (int) (3 * d), (int) (3 * d));
        TextView[] both = {text("Liquid Glass", 13, 0xFFFFFFFF), text("Blend", 13, 0xFFFFFFFF)};
        int now = android.provider.Settings.Secure.getInt(context.getContentResolver(), Widgets.STYLE, 0);
        for (int i = 0; i < both.length; i++) {
            final int index = i;
            both[i].setGravity(Gravity.CENTER);
            both[i].setBackground(i == now ? round(0x40FFFFFF, 15) : null);
            both[i].setOnClickListener(v -> {
                try {
                    android.provider.Settings.Secure.putInt(context.getContentResolver(), Widgets.STYLE, index);
                } catch (Throwable t) {
                    Toast.makeText(context, "Could not save the style", Toast.LENGTH_SHORT).show();
                    return;
                }
                for (int j = 0; j < both.length; j++) both[j].setBackground(j == index ? round(0x40FFFFFF, 15) : null);
            });
            row.addView(both[i], new LinearLayout.LayoutParams(0, (int) (32 * d), 1));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = (int) (14 * d);
        list.addView(row, lp);
    }

    private void quickPicks(LinearLayout list) {
        tiles(list, new String[]{"weather", "alarm", "steps", "calculator", "notes", "device", "event2", "weather2"});
    }

    /** Live tiles, four units to a row. */
    private void tiles(LinearLayout list, String[] kinds) {
        int unit = (context.getResources().getDisplayMetrics().widthPixels - Math.round(32 * d)) / Items.UNITS;
        int gap = Math.round(10 * d), used = Items.UNITS;
        LinearLayout row = null;
        for (String kind : kinds) {
            Items.Item sample = new Items.Item(kind, "");
            if (used + sample.units() > Items.UNITS) {
                row = new LinearLayout(context);
                list.addView(row, new LinearLayout.LayoutParams(-1, -2));
                used = 0;
            }
            used += sample.units();
            Tile tile = new Tile(context, sample, false);
            tile.setOnClickListener(v -> picked.accept(new Items.Item(kind, "")));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(sample.units() * unit - gap, unit - gap);
            p.setMargins(gap / 2, gap / 2, gap / 2, gap / 2);
            row.addView(tile, p);
        }
    }

    private Drawable icon(String packages) {
        for (String name : packages.split(",")) {
            try {
                return context.getPackageManager().getApplicationIcon(name);
            } catch (Exception ignored) {
                // not installed
            }
        }
        return context.getPackageManager().getDefaultActivityIcon();
    }

    /** An app row: icon, name, how many widgets, and a chevron. Opens in place. */
    private void app(LinearLayout list, String[] app) {
        String[] kinds = app[2].split(",");
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
        ImageView icon = new ImageView(context);
        icon.setImageDrawable(icon(app[1]));
        row.addView(icon, new LinearLayout.LayoutParams((int) (40 * d), (int) (40 * d)));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, 1);
        np.leftMargin = (int) (14 * d);
        row.addView(text(app[0], 16, 0xFFFFFFFF), np);
        row.addView(text(String.valueOf(kinds.length), 14, 0x99FFFFFF));
        TextView chevron = text("\u25be", 16, 0x99FFFFFF);
        chevron.setPadding((int) (8 * d), 0, (int) (4 * d), 0);
        row.addView(chevron);
        list.addView(row, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(View.GONE);
        list.addView(body, new LinearLayout.LayoutParams(-1, -2));
        row.setOnClickListener(v -> {
            boolean open = body.getVisibility() != View.VISIBLE;
            if (open && body.getChildCount() == 0) tiles(body, kinds);
            body.setVisibility(open ? View.VISIBLE : View.GONE);
            chevron.setText(open ? "\u25b4" : "\u25be");
        });
    }

    private TextView text(String s, int size, int colour) {
        TextView v = new TextView(context);
        v.setText(s);
        v.setTextSize(size);
        v.setTextColor(colour);
        return v;
    }

    private GradientDrawable round(int colour, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(colour);
        g.setCornerRadius(radiusDp * d);
        return g;
    }
}
