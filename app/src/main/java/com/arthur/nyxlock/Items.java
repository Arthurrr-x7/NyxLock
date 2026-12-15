package com.arthur.nyxlock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The chosen widgets, saved as one line of text by the app and read by System UI. */
final class Items {
    static final String APP = "app:";

    static final class Item {
        final String key; // "battery", "date", "alarm", or APP and the widget's component name
        float x = 0.5f, y = 0.55f; // where its middle is, as fractions of the screen
        int w, h; // dp

        Item(String key, int w, int h) {
            this.key = key;
            this.w = w;
            this.h = h;
        }
    }

    static List<Item> decode(String s) {
        List<Item> out = new ArrayList<>();
        if (s == null) return out;
        for (String part : s.split(";")) {
            String[] p = part.split("\\|");
            if (p.length != 5) continue;
            try {
                Item item = new Item(p[0], Integer.parseInt(p[3]), Integer.parseInt(p[4]));
                item.x = Float.parseFloat(p[1]);
                item.y = Float.parseFloat(p[2]);
                out.add(item);
            } catch (NumberFormatException ignored) {
                // a damaged entry is left out
            }
        }
        return out;
    }

    static String encode(List<Item> items) {
        StringBuilder s = new StringBuilder();
        for (Item i : items) {
            s.append(String.format(Locale.ROOT, "%s|%.4f|%.4f|%d|%d;", i.key, i.x, i.y, i.w, i.h));
        }
        return s.toString();
    }
}
