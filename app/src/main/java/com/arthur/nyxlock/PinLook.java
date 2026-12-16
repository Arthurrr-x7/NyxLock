package com.arthur.nyxlock;

import android.content.Context;
import android.provider.Settings;

/** The PIN screen's glass, set in the app and read by System UI. */
final class PinLook {
    static final String KEY = "nyxlock_pin";
    boolean on;
    int blur = 6;    // 0 to 20
    int bend = 100;  // 0 to 200
    int clear = 85;  // 0 to 100
    int tint = 8;    // white in the glass, 0 to 100
    int dim = 35;    // how dark the screen behind goes, 0 to 80

    static PinLook read(Context c) {
        PinLook l = new PinLook();
        String s = Settings.Secure.getString(c.getContentResolver(), KEY);
        if (s == null) return l;
        try {
            String[] p = s.split(",");
            l.on = p[0].equals("1");
            l.blur = Integer.parseInt(p[1]);
            l.bend = Integer.parseInt(p[2]);
            l.clear = Integer.parseInt(p[3]);
            l.tint = Integer.parseInt(p[4]);
            l.dim = Integer.parseInt(p[5]);
        } catch (RuntimeException ignored) {
            // a damaged value: the usual look
        }
        return l;
    }

    String encode() {
        return (on ? 1 : 0) + "," + blur + "," + bend + "," + clear + "," + tint + "," + dim;
    }

    /** A filled circle as glass coverage, size pixels across. */
    static int[] circle(int size) {
        int[] cover = new int[size * size];
        float r = size / 2f;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float inside = r - (float) Math.hypot(x + 0.5f - r, y + 0.5f - r);
                cover[y * size + x] = (int) (Math.max(0, Math.min(1, inside + 0.5f)) * 255);
            }
        }
        return cover;
    }
}
