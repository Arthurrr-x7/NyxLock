package com.arthur.nyxlock;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

import java.io.File;
import java.util.Arrays;

/** The PIN screen drawn small, with the same glass maths as the real one. */
final class PinPreview extends View {
    static final String FILE = "preview.jpg";
    private static final String[] LETTERS = {"", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ", ""};
    private PinLook look;
    private Bitmap made;

    PinPreview(Context context, PinLook look) {
        super(context);
        this.look = look;
    }

    /** Called after a slider moves or another picture is chosen. */
    void redraw() {
        made = null;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = Math.round(MeasureSpec.getSize(widthSpec) * 0.78f);
        setMeasuredDimension(w, Math.round(w * 2f));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (getWidth() == 0) return;
        if (made == null) made = render(getWidth(), getHeight());
        canvas.drawBitmap(made, 0, 0, null);
    }

    private Bitmap picture() {
        File own = new File(getContext().getFilesDir(), FILE);
        Bitmap b = null;
        if (own.exists()) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(own.getPath(), o);
            o.inSampleSize = Math.max(1, o.outWidth / 900);
            o.inJustDecodeBounds = false;
            b = BitmapFactory.decodeFile(own.getPath(), o);
        }
        return b != null ? b : BitmapFactory.decodeResource(getResources(), R.drawable.preview);
    }

    private static int[] blurred(int[] sharp, int w, int h, int radius) {
        int[] out = new int[w * h], channel = new int[w * h];
        Arrays.fill(out, 0xFF000000);
        for (int shift = 0; shift <= 16; shift += 8) {
            for (int i = 0; i < sharp.length; i++) channel[i] = (sharp[i] >> shift) & 255;
            if (radius > 0) {
                Glass.blur(channel, w, h, radius);
                Glass.blur(channel, w, h, radius);
            }
            for (int i = 0; i < sharp.length; i++) out[i] |= channel[i] << shift;
        }
        return out;
    }

    private Bitmap render(int w, int h) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Bitmap source = picture();
        float scale = Math.max(w / (float) source.getWidth(), h / (float) source.getHeight());
        Matrix crop = new Matrix();
        crop.setScale(scale, scale);
        crop.postTranslate((w - source.getWidth() * scale) / 2, (h - source.getHeight() * scale) / 2);
        canvas.drawBitmap(source, crop, new Paint(Paint.FILTER_BITMAP_FLAG));
        int[] sharp = new int[w * h];
        out.getPixels(sharp, 0, w, 0, 0, w, h);
        float small = w / (float) getResources().getDisplayMetrics().widthPixels;
        out.setPixels(blurred(sharp, w, h, Math.max(2, Math.round(w * 0.03f))), 0, w, 0, 0, w, h);
        canvas.drawColor((look.dim * 255 / 100) << 24);

        int[] glass = blurred(sharp, w, h, Math.round(look.blur * 2 * small));
        int size = Math.round(w * 0.2f);
        Glass.Shape shape = Glass.shape(PinLook.circle(size), size, size, size * 0.14f);
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(0xFFFFFFFF);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(w * 0.05f);
        canvas.drawText("Enter Passcode", w / 2f, h * 0.18f, text);
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setColor(0xFFFFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Math.max(1, w * 0.004f));
        for (int i = 0; i < 4; i++) canvas.drawCircle(w * (0.35f + 0.1f * i), h * 0.25f, w * 0.015f, ring);

        for (int i = 0; i < 10; i++) {
            float x = w * (i == 9 ? 0.5f : 0.245f + 0.255f * (i % 3));
            float y = h * 0.36f + w * 0.245f * (i == 9 ? 3 : i / 3);
            float left = x - size / 2f, top = y - size / 2f;
            int[] painted = Glass.paint(shape, 0xFFFFFFFF, glass, w, h, left, top, 1, 1,
                    look.bend / 100f, look.clear / 100f, look.tint / 100f);
            canvas.drawBitmap(Bitmap.createBitmap(painted, size, size, Bitmap.Config.ARGB_8888), left, top, null);
            text.setTypeface(Typeface.DEFAULT);
            text.setTextSize(size * 0.44f);
            canvas.drawText(String.valueOf((i + 1) % 10), x, y + (i == 0 || i == 9 ? size * 0.15f : size * 0.06f), text);
            text.setTypeface(Typeface.DEFAULT_BOLD);
            text.setTextSize(size * 0.13f);
            canvas.drawText(LETTERS[i], x, y + size * 0.28f, text);
        }
        text.setTypeface(Typeface.DEFAULT);
        text.setTextSize(w * 0.042f);
        canvas.drawText("Emergency", w * 0.245f, h * 0.93f, text);
        canvas.drawText("Cancel", w * 0.755f, h * 0.93f, text);
        return out;
    }
}
