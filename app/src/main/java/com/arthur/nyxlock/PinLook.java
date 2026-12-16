package com.arthur.nyxlock;

import android.content.Context;
import android.provider.Settings;

/** The PIN screen's glass, set in the app and read by System UI. */
final class PinLook {
    static final String KEY = "nyxlock_pin";
    boolean on;
    int frost = 14; // white in the key at rest, percent
    int rim = 50;   // the edge light at its brightest, percent
    int dim = 35;   // how dark the screen behind goes, 0 to 80

    static PinLook read(Context c) {
        PinLook l = new PinLook();
        String s = Settings.Secure.getString(c.getContentResolver(), KEY);
        if (s == null) return l;
        try {
            String[] p = s.split(",");
            l.on = p[0].equals("1");
            if (p.length == 4) { // 7.6 saved six values, of which only the switch still applies
                l.frost = Integer.parseInt(p[1]);
                l.rim = Integer.parseInt(p[2]);
                l.dim = Integer.parseInt(p[3]);
            }
        } catch (RuntimeException ignored) {
            // a damaged value: the usual look
        }
        return l;
    }

    String encode() {
        return (on ? 1 : 0) + "," + frost + "," + rim + "," + dim;
    }
}
