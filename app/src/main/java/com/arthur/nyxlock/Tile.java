package com.arthur.nyxlock;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** One widget: the same drawing on the lock screen, in the editor and in the sheet. */
final class Tile extends View {
    final Items.Item item;
    private final boolean onWall; // frosted wallpaper behind it; flat in the sheet
    boolean badge;                // the remove badge, in the editor
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Data.Text text;
    private Plate plate;
    private int plateW, plateH;

    Tile(Context c, Items.Item item, boolean onWall) {
        super(c);
        this.item = item;
        this.onWall = onWall;
        refresh();
    }

    void refresh() {
        text = Data.read(getContext(), item);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
        if (w == 0 || h == 0) return;
        float inset = badge ? 3 * d : 0, round = (h - 2 * inset) / 2;
        RectF box = new RectF(inset, inset, w - inset, h - inset);
        if (onWall) {
            if (plate == null || plateW != getWidth() || plateH != getHeight()) {
                plateW = getWidth();
                plateH = getHeight();
                plate = new Plate(this, Math.round(box.width() / d), Math.round(box.height() / d),
                        Math.round(round / d), 14, true);
            }
            plate.setBounds(0, 0, getWidth(), getHeight());
            plate.draw(canvas);
        } else {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x2EFFFFFF);
            canvas.drawRoundRect(box, round, round, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(d);
        paint.setColor(0x40FFFFFF);
        canvas.drawRoundRect(box, round, round, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        paint.setTextAlign(Paint.Align.CENTER);
        float unit = box.height();
        if (item.units() == 1 && text.ring >= 0) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(unit * 0.07f);
            RectF ring = new RectF(box);
            ring.inset(unit * 0.11f, unit * 0.11f);
            paint.setColor(0x40FFFFFF);
            canvas.drawArc(ring, 135, 270, false, paint);
            paint.setColor(0xFFFFFFFF);
            canvas.drawArc(ring, 135, 270 * text.ring, false, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        float room = item.units() == 1 ? unit * 0.68f : box.width() - unit * 0.5f;
        line(canvas, text.big, box.centerX(), box.centerY() + unit * 0.04f, unit * 0.28f, room, true);
        line(canvas, text.small, box.centerX(), box.centerY() + unit * 0.27f, unit * 0.16f, room, false);

        if (badge) {
            paint.setColor(0xFFE5E5EA);
            canvas.drawCircle(8 * d, 8 * d, 8 * d, paint);
            paint.setColor(0xFF1C1C1E);
            canvas.drawRect(4 * d, 7 * d, 12 * d, 9 * d, paint);
        }
    }

    private void line(Canvas canvas, String s, float x, float y, float size, float room, boolean bold) {
        paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        paint.setTextSize(size);
        float wide = paint.measureText(s);
        if (wide > room) paint.setTextSize(size * Math.max(0.65f, room / wide));
        int fits = paint.breakText(s, true, room, null);
        if (fits < s.length()) s = s.substring(0, Math.max(0, fits - 1)) + "…";
        canvas.drawText(s, x, y, paint);
    }
}
