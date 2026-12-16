package com.arthur.nyxlock;

import android.app.AlarmManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.BatteryManager;
import android.provider.CalendarContract;
import android.text.format.DateFormat;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

import de.robv.android.xposed.XposedBridge;

/** What a widget says right now. Anything this process may not read shows as "--". */
final class Data {
    static final class Text {
        final String big, small;
        final float ring; // 0 to 1, or negative for none

        Text(String big, String small, float ring) {
            this.big = big;
            this.small = small;
            this.ring = ring;
        }
    }

    private static final java.util.Set<String> TOLD = new java.util.HashSet<>();

    static Text read(Context c, Items.Item item) {
        String kind = item.kind.replace("2", "");
        try {
            switch (kind) {
                case "battery": {
                    int level = c.getSystemService(BatteryManager.class)
                            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                    return new Text(level + "%", "Battery", level / 100f);
                }
                case "date":
                    return new Text(format("d"), format("EEE"), -1);
                case "alarm": {
                    AlarmManager.AlarmClockInfo next = c.getSystemService(AlarmManager.class).getNextAlarmClock();
                    return new Text(next == null ? "Off" : DateFormat.getTimeFormat(c)
                            .format(new Date(next.getTriggerTime())), "Alarm", -1);
                }
                case "weather":
                    return weather(c);
                case "steps":
                    return steps(c);
                case "device":
                    return device(item.extra);
                case "event":
                    return event(c, item.extra);
                case "phone":
                    return new Text("☎", "Phone", -1);
                case "calculator":
                    return new Text("±×", "Calculator", -1);
                case "notes":
                    return new Text("✎", "Note", -1);
                case "recorder":
                    return new Text("●", "Record", -1);
                default:
                    return new Text("--", kind, -1);
            }
        } catch (Throwable t) {
            if (TOLD.add(kind)) XposedBridgeSafe.log("NyxLock: no data for " + kind + ": " + t);
            return new Text("--", kind, -1);
        }
    }

    private static String format(String pattern) {
        return DateFormat.format(pattern, new Date()).toString();
    }

    /** Xiaomi Weather's provider. */
    private static Text weather(Context c) {
        try (Cursor r = c.getContentResolver().query(Uri.parse("content://weather/actualWeatherData/1"),
                null, null, null, null)) {
            if (r == null || !r.moveToFirst()) return new Text("--°", "Weather", -1);
            String temp = column(r, "temperature"), sky = column(r, "description");
            return new Text(temp.isEmpty() ? "--°" : temp.replace("°", "") + "°",
                    sky.isEmpty() ? "Weather" : sky, -1);
        }
    }

    private static String column(Cursor r, String name) {
        int at = r.getColumnIndex(name);
        String s = at < 0 ? null : r.getString(at);
        return s == null ? "" : s;
    }

    /** Today's steps from Xiaomi's step provider, against a goal of 8000. */
    private static Text steps(Context c) {
        Calendar day = Calendar.getInstance();
        day.set(Calendar.HOUR_OF_DAY, 0);
        day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0);
        try (Cursor r = c.getContentResolver().query(Uri.parse("content://com.miui.providers.steps/item"),
                new String[]{"_steps"}, "_begin_time>=?",
                new String[]{String.valueOf(day.getTimeInMillis())}, null)) {
            if (r == null) return new Text("--", "Steps", 0);
            int sum = 0;
            while (r.moveToNext()) sum += r.getInt(0);
            return new Text(String.valueOf(sum), "Steps", Math.min(1, sum / 8000f));
        }
    }

    /** Paired devices as {address, name}. */
    static List<String[]> devices() {
        List<String[]> out = new ArrayList<>();
        try {
            for (BluetoothDevice d : BluetoothAdapter.getDefaultAdapter().getBondedDevices()) {
                out.add(new String[]{d.getAddress(), d.getName()});
            }
        } catch (Throwable ignored) {
            // no permission here
        }
        return out;
    }

    private static Text device(String address) throws Exception {
        for (BluetoothDevice d : BluetoothAdapter.getDefaultAdapter().getBondedDevices()) {
            boolean connected = (boolean) BluetoothDevice.class.getMethod("isConnected").invoke(d);
            if (address.isEmpty() ? !connected : !d.getAddress().equals(address)) continue;
            int level = (int) BluetoothDevice.class.getMethod("getBatteryLevel").invoke(d);
            String value = !connected ? "Off" : level >= 0 ? level + "%" : "On";
            return new Text(value, String.valueOf(d.getName()), connected && level >= 0 ? level / 100f : 0);
        }
        return new Text("--", "No device", 0);
    }

    /** Calendars as {id, name}. */
    static List<String[]> calendars(Context c) {
        List<String[]> out = new ArrayList<>();
        try (Cursor r = c.getContentResolver().query(CalendarContract.Calendars.CONTENT_URI,
                new String[]{"_id", "calendar_displayName"}, null, null, null)) {
            while (r != null && r.moveToNext()) out.add(new String[]{r.getString(0), r.getString(1)});
        } catch (Throwable ignored) {
            // no permission here
        }
        return out;
    }

    private static Text event(Context c, String calendar) {
        long now = System.currentTimeMillis();
        Uri.Builder range = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(range, now);
        ContentUris.appendId(range, now + 7L * 24 * 3600 * 1000);
        String where = "allDay=0 AND end>=" + now
                + (calendar.matches("\\d+") ? " AND calendar_id=" + calendar : "");
        try (Cursor r = c.getContentResolver().query(range.build(), new String[]{"title", "begin"},
                where, null, "begin ASC")) {
            if (r == null || !r.moveToFirst()) return new Text("No events", "Calendar", -1);
            return new Text(String.valueOf(r.getString(0)),
                    DateFormat.getTimeFormat(c).format(new Date(r.getLong(1))), -1);
        }
    }

    /** The NyxLock app has no Xposed classes, so logging must not require them. */
    private static final class XposedBridgeSafe {
        static void log(String s) {
            try {
                XposedBridge.log(s);
            } catch (Throwable ignored) {
                android.util.Log.w("NyxLock", s);
            }
        }
    }
}
