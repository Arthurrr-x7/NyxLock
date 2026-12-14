package com.arthur.nyxlock;

/** The liquid glass shading, on plain pixel arrays: frosted backdrop, bent edges and a bright rim. */
final class Glass {
    /**
     * mask holds the digits' coverage (0 to 255) for a w by h picture. back is the blurred wallpaper,
     * or null if it cannot be read; pixel (x, y) lies over back at (ox + x * step, oy + y * step).
     * soft is how wide the rounded edge is, in pixels. Returns ordinary (not premultiplied) ARGB.
     */
    static int[] shade(int[] mask, int w, int h, int tint, int soft,
                       int[] back, int bw, int bh, float ox, float oy, float step) {
        int[] height = mask.clone();
        blur(height, w, h, soft);
        blur(height, w, h, soft);
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                int cover = mask[i];
                if (cover == 0) continue;
                // the slope of the softened shape points from the edge into the stroke
                float gx = height[y * w + Math.min(w - 1, x + 1)] - height[y * w + Math.max(0, x - 1)];
                float gy = height[Math.min(h - 1, y + 1) * w + x] - height[Math.max(0, y - 1) * w + x];
                float length = (float) Math.sqrt(gx * gx + gy * gy);
                float nx = length > 0 ? -gx / length : 0, ny = length > 0 ? -gy / length : 0; // outwards
                float edge = clamp((255 - height[i]) / 127f); // 0 in the middle, 1 on the outline
                // light from the top left, with a weaker glint where it leaves at the bottom right
                float facing = -0.6f * nx - 0.8f * ny;
                float lit = facing > 0 ? facing : -facing * 0.6f;
                float rim = edge * edge * (0.3f + 0.7f * lit * lit);
                float line = clamp((edge - 0.7f) * 3); // the thin bright outline
                rim = clamp(rim + line * (0.25f + 0.6f * lit));

                float r = (tint >> 16) & 255, g = (tint >> 8) & 255, b = tint & 255, alpha;
                if (back != null) {
                    float bend = edge * edge * soft * 5;
                    int bx = (int) (ox + (x - nx * bend) * step), by = (int) (oy + (y - ny * bend) * step);
                    int c = back[Math.max(0, Math.min(bh - 1, by)) * bw + Math.max(0, Math.min(bw - 1, bx))];
                    r = mix(mix((c >> 16) & 255, r, 0.22f), 255, 0.10f);
                    g = mix(mix((c >> 8) & 255, g, 0.22f), 255, 0.10f);
                    b = mix(mix(c & 255, b, 0.22f), 255, 0.10f);
                    alpha = 1;
                } else {
                    alpha = clamp(0.34f + 0.6f * rim);
                }
                r = mix(r, 255, clamp(rim));
                g = mix(g, 255, clamp(rim));
                b = mix(b, 255, clamp(rim));
                out[i] = (int) (cover * alpha + 0.5f) << 24 | (int) r << 16 | (int) g << 8 | (int) b;
            }
        }
        return out;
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

    private static float clamp(float v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }
}
