package com.arthur.nyxlock;

import android.content.Context;
import android.provider.Settings;

/** How the glass looks, chosen in the editor and shared with System UI through one secure setting. */
final class Look {
    static final String KEY = "nyxlock_glass_look";
    static boolean selected;   // Liquid Glass is the chosen effect
    static int blur = 2;       // 0 to 20
    static int bend = 100;     // refraction, 0 to 200 percent
    static int clear = 90;     // transparency, 0 (milky) to 100 (clear)
    static int tint = 20;      // 0 to 100
    static int colour;         // 0 follows the clock's own colour

    static String encode() {
        return (selected ? 1 : 0) + "," + blur + "," + bend + "," + clear + "," + tint + "," + colour;
    }

    static void decode(String s) {
        selected = false;
        blur = 2;
        bend = 100;
        clear = 90;
        tint = 20;
        colour = 0;
        if (s == null) return;
        try {
            String[] p = s.split(",");
            selected = p[0].equals("1");
            blur = Integer.parseInt(p[1]);
            bend = Integer.parseInt(p[2]);
            clear = Integer.parseInt(p[3]);
            tint = Integer.parseInt(p[4]);
            colour = Integer.parseInt(p[5]);
        } catch (RuntimeException ignored) {
            // a damaged value just means the usual glass
        }
    }

    static void read(Context c) {
        decode(Settings.Secure.getString(c.getContentResolver(), KEY));
    }

    static void save(Context c) {
        try {
            Settings.Secure.putString(c.getContentResolver(), KEY, encode());
        } catch (Throwable t) {
            de.robv.android.xposed.XposedBridge.log("NyxLock: could not save the glass look: " + t);
        }
    }
}
