package org.paperleaf.notes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.View;

class Artwork extends View {

    final Drawable mark;
    final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);

    Artwork(Context context) {
        super(context);
        mark = context.getDrawable(R.drawable.smile);
        mark.setBounds(-80, -80, 80, 80);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float scale = Math.min(getWidth() / 300f, getHeight() / 260f);
        canvas.translate(getWidth() / 2f, getHeight() / 2f);
        canvas.scale(scale, scale);
        pen.setStrokeWidth(1);
        pen.setColor(0xff383838);
        canvas.drawCircle(0, 0, 114, pen);
        canvas.drawCircle(0, 0, 83, pen);
        for (int i = 0; i < 60; i++) {
            pen.setStrokeWidth(i % 5 == 0 ? 3 : 2);
            pen.setColor(i % 5 == 0 ? 0xffaaaaaa : 0xff555555);
            canvas.drawLine(0, -103, 0, i % 5 == 0 ? -94 : -99, pen);
            canvas.rotate(6);
        }
        pen.setStyle(Paint.Style.FILL);
        pen.setColor(Color.WHITE);
        canvas.drawCircle(0, 0, 75, pen);
        mark.draw(canvas);
    }
}
