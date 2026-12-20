package org.paperleaf.notes;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

class Frame extends View {

    Bitmap photo;
    float[] points;
    int activeCorner = -1;
    float grabX;
    float grabY;
    RectF photoBounds = new RectF();
    Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    float dp = getResources().getDisplayMetrics().density;

    Frame(Context context, Bitmap image, float[] corners) {
        super(context);
        photo = image;
        points = corners;
        setContentDescription("Drag each handle to a corner of the paper");
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float scale =
                Math.min(
                        (getWidth() - 36 * dp) / photo.getWidth(),
                        (getHeight() - 36 * dp) / photo.getHeight());
        if (scale <= 0) {
            return;
        }
        float width = photo.getWidth() * scale;
        float height = photo.getHeight() * scale;
        float left = (getWidth() - width) / 2;
        float top = (getHeight() - height) / 2;
        photoBounds.set(left, top, left + width, top + height);
        pen.setColor(Color.WHITE);
        canvas.drawBitmap(photo, null, photoBounds, pen);
        drawOutline(canvas, left, top, width, height);
        drawHandles(canvas, left, top, width, height);
    }

    private void drawOutline(Canvas canvas, float left, float top, float width, float height) {
        Path path = new Path();
        for (int index = 0; index < 8; index += 2) {
            float handleX = left + width * points[index];
            float handleY = top + height * points[index + 1];
            if (index == 0) {
                path.moveTo(handleX, handleY);
            } else {
                path.lineTo(handleX, handleY);
            }
        }
        path.close();
        canvas.save();
        canvas.clipRect(photoBounds);
        canvas.clipOutPath(path);
        canvas.drawColor(0x99000000);
        canvas.restore();
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(dp * 4);
        pen.setColor(Color.BLACK);
        canvas.drawPath(path, pen);
        pen.setStrokeWidth(dp * 2);
        pen.setColor(Color.WHITE);
        canvas.drawPath(path, pen);
        pen.setStyle(Paint.Style.FILL);
    }

    private void drawHandles(Canvas canvas, float left, float top, float width, float height) {
        for (int index = 0; index < 8; index += 2) {
            float handleX = left + width * points[index];
            float handleY = top + height * points[index + 1];
            pen.setColor(Color.WHITE);
            canvas.drawCircle(handleX, handleY, 12 * dp, pen);
            pen.setColor(0xff101010);
            canvas.drawCircle(handleX, handleY, (activeCorner == index ? 6 : 8) * dp, pen);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX() - photoBounds.left;
        float y = event.getY() - photoBounds.top;
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            activeCorner = -1;
            double closestDistance = 52 * dp;
            for (int index = 0; index < 8; index += 2) {
                double distance =
                        Math.hypot(
                                x - points[index] * photoBounds.width(),
                                y - points[index + 1] * photoBounds.height());
                if (distance < closestDistance) {
                    activeCorner = index;
                    closestDistance = distance;
                }
            }
            // Preserve the touch offset so the handle doesn't jump to the finger.
            if (activeCorner >= 0) {
                grabX = x - points[activeCorner] * photoBounds.width();
                grabY = y - points[activeCorner + 1] * photoBounds.height();
            }
        } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE && activeCorner >= 0) {
            x -= grabX;
            y -= grabY;
            float[] candidate = points.clone();
            candidate[activeCorner] = Math.min(1, Math.max(0, x / photoBounds.width()));
            candidate[activeCorner + 1] = Math.min(1, Math.max(0, y / photoBounds.height()));
            if (Paper.valid(candidate)) {
                System.arraycopy(candidate, 0, points, 0, 8);
            }
        } else {
            activeCorner = -1;
        }
        invalidate();
        return true;
    }
}
