package com.arthur.nyxlock;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Home and Info pages with a floating bar. Settings are written with root, so both hooked apps see them. */
public class MainActivity extends Activity {
    private static final int BACK = 0xFF0E1014, CARD = 0xFF1A1D24, ACCENT = 0xFF3D7BFF, SOFT = 0xFF9AA0AC;
    private final View[] pages = new View[2];
    private final TextView[] tabs = new TextView[2];
    private TextView status;
    private Switch fonts;
    private boolean syncing;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BACK);
        root.setFitsSystemWindows(true);
        pages[0] = home();
        pages[1] = info();
        for (View page : pages) root.addView(page, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout bar = new LinearLayout(this);
        bar.setBackground(round(0xF0232733, 32));
        bar.setElevation(dp(8));
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));
        String[] names = {"Home", "Info"};
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            tabs[i] = text(names[i], 15, 0xFFFFFFFF);
            tabs[i].setGravity(Gravity.CENTER);
            tabs[i].setOnClickListener(v -> show(index));
            bar.addView(tabs[i], new LinearLayout.LayoutParams(dp(104), dp(46)));
        }
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        at.bottomMargin = dp(20);
        root.addView(bar, at);
        setContentView(root);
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
            tabs[i].setBackground(i == index ? round(ACCENT, 26) : null);
        }
    }

    private View home() {
        LinearLayout list = column("NyxLock");

        LinearLayout hero = card(list, 0xFF1F3F7A);
        hero.addView(text("Version " + version(), 20, 0xFFFFFFFF));
        status = text("Checking root access…", 14, 0xFFC9D6F2);
        hero.addView(status);

        LinearLayout fontCard = card(list, CARD);
        fonts = new Switch(this);
        fonts.setText("Custom fonts");
        fonts.setTextColor(0xFFFFFFFF);
        fonts.setTextSize(17);
        fonts.setChecked(fontsOn());
        fonts.setOnCheckedChangeListener((view, on) -> {
            if (!syncing) root("settings put secure " + Layout.FONTS_KEY + (on ? " 1" : " 0"), "Saved. Restart to apply.");
        });
        fontCard.addView(fonts);
        fontCard.addView(text("Adds the phone's fonts to the lock screen editor's Font tab", 13, SOFT));

        LinearLayout widgets = card(list, CARD);
        widgets.addView(text("Widgets", 17, 0xFF6B7180));
        widgets.addView(text("Not built yet", 13, SOFT));

        LinearLayout restart = card(list, CARD);
        restart.addView(text("Restart System UI", 17, 0xFFFFFFFF));
        restart.addView(text("Also restarts the lock screen editor", 13, SOFT));
        // the editor is stopped too, so both pick up changes
        restart.setOnClickListener(v -> root(
                "am force-stop com.miui.aod; killall com.android.systemui", "System UI restarted"));
        return scroll(list);
    }

    private View info() {
        LinearLayout list = column("Info");
        LinearLayout device = card(list, CARD);
        row(device, "Device", Build.MANUFACTURER + " " + Build.MODEL);
        row(device, "Codename", Build.DEVICE);
        String os = prop("ro.mi.os.version.incremental");
        row(device, "HyperOS version", os.isEmpty() ? "Not reported" : os);
        row(device, "Android version", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        row(device, "Build", Build.DISPLAY);
        row(device, "Kernel", System.getProperty("os.version"));

        LinearLayout about = card(list, CARD);
        row(about, "NyxLock", version());
        row(about, "Created by", "Arthur");
        return scroll(list);
    }

    private LinearLayout column(String title) {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(20), dp(28), dp(20), dp(110)); // room for the floating bar
        TextView head = text(title, 32, 0xFFFFFFFF);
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
        card.addView(text(name, 13, SOFT));
        TextView v = text(value, 16, 0xFFFFFFFF);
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

    private boolean fontsOn() {
        return Settings.Secure.getInt(getContentResolver(), Layout.FONTS_KEY, 0) != 0;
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
                fonts.setChecked(fontsOn());
                syncing = false;
                if (done != null) {
                    Toast.makeText(this, worked ? done : "That needs root access", Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }
}
