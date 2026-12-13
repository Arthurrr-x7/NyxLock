package com.arthur.nyxlock;

import android.app.Activity;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** The app's own screen. Settings are written with root, so System UI and the editor can read them. */
public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("NyxLock");
        title.setTextSize(30);
        title.setPadding(0, 0, 0, pad);
        list.addView(title);

        Switch fonts = new Switch(this);
        fonts.setText("Custom fonts");
        fonts.setTextSize(18);
        fonts.setPadding(0, 0, 0, pad);
        fonts.setChecked(Settings.Secure.getInt(getContentResolver(), Layout.FONTS_KEY, 1) != 0);
        fonts.setOnCheckedChangeListener((view, on) -> root(
                "settings put secure " + Layout.FONTS_KEY + (on ? " 1" : " 0"), "Saved. Restart to apply."));
        list.addView(fonts);

        Switch widgets = new Switch(this);
        widgets.setText("Lock screen widgets (not built yet)");
        widgets.setTextSize(18);
        widgets.setPadding(0, 0, 0, pad);
        widgets.setEnabled(false);
        list.addView(widgets);

        Button restart = new Button(this);
        restart.setText("Restart System UI");
        // the editor is stopped too, so both pick up changes
        restart.setOnClickListener(v -> root(
                "am force-stop com.miui.aod; killall com.android.systemui", "System UI restarted"));
        list.addView(restart);

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(list);
        setContentView(scroll);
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
            String message = ok ? done : "That needs root. Allow NyxLock in your root manager.";
            runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_LONG).show());
        }).start();
    }
}
