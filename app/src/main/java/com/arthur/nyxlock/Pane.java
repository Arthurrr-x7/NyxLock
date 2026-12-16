package com.arthur.nyxlock;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

import de.robv.android.xposed.XposedBridge;

/**
 * One piece of glass. The shape is worked out once; the GPU then draws it, so moving it or dragging a
 * slider only changes a few numbers. The CPU path in Glass is used when the GPU cannot be.
 */
final class Pane {
    /** Shape pixels per view pixel: full normally, half while the digits are changing every frame. */
    static final float FULL = 1, ROUGH = 0.5f;
    private final float scale;
    private final boolean thin; // small text such as the date, which clear glass would leave unreadable

    private static final String AGSL = String.join("\n",
            "uniform shader map;",   // depth, then the direction out of the glass
            "uniform shader cover;",
            "uniform shader back;",
            "uniform float2 origin, size;",   // size: screen pixels per view pixel
            "uniform float scale, shrink, bevel, refraction, milk, tinted;",
            "uniform float3 tint;",
            "half4 main(float2 p) {",
            "  float c = cover.eval(p * scale).r;",
            "  if (c <= 0.0) return half4(0.0);",
            "  float3 m = map.eval(p * scale).rgb;",
            "  float2 n = m.gb * 2.0 - 1.0;",
            "  float depth = m.r * bevel;",
            "  float edge = clamp(1.0 - m.r, 0.0, 1.0);",
            "  float curve = 1.0 - sqrt(1.0 - edge * edge * 0.98);",
            "  float facing = -0.6 * n.x - 0.8 * n.y;",
            "  float lit = facing > 0.0 ? facing : -facing * 0.8;",
            "  float ln = clamp(1.0 - (depth - 1.0) / max(1.5, bevel * 0.09), 0.0, 1.0);",
            "  float rim = clamp(ln * (0.12 + 0.88 * lit * lit * lit) + curve * lit * lit * 0.25, 0.0, 1.0);",
            "  float shade = curve * (1.0 - lit) * 0.18;",
            "  float2 at = (origin + p * size) / shrink;",
            "  float2 q = n * (curve * bevel * refraction) * size / shrink;",
            "  float3 col = float3(back.eval(at + q * 0.97).r, back.eval(at + q).g, back.eval(at + q * 1.03).b);",
            "  float grey = dot(col, float3(0.3, 0.59, 0.11));",
            "  col = clamp(grey + (col - grey) * 1.18 + 0.04, 0.0, 1.0);",
            "  col = mix(mix(col, float3(1.0), milk), tint, tinted * 0.85) * (1.0 - shade);",
            "  col = mix(col, float3(1.0), rim);",
            "  return half4(half3(col) * c, c);",
            "}");

    private static boolean unavailable;

    private final Glass.Shape shape;
    private final int left, top; // where the shape starts in the view
    private RuntimeShader shader;
    private Bitmap back;
    private final Paint paint = new Paint();
    private Bitmap slow; // CPU picture, only for canvases the GPU does not draw
    private String slowKey;

    /** cover is at SCALE; left and top are view pixels. */
    Pane(int[] cover, int w, int h, int left, int top, float density, float scale) {
        this.scale = scale;
        shape = Glass.shape(cover, w, h, 12 * density * scale);
        thin = shape.bevel / scale < 5 * density;
        this.left = left;
        this.top = top;
    }

    /**
     * at is the view's top left corner on the screen. Returns false if nothing was drawn.
     */
    boolean draw(Canvas canvas, float[] at, int colour, int blur, int bend, int clear, int tint) {
        if (thin) clear = Math.min(clear, 30);
        Backdrop.Soft soft = Backdrop.blurred(blur);
        float kx = at.length > 2 ? at[2] : 1, ky = at.length > 3 ? at[3] : 1;
        if (soft != null && canvas.isHardwareAccelerated() && !unavailable) {
            try {
                if (shader == null) build();
                if (back != soft.picture) {
                    back = soft.picture;
                    BitmapShader wall = new BitmapShader(back, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    wall.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
                    shader.setInputShader("back", wall);
                }
                shader.setFloatUniform("origin", at[0] + left * kx, at[1] + top * ky);
                shader.setFloatUniform("size", kx, ky);
                shader.setFloatUniform("refraction", bend / 100f);
                shader.setFloatUniform("milk", (1 - clear / 100f) * 0.75f);
                shader.setFloatUniform("tinted", tint / 100f);
                shader.setFloatUniform("tint", ((colour >> 16) & 255) / 255f, ((colour >> 8) & 255) / 255f,
                        (colour & 255) / 255f);
                paint.setShader(shader);
                canvas.save();
                canvas.translate(left, top);
                canvas.drawRect(0, 0, shape.w / scale, shape.h / scale, paint);
                canvas.restore();
                return true;
            } catch (RuntimeException e) {
                unavailable = true;
                XposedBridge.log("NyxLock: GPU glass failed, using the slow one: " + e);
            }
        }
        String key = colour + " " + blur + " " + bend + " " + clear + " " + tint + " " + Backdrop.version
                + " " + Math.round(at[0] / 2) + "," + Math.round(at[1] / 2) + " " + kx + "," + ky;
        if (!key.equals(slowKey)) {
            int[] painted = Glass.paint(shape, colour, soft == null ? null : soft.pixels, Backdrop.width,
                    Backdrop.height, (at[0] + left * kx) / Backdrop.SHRINK, (at[1] + top * ky) / Backdrop.SHRINK,
                    kx / (scale * Backdrop.SHRINK), ky / (scale * Backdrop.SHRINK), bend / 100f, clear / 100f, tint / 100f);
            slow = Bitmap.createBitmap(painted, shape.w, shape.h, Bitmap.Config.ARGB_8888);
            slowKey = key;
        }
        canvas.drawBitmap(slow, null, new RectF(left, top, left + shape.w / scale, top + shape.h / scale),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        return true;
    }

    private void build() {
        int w = shape.w, h = shape.h;
        int[] map = new int[w * h];
        int[] cover = new int[w * h];
        for (int i = 0; i < map.length; i++) {
            int depth = (int) (Math.min(1, shape.soft[i] / shape.bevel) * 255 + 0.5f);
            int x = (int) ((shape.nx[i] + 1) * 127.5f + 0.5f);
            int y = (int) ((shape.ny[i] + 1) * 127.5f + 0.5f);
            map[i] = 0xFF000000 | depth << 16 | x << 8 | y;
            cover[i] = 0xFF000000 | shape.cover[i] << 16;
        }
        RuntimeShader made = new RuntimeShader(AGSL);
        made.setInputBuffer("map", buffer(map, w, h));
        made.setInputBuffer("cover", buffer(cover, w, h));
        made.setFloatUniform("scale", scale);
        made.setFloatUniform("shrink", (float) Backdrop.SHRINK);
        made.setFloatUniform("bevel", shape.bevel / scale);
        shader = made;
    }

    private static BitmapShader buffer(int[] pixels, int w, int h) {
        BitmapShader s = new BitmapShader(Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888),
                Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        s.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        return s;
    }
}
