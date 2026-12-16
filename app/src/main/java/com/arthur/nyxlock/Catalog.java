package com.arthur.nyxlock;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Build;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Every widget there is to choose from: ours, then each installed app's. */
final class Catalog {
    static final String[] OURS = {"battery", "date", "alarm"};

    /** One app and the widgets it offers, as a row in the Add widget sheet. */
    static final class Group {
        final String label;
        final Drawable icon;
        final List<String> keys = new ArrayList<>();

        Group(String label, Drawable icon) {
            this.label = label;
            this.icon = icon;
        }
    }

    private static final String[] NEEDED = {"deskclock", "calendar", "weather", "notes", "calculator",
            "soundrecorder", "health", "fitness", "dialer", "contacts"};

    /** Only the apps that make sense on a lock screen, as in ColorOS's list. */
    static boolean forLockScreen(Group group) {
        String key = group.keys.get(0);
        for (String word : NEEDED) if (key.substring(0, key.indexOf('/')).contains(word)) return true;
        return false;
    }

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

    /** Just the widget's own title, as shown under its picture in the sheet. */
    static String shortName(Context c, String key) {
        if (!key.startsWith(Items.APP)) return name(c, key);
        AppWidgetProviderInfo info = info(c, key);
        return info == null ? key : info.loadLabel(c.getPackageManager());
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

    /** Installed apps that offer widgets, in alphabetical order, each with its widgets in order too. */
    static List<Group> groups(Context c) {
        PackageManager packages = c.getPackageManager();
        Map<String, Group> byApp = new LinkedHashMap<>();
        List<AppWidgetProviderInfo> providers =
                new ArrayList<>(AppWidgetManager.getInstance(c).getInstalledProviders());
        providers.sort((a, b) -> a.loadLabel(packages).compareToIgnoreCase(b.loadLabel(packages)));
        for (AppWidgetProviderInfo info : providers) {
            String app = info.provider.getPackageName();
            Group group = byApp.get(app);
            if (group == null) {
                try {
                    group = new Group(String.valueOf(packages.getApplicationLabel(
                            packages.getApplicationInfo(app, 0))), packages.getApplicationIcon(app));
                } catch (PackageManager.NameNotFoundException e) {
                    continue;
                }
                byApp.put(app, group);
            }
            group.keys.add(Items.APP + info.provider.flattenToString());
        }
        List<Group> out = new ArrayList<>(byApp.values());
        out.sort((a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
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

    /** A new widget at the size it asks for; the caller finds it a place. */
    static Items.Item create(Context c, String key) {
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
}
