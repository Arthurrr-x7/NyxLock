package com.arthur.nyxlock;

import java.util.ArrayList;
import java.util.List;

/**
 * The widgets under the clock, left to right, saved as "kind:extra;". The row is four units wide; a
 * kind ending in 2 is a two unit pill, the rest are one unit circles.
 */
final class Items {
    static final int UNITS = 4;

    static final class Item {
        final String kind;
        String extra; // the chosen Bluetooth address or calendar id, or empty

        Item(String kind, String extra) {
            this.kind = kind;
            this.extra = extra;
        }

        int units() {
            return kind.endsWith("2") ? 2 : 1;
        }
    }

    static int used(List<Item> items) {
        int n = 0;
        for (Item i : items) n += i.units();
        return n;
    }

    static List<Item> decode(String s) {
        List<Item> out = new ArrayList<>();
        if (s == null) return out;
        for (String part : s.split(";")) {
            int at = part.indexOf(':');
            // entries from older versions have other shapes and are dropped
            if (at <= 0 || part.indexOf('|') >= 0 || part.startsWith("app:")) continue;
            Item item = new Item(part.substring(0, at), part.substring(at + 1));
            if (used(out) + item.units() <= UNITS) out.add(item);
        }
        return out;
    }

    static String encode(List<Item> items) {
        StringBuilder s = new StringBuilder();
        for (Item i : items) s.append(i.kind).append(':').append(i.extra).append(';');
        return s.toString();
    }
}
