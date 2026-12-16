package com.arthur.nyxlock;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.InputStreamReader;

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
        root("cmd appwidget grantbind --package com.android.systemui --user 0; id", null);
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
        fonts.setTextSize(17);
        style(fonts);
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
        glass.setTextSize(17);
        style(glass);
        glass.setChecked(isOn(Layout.GLASS_KEY));
        glass.setOnCheckedChangeListener((view, on) -> {
            if (!syncing) root("settings put secure " + Layout.GLASS_KEY + (on ? " 1" : " 0"), "Saved. Restart to apply.");
        });
        glassCard.addView(glass);
        glassCard.addView(text("Adds a Liquid Glass effect, with its own sliders, to the lock screen editor's Font tab", 13, soft));

        pinCard(list);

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

    /** An iOS-like toggle: a green pill with a large white knob. */
    private void style(Switch s) {
        StateListDrawable track = new StateListDrawable();
        track.addState(new int[]{android.R.attr.state_checked}, pill(0xFF34C759));
        track.addState(new int[]{}, pill(dark ? 0xFF48484A : 0xFFD1D1D6));
        track.setEnterFadeDuration(150);
        track.setExitFadeDuration(150);
        GradientDrawable knob = round(0xFFFFFFFF, 14);
        knob.setSize(dp(27), dp(27));
        s.setTrackDrawable(track);
        s.setThumbDrawable(new InsetDrawable(knob, dp(2)));
        s.setSwitchMinWidth(dp(52));
        s.setThumbTextPadding(0);
        s.setShowText(false);
        s.setBackground(null);
    }

    private GradientDrawable pill(int colour) {
        GradientDrawable g = round(colour, 16);
        g.setSize(dp(52), dp(31));
        return g;
    }

    private static final int PICK = 7;
    private PinPreview preview;

    private void pinCard(LinearLayout list) {
        final PinLook look = PinLook.read(this);
        LinearLayout box = card(list, card);
        Switch on = new Switch(this);
        on.setText("Glass PIN screen");
        on.setTextColor(main);
        on.setTextSize(17);
        style(on);
        on.setChecked(look.on);
        on.setOnCheckedChangeListener((view, checked) -> {
            look.on = checked;
            savePin(look);
        });
        box.addView(on);
        box.addView(text("Round glass keys on the PIN screen. Adjust them on the preview.", 13, soft));
        preview = new PinPreview(this, look);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-2, -2);
        pp.gravity = Gravity.CENTER_HORIZONTAL;
        pp.topMargin = pp.bottomMargin = dp(12);
        box.addView(preview, pp);
        slider(box, "Blur", 20, look.blur, v -> look.blur = v, look);
        slider(box, "Refraction", 200, look.bend, v -> look.bend = v, look);
        slider(box, "Transparency", 100, look.clear, v -> look.clear = v, look);
        slider(box, "Tint", 100, look.tint, v -> look.tint = v, look);
        slider(box, "Background dim", 80, look.dim, v -> look.dim = v, look);
        TextView choose = text("Choose preview picture", 15, onAccent);
        choose.setGravity(Gravity.CENTER);
        choose.setBackground(round(accent, 22));
        choose.setOnClickListener(v -> startActivityForResult(
                new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(44));
        lp.topMargin = dp(10);
        box.addView(choose, lp);
    }

    private void slider(LinearLayout box, String name, int max, int now, java.util.function.IntConsumer set, PinLook look) {
        box.addView(text(name, 14, main));
        SeekBar bar = new SeekBar(this);
        bar.setMax(max);
        bar.setProgress(now);
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        bar.setThumbTintList(ColorStateList.valueOf(accent));
        bar.setPadding(dp(12), dp(10), dp(12), dp(14));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int value, boolean user) {
                if (!user) return;
                set.accept(value);
                preview.redraw();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                savePin(look);
            }
        });
        box.addView(bar);
    }

    private void savePin(PinLook look) {
        root("settings put secure " + PinLook.KEY + " " + look.encode(), null);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != PICK || result != RESULT_OK || data == null) return;
        try (InputStream in = getContentResolver().openInputStream(data.getData());
             OutputStream out = new FileOutputStream(new File(getFilesDir(), PinPreview.FILE))) {
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            preview.redraw();
        } catch (Exception e) {
            Toast.makeText(this, "Could not open that picture", Toast.LENGTH_SHORT).show();
        }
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
