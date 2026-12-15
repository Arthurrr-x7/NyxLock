package com.arthur.nyxlock;

import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.DisplayMetrics;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Every widget there is to choose from: ours, then each installed app's. */
final class Catalog {
    private static final String[] OURS = {"battery", "date", "alarm"};

    static AppWidgetProviderInfo info(Context c, String key) {
        if (!key.startsWith(Items.APP)) return null;
        ComponentName wanted = ComponentName.unflattenFromString(key.substring(Items.APP.length()));
        for (AppWidgetProviderInfo info : AppWidgetManager.getInstance(c).getInstalledProviders()) {
            if (info.provider.equals(wanted)) return info;
        }
        return null;
    }

    static String name(Context c, String key) {
        if (key.equals("battery")) return "Battery";
        if (key.equals("date")) return "Date";
        if (key.equals("alarm")) return "Next alarm";
        AppWidgetProviderInfo info = info(c, key);
        return info == null ? key : name(c, info);
    }

    /** The widget's own preview picture, or its app's icon. Null for ours. */
    static Drawable picture(Context c, String key) {
        AppWidgetProviderInfo info = info(c, key);
        if (info == null) return null;
        try {
            Drawable preview = info.loadPreviewImage(c, 0);
            return preview != null ? preview : info.loadIcon(c, 0);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String name(Context c, AppWidgetProviderInfo info) {
        PackageManager packages = c.getPackageManager();
        String label = info.loadLabel(packages);
        try {
            String app = String.valueOf(packages.getApplicationLabel(
                    packages.getApplicationInfo(info.provider.getPackageName(), 0)));
            return label.equals(app) ? app : app + ": " + label;
        } catch (PackageManager.NameNotFoundException e) {
            return label;
        }
    }

    private static Items.Item create(Context c, String key) {
        AppWidgetProviderInfo info = info(c, key);
        if (info == null) return new Items.Item(key, 100, 62);
        float d = c.getResources().getDisplayMetrics().density;
        int w = Math.round(info.minWidth / d), h = Math.round(info.minHeight / d);
        // the size it asks for on the home screen, or its text gets cut off
        if (Build.VERSION.SDK_INT >= 31) {
            w = Math.max(w, info.targetCellWidth * 80);
            h = Math.max(h, info.targetCellHeight * 80);
        }
        return new Items.Item(key, Math.max(110, Math.min(360, w)), Math.max(60, Math.min(400, h)));
    }

    /** A tick list; hands back the new set, keeping the places of those already there. */
    static void choose(Context c, int theme, List<Items.Item> items, Consumer<List<Items.Item>> done) {
        List<String> keys = new ArrayList<>(), names = new ArrayList<>();
        for (String key : OURS) {
            keys.add(key);
            names.add(name(c, key));
        }
        List<AppWidgetProviderInfo> providers =
                new ArrayList<>(AppWidgetManager.getInstance(c).getInstalledProviders());
        providers.sort((a, b) -> name(c, a).compareToIgnoreCase(name(c, b)));
        for (AppWidgetProviderInfo info : providers) {
            keys.add(Items.APP + info.provider.flattenToString());
            names.add(name(c, info));
        }
        boolean[] on = new boolean[keys.size()];
        for (Items.Item item : items) {
            int at = keys.indexOf(item.key);
            if (at >= 0) on[at] = true;
        }
        new AlertDialog.Builder(c, theme)
                .setTitle("Lock screen widgets")
                .setMultiChoiceItems(names.toArray(new CharSequence[0]), on, (dialog, which, checked) -> on[which] = checked)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Done", (dialog, which) -> {
                    DisplayMetrics screen = c.getResources().getDisplayMetrics();
                    List<Items.Item> next = new ArrayList<>(), fresh = new ArrayList<>();
                    for (int i = 0; i < keys.size(); i++) {
                        if (!on[i]) continue;
                        Items.Item item = null;
                        for (Items.Item old : items) if (old.key.equals(keys.get(i))) item = old;
                        if (item == null) fresh.add(create(c, keys.get(i)));
                        else next.add(item);
                    }
                    for (Items.Item item : fresh) {
                        Items.placeFree(next, item, screen.widthPixels / screen.density,
                                screen.heightPixels / screen.density);
                        next.add(item);
                    }
                    done.accept(next);
                })
                .show();
    }
}
