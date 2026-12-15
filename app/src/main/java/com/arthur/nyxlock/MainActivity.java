package com.arthur.nyxlock;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.content.ComponentName;
import android.appwidget.AppWidgetProviderInfo;
import android.appwidget.AppWidgetManager;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/** Home and Info pages with a floating bar. Settings are written with root, so both hooked apps see them. */
public class MainActivity extends Activity {
    // the wallpaper's (Monet) colours, in the light or dark set the system is using
    private boolean dark;
    private int back, card, hero, onHero, accent, onAccent, main, soft, bar;
    private final View[] pages = new View[2];
    private final TextView[] tabs = new TextView[2];
    private TextView status;
    private Switch fonts, glass;
    private boolean syncing;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        colours();
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(back);
        root.setFitsSystemWindows(true);
        pages[0] = home();
        pages[1] = info();
        for (View page : pages) root.addView(page, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout nav = new LinearLayout(this);
        nav.setBackground(round(bar, 32));
        nav.setElevation(dp(8));
        nav.setPadding(dp(6), dp(6), dp(6), dp(6));
        String[] names = {"Home", "Info"};
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            tabs[i] = text(names[i], 15, main);
            tabs[i].setGravity(Gravity.CENTER);
            tabs[i].setOnClickListener(v -> show(index));
            nav.addView(tabs[i], new LinearLayout.LayoutParams(dp(104), dp(46)));
        }
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        at.bottomMargin = dp(20);
        root.addView(nav, at);
        setContentView(root);
        getWindow().setStatusBarColor(back);
        getWindow().setNavigationBarColor(back);
        WindowInsetsController bars = getWindow().getInsetsController();
        int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        if (bars != null) bars.setSystemBarsAppearance(dark ? 0 : lightBars, lightBars);
        show(state == null ? 0 : state.getInt("page"));
        root("id", null);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("page", pages[1].getVisibility() == View.VISIBLE ? 1 : 0);
    }

    private void show(int index) {
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == index ? View.VISIBLE : View.GONE);
            tabs[i].setBackground(i == index ? round(accent, 26) : null);
            tabs[i].setTextColor(i == index ? onAccent : main);
        }
    }

    private View home() {
        LinearLayout list = column("NyxLock");

        LinearLayout top = card(list, hero);
        top.addView(text("Version " + version(), 20, onHero));
        status = text("Checking root access…", 14, onHero);
        top.addView(status);

        LinearLayout fontCard = card(list, this.card);
        fonts = new Switch(this);
        fonts.setText("Custom fonts");
        fonts.setTextColor(main);
        int[][] states = {{android.R.attr.state_checked}, {}};
        fonts.setThumbTintList(new ColorStateList(states, new int[]{accent, soft}));
        fonts.setTrackTintList(new ColorStateList(states, new int[]{hero, soft}));
        fonts.setTextSize(17);
        fonts.setChecked(isOn(Layout.FONTS_KEY));
        fonts.setOnCheckedChangeListener((view, on) -> {
            if (!syncing) root("settings put secure " + Layout.FONTS_KEY + (on ? " 1" : " 0"), "Saved. Restart to apply.");
        });
        fontCard.addView(fonts);
        fontCard.addView(text("Adds the phone's fonts to the lock screen editor's Font tab", 13, soft));

        LinearLayout glassCard = card(list, this.card);
        glass = new Switch(this);
        glass.setText("Liquid Glass");
        glass.setTextColor(main);
        glass.setThumbTintList(new ColorStateList(states, new int[]{accent, soft}));
        glass.setTrackTintList(new ColorStateList(states, new int[]{hero, soft}));
        glass.setTextSize(17);
        glass.setChecked(isOn(Layout.GLASS_KEY));
        glass.setOnCheckedChangeListener((view, on) -> {
            if (!syncing) root("settings put secure " + Layout.GLASS_KEY + (on ? " 1" : " 0"), "Saved. Restart to apply.");
        });
        glassCard.addView(glass);
        glassCard.addView(text("Adds a Liquid Glass effect, with its own sliders, to the lock screen editor's Font tab", 13, soft));

        LinearLayout widgets = card(list, this.card);
        widgets.addView(text("Widgets", 17, main));
        widgets.addView(text("Put them anywhere on the lock screen. Anyone who sees the lock screen can read them.", 13, soft));
        button(widgets, "Add or remove widgets", this::pick);
        button(widgets, "Move and resize", () -> {
            List<Items.Item> items = items();
            if (items.isEmpty()) {
                Toast.makeText(this, "Add a widget first", Toast.LENGTH_SHORT).show();
                return;
            }
            Arrange.show(this, items, this::widgetName, this::saveItems);
        });

        LinearLayout restart = card(list, this.card);
        restart.addView(text("Restart System UI", 17, main));
        restart.addView(text("Also restarts the lock screen editor", 13, soft));
        // the editor is stopped too, so both pick up changes
        restart.setOnClickListener(v -> root(
                "am force-stop com.miui.aod; killall com.android.systemui", "System UI restarted"));
        return scroll(list);
    }

    private View info() {
        LinearLayout list = column("Info");
        LinearLayout device = card(list, this.card);
        row(device, "Device", Build.MANUFACTURER + " " + Build.MODEL);
        row(device, "Codename", Build.DEVICE);
        String os = prop("ro.mi.os.version.incremental");
        row(device, "HyperOS version", os.isEmpty() ? "Not reported" : os);
        row(device, "Android version", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        row(device, "Build", Build.DISPLAY);
        row(device, "Kernel", System.getProperty("os.version"));

        LinearLayout about = card(list, this.card);
        row(about, "NyxLock", version());
        row(about, "Created by", "Arthur");
        return scroll(list);
    }

    private void colours() {
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        back = getColor(dark ? android.R.color.system_neutral1_900 : android.R.color.system_neutral1_50);
        card = getColor(dark ? android.R.color.system_neutral1_800 : android.R.color.system_neutral2_100);
        bar = getColor(dark ? android.R.color.system_neutral2_700 : android.R.color.system_accent2_100);
        hero = getColor(dark ? android.R.color.system_accent1_700 : android.R.color.system_accent1_100);
        onHero = getColor(dark ? android.R.color.system_accent1_50 : android.R.color.system_accent1_900);
        accent = getColor(dark ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
        onAccent = getColor(dark ? android.R.color.system_accent1_900 : android.R.color.system_accent1_0);
        main = getColor(dark ? android.R.color.system_neutral1_50 : android.R.color.system_neutral1_900);
        soft = getColor(dark ? android.R.color.system_neutral2_300 : android.R.color.system_neutral2_600);
    }

    private LinearLayout column(String title) {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(20), dp(28), dp(20), dp(110)); // room for the floating bar
        TextView head = text(title, 32, main);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setPadding(dp(4), 0, 0, dp(18));
        list.addView(head);
        return list;
    }

    private ScrollView scroll(View inside) {
        ScrollView s = new ScrollView(this);
        s.addView(inside);
        return s;
    }

    private LinearLayout card(LinearLayout list, int colour) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(colour, 24));
        card.setPadding(dp(20), dp(18), dp(20), dp(18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        list.addView(card, lp);
        return card;
    }

    private void row(LinearLayout card, String name, String value) {
        card.addView(text(name, 13, soft));
        TextView v = text(value, 16, main);
        v.setPadding(0, 0, 0, dp(10));
        card.addView(v);
    }

    private TextView text(String s, int size, int colour) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(size);
        v.setTextColor(colour);
        return v;
    }

    private GradientDrawable round(int colour, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(colour);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void button(LinearLayout card, String label, Runnable action) {
        TextView b = text(label, 15, onAccent);
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(accent, 22));
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(44));
        lp.topMargin = dp(10);
        card.addView(b, lp);
    }

    private List<Items.Item> items() {
        return Items.decode(Settings.Secure.getString(getContentResolver(), Widgets.KEY));
    }

    private String widgetName(String key) {
        if (key.equals("battery")) return "Battery";
        if (key.equals("date")) return "Date";
        if (key.equals("alarm")) return "Next alarm";
        ComponentName wanted = ComponentName.unflattenFromString(key.substring(Items.APP.length()));
        for (AppWidgetProviderInfo info : AppWidgetManager.getInstance(this).getInstalledProviders()) {
            if (info.provider.equals(wanted)) return appName(info);
        }
        return key;
    }

    private String appName(AppWidgetProviderInfo info) {
        PackageManager packages = getPackageManager();
        String label = info.loadLabel(packages);
        try {
            String app = String.valueOf(packages.getApplicationLabel(
                    packages.getApplicationInfo(info.provider.getPackageName(), 0)));
            return label.equals(app) ? app : app + ": " + label;
        } catch (PackageManager.NameNotFoundException e) {
            return label;
        }
    }

    /** Ours first, then every widget any installed app offers. */
    private void pick() {
        List<String> keys = new ArrayList<>(), names = new ArrayList<>();
        keys.add("battery");
        keys.add("date");
        keys.add("alarm");
        for (String key : keys) names.add(widgetName(key));
        float density = getResources().getDisplayMetrics().density;
        List<int[]> sizes = new ArrayList<>();
        for (int i = 0; i < 3; i++) sizes.add(new int[]{100, 62});
        List<AppWidgetProviderInfo> providers =
                new ArrayList<>(AppWidgetManager.getInstance(this).getInstalledProviders());
        providers.sort((a, b) -> appName(a).compareToIgnoreCase(appName(b)));
        for (AppWidgetProviderInfo info : providers) {
            keys.add(Items.APP + info.provider.flattenToString());
            names.add(appName(info));
            sizes.add(new int[]{Math.max(110, Math.min(360, Math.round(info.minWidth / density))),
                    Math.max(60, Math.min(360, Math.round(info.minHeight / density)))});
        }
        List<Items.Item> items = items();
        boolean[] on = new boolean[keys.size()];
        for (Items.Item item : items) {
            int at = keys.indexOf(item.key);
            if (at >= 0) on[at] = true;
        }
        new AlertDialog.Builder(this)
                .setTitle("Lock screen widgets")
                .setMultiChoiceItems(names.toArray(new CharSequence[0]), on, (dialog, which, checked) -> on[which] = checked)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (dialog, which) -> {
                    List<Items.Item> next = new ArrayList<>();
                    for (int i = 0; i < keys.size(); i++) {
                        if (!on[i]) continue;
                        Items.Item item = null;
                        for (Items.Item old : items) if (old.key.equals(keys.get(i))) item = old;
                        if (item == null) {
                            item = new Items.Item(keys.get(i), sizes.get(i)[0], sizes.get(i)[1]);
                            item.y = 0.4f + 0.11f * (next.size() % 5); // not on top of each other
                        }
                        next.add(item);
                    }
                    saveItems(next);
                })
                .show();
    }

    private void saveItems(List<Items.Item> items) {
        // System UI may only show other apps' widgets once it has been allowed to
        root("cmd appwidget grantbind --package com.android.systemui --user 0; settings put secure "
                + Widgets.KEY + " '" + Items.encode(items).replace("'", "") + "'", "Saved");
    }

    private boolean isOn(String key) {
        return Settings.Secure.getInt(getContentResolver(), key, 0) != 0;
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private static String prop(String name) {
        try {
            Process p = new ProcessBuilder("getprop", name).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line = r.readLine();
                return line == null ? "" : line.trim();
            }
        } catch (Exception e) {
            return "";
        }
    }

    /** Runs off the main thread, because the root prompt can take a while to answer. */
    private void root(String command, String done) {
        new Thread(() -> {
            boolean ok;
            try {
                ok = new ProcessBuilder("su", "-c", command).inheritIO().start().waitFor() == 0;
            } catch (Exception e) {
                ok = false;
            }
            final boolean worked = ok;
            runOnUiThread(() -> {
                status.setText(worked ? "Root access granted" : "No root access: allow NyxLock in your root manager");
                // show what is really saved, so a refused root request does not leave the switch lying
                syncing = true;
                fonts.setChecked(isOn(Layout.FONTS_KEY));
                glass.setChecked(isOn(Layout.GLASS_KEY));
                syncing = false;
                if (done != null) {
                    Toast.makeText(this, worked ? done : "That needs root access", Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }
}
