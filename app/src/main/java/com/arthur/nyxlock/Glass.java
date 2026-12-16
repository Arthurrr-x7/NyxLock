package com.arthur.nyxlock;

/**
 * Clear liquid glass on plain pixel arrays. The digits are treated as rounded glass: flat and clear in
 * the middle, curving down at the outline, where the wallpaper bends and a thin line of light sits.
 */
final class Glass {
    /** What depends only on the digits, so moving the clock does not work it out again. */
    static final class Shape {
        final int w, h;
        final int[] cover;       // 0 to 255
        final float[] depth;     // distance in from the outline, in pixels
        final float[] soft;      // the same, smoothed so the curve has no steps
        final float[] nx, ny;    // the direction out of the glass
        final float bevel;       // how far in the curved edge reaches

        private Shape(int[] cover, int w, int h, float widest) {
            this.w = w;
            this.h = h;
            this.cover = cover;
            depth = distance(cover, w, h);
            float deepest = 0;
            for (float d : depth) deepest = Math.max(deepest, d);
            bevel = Math.max(3, Math.min(widest, deepest * 0.75f));
            int[] smooth = new int[w * h];
            for (int i = 0; i < smooth.length; i++) smooth[i] = (int) (Math.min(depth[i], bevel) * 256);
            int radius = Math.max(1, Math.round(bevel * 0.2f));
            blur(smooth, w, h, radius);
            blur(smooth, w, h, radius);
            soft = new float[w * h];
            for (int i = 0; i < soft.length; i++) soft[i] = Math.min(depth[i], smooth[i] / 256f + 1);
            nx = new float[w * h];
            ny = new float[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    float gx = smooth[y * w + Math.min(w - 1, x + 1)] - smooth[y * w + Math.max(0, x - 1)];
                    float gy = smooth[Math.min(h - 1, y + 1) * w + x] - smooth[Math.max(0, y - 1) * w + x];
                    float length = (float) Math.sqrt(gx * gx + gy * gy);
                    if (length == 0) continue;
                    nx[y * w + x] = -gx / length;
                    ny[y * w + x] = -gy / length;
                }
            }
        }
    }

    static Shape shape(int[] cover, int w, int h, float widest) {
        return new Shape(cover, w, h, widest);
    }

    /**
     * back is the wallpaper, or null if it cannot be read; pixel (x, y) of the shape lies over back at
     * (ox + x * step, oy + y * stepY). Returns ordinary (not premultiplied) ARGB.
     */
    static int[] paint(Shape s, int tint, int[] back, int bw, int bh, float ox, float oy, float step, float stepY,
                       float refraction, float clear, float tinted) {
        int w = s.w, h = s.h;
        int[] out = new int[w * h];
        int tr = (tint >> 16) & 255, tg = (tint >> 8) & 255, tb = tint & 255;
        float milk = (1 - clear) * 0.75f;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                int cover = s.cover[i];
                if (cover == 0) continue;
                float depth = s.soft[i], nx = s.nx[i], ny = s.ny[i];
                float edge = clamp(1 - depth / s.bevel);       // 0 where the glass is flat, 1 on the outline
                float curve = 1 - (float) Math.sqrt(1 - edge * edge * 0.98f); // a circle's profile
                // light from the top left, and again where it leaves at the bottom right
                float facing = -0.6f * nx - 0.8f * ny;
                float lit = facing > 0 ? facing : -facing * 0.8f;
                float line = clamp(1 - (depth - 1) / Math.max(1.5f, s.bevel * 0.09f));
                float rim = clamp(line * (0.12f + 0.88f * lit * lit * lit) + curve * lit * lit * 0.25f);
                float shade = curve * (1 - lit) * 0.18f;       // the unlit sides darken a little

                float r, g, b, alpha;
                if (back != null) {
                    // the curved edge pulls in what lies beyond it, red a little less far than blue
                    float bend = curve * s.bevel * refraction;
                    float px = x * step + ox, py = y * stepY + oy, qx = nx * bend * step, qy = ny * bend * stepY;
                    r = (sample(back, bw, bh, px + qx * 0.97f, py + qy * 0.97f) >> 16) & 255;
                    g = (sample(back, bw, bh, px + qx, py + qy) >> 8) & 255;
                    b = sample(back, bw, bh, px + qx * 1.03f, py + qy * 1.03f) & 255;
                    float grey = 0.3f * r + 0.59f * g + 0.11f * b;
                    r = limit(grey + (r - grey) * 1.18f + 10); // a touch richer and brighter than behind
                    g = limit(grey + (g - grey) * 1.18f + 10);
                    b = limit(grey + (b - grey) * 1.18f + 10);
                    r = mix(mix(r, 255, milk), tr, tinted * 0.85f) * (1 - shade);
                    g = mix(mix(g, 255, milk), tg, tinted * 0.85f) * (1 - shade);
                    b = mix(mix(b, 255, milk), tb, tinted * 0.85f) * (1 - shade);
                    alpha = 1;
                } else {
                    r = tr;
                    g = tg;
                    b = tb;
                    alpha = clamp(0.08f + 0.6f * milk + 0.5f * tinted + 0.25f * curve + rim);
                }
                r = mix(r, 255, rim);
                g = mix(g, 255, rim);
                b = mix(b, 255, rim);
                out[i] = (int) (cover * alpha + 0.5f) << 24 | (int) r << 16 | (int) g << 8 | (int) b;
            }
        }
        return out;
    }

    /** The colour at a point between pixels, so bent edges stay smooth. */
    private static int sample(int[] back, int w, int h, float x, float y) {
        x = Math.max(0, Math.min(w - 1.001f, x));
        y = Math.max(0, Math.min(h - 1.001f, y));
        int ix = (int) x, iy = (int) y, i = iy * w + ix;
        int fx = (int) ((x - ix) * 256), fy = (int) ((y - iy) * 256);
        int a = back[i], b = back[i + 1], c = back[i + w], d = back[i + w + 1];
        int out = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            int top = ((a >> shift) & 255) * (256 - fx) + ((b >> shift) & 255) * fx;
            int bottom = ((c >> shift) & 255) * (256 - fx) + ((d >> shift) & 255) * fx;
            out |= (top * (256 - fy) + bottom * fy) >> 16 << shift;
        }
        return out;
    }

    /** How far each covered pixel is from the nearest uncovered one (two sweeps, near enough to true). */
    private static float[] distance(int[] cover, int w, int h) {
        float[] d = new float[w * h];
        for (int i = 0; i < d.length; i++) {
            // a partly covered pixel says how far inside the outline its middle is
            d[i] = cover[i] >= 250 ? 1e6f : Math.max(0, cover[i] / 255f - 0.5f);
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (d[i] == 0) continue;
                if (x == 0 || y == 0 || x == w - 1) d[i] = Math.min(d[i], 1);
                if (x > 0) d[i] = Math.min(d[i], d[i - 1] + 1);
                if (y > 0) d[i] = Math.min(d[i], d[i - w] + 1);
                if (x > 0 && y > 0) d[i] = Math.min(d[i], d[i - w - 1] + 1.41f);
                if (x < w - 1 && y > 0) d[i] = Math.min(d[i], d[i - w + 1] + 1.41f);
            }
        }
        for (int y = h - 1; y >= 0; y--) {
            for (int x = w - 1; x >= 0; x--) {
                int i = y * w + x;
                if (d[i] == 0) continue;
                if (y == h - 1) d[i] = Math.min(d[i], 1);
                if (x < w - 1) d[i] = Math.min(d[i], d[i + 1] + 1);
                if (y < h - 1) d[i] = Math.min(d[i], d[i + w] + 1);
                if (x < w - 1 && y < h - 1) d[i] = Math.min(d[i], d[i + w + 1] + 1.41f);
                if (x > 0 && y < h - 1) d[i] = Math.min(d[i], d[i + w - 1] + 1.41f);
            }
        }
        return d;
    }

    /** A box blur of single channel values, across and then down. */
    static void blur(int[] values, int w, int h, int radius) {
        int[] line = new int[Math.max(w, h)];
        for (int y = 0; y < h; y++) pass(values, y * w, 1, w, radius, line);
        for (int x = 0; x < w; x++) pass(values, x, w, h, radius, line);
    }

    private static void pass(int[] v, int start, int stride, int count, int radius, int[] line) {
        for (int i = 0; i < count; i++) line[i] = v[start + i * stride];
        int sum = 0, size = 2 * radius + 1;
        for (int i = -radius; i <= radius; i++) sum += line[Math.max(0, Math.min(count - 1, i))];
        for (int i = 0; i < count; i++) {
            v[start + i * stride] = sum / size;
            sum += line[Math.min(count - 1, i + radius + 1)] - line[Math.max(0, i - radius)];
        }
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float limit(float v) {
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }

    private static float clamp(float v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }
}
