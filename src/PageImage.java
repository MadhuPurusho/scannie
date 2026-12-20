package org.paperleaf.notes;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.Paint;

import java.io.File;
import java.io.IOException;

/** Bitmap operations shared by the crop editor, the preview and the saved page. */
final class PageImage {
    static final int ORIGINAL = 0;
    static final int CLEAN = 1;
    static final int GRAYSCALE = 2;

    private static final int DETECTION_SIZE = 320;
    private static final int MAX_PAGE_SIZE = 2560;
    private static final int SMALL_HEAP_PAGE_SIZE = 1800;

    private PageImage() {}

    static Bitmap decode(File file) throws IOException {
        return ImageDecoder.decodeBitmap(
                ImageDecoder.createSource(file), PageImage::configureDecoder);
    }

    private static void configureDecoder(
            ImageDecoder decoder, ImageDecoder.ImageInfo info, ImageDecoder.Source source) {
        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        int width = info.getSize().getWidth();
        int height = info.getSize().getHeight();
        int longEdge = Math.max(width, height);
        boolean smallHeap = Runtime.getRuntime().maxMemory() < 200_000_000;
        int limit = smallHeap ? SMALL_HEAP_PAGE_SIZE : MAX_PAGE_SIZE;

        if (longEdge > limit) {
            float scale = (float) limit / longEdge;
            decoder.setTargetSize(Math.round(width * scale), Math.round(height * scale));
        }
    }

    static float[] detectCorners(Bitmap photo) {
        float scale = (float) DETECTION_SIZE / Math.max(photo.getWidth(), photo.getHeight());
        int width = Math.max(2, Math.round(photo.getWidth() * scale));
        int height = Math.max(2, Math.round(photo.getHeight() * scale));

        Bitmap thumbnail = Bitmap.createScaledBitmap(photo, width, height, true);
        int[] pixels = new int[width * height];
        thumbnail.getPixels(pixels, 0, width, 0, 0, width, height);
        return Paper.detect(pixels, width, height);
    }

    static Bitmap rotate(Bitmap photo, int quarterTurns) {
        Matrix rotation = new Matrix();
        rotation.postRotate(90 * quarterTurns);
        return Bitmap.createBitmap(
                photo, 0, 0, photo.getWidth(), photo.getHeight(), rotation, true);
    }

    static Bitmap crop(Bitmap photo, float[] corners, int filter) throws IOException {
        // The editor stores x and y as fractions of the original photo.
        float[] pixels = corners.clone();
        for (int corner = 0; corner < pixels.length; corner += 2) {
            pixels[corner] *= photo.getWidth();
            pixels[corner + 1] *= photo.getHeight();
        }

        // Use the longer edge of each pair to preserve detail in angled shots.
        double top = distance(pixels, Paper.TOP_LEFT, Paper.TOP_RIGHT);
        double bottom = distance(pixels, Paper.BOTTOM_RIGHT, Paper.BOTTOM_LEFT);
        double left = distance(pixels, Paper.TOP_LEFT, Paper.BOTTOM_LEFT);
        double right = distance(pixels, Paper.TOP_RIGHT, Paper.BOTTOM_RIGHT);

        double pageWidth = Math.max(top, bottom);
        double pageHeight = Math.max(left, right);
        double scale = Math.min(1.0, MAX_PAGE_SIZE / Math.max(pageWidth, pageHeight));
        int width = (int) Math.round(pageWidth * scale);
        int height = (int) Math.round(pageHeight * scale);

        float[] rectangle = {0, 0, width, 0, width, height, 0, height};
        Matrix perspective = new Matrix();
        if (!perspective.setPolyToPoly(pixels, 0, rectangle, 0, 4)) {
            throw new IOException("Cannot map these corners to a page");
        }

        Bitmap page = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(page);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(photo, perspective, new Paint(Paint.FILTER_BITMAP_FLAG));

        if (filter != ORIGINAL) {
            applyFilter(page, filter == GRAYSCALE);
        }
        return page;
    }

    private static double distance(float[] points, int start, int end) {
        float deltaX = points[start] - points[end];
        float deltaY = points[start + 1] - points[end + 1];
        return Math.hypot(deltaX, deltaY);
    }

    private static void applyFilter(Bitmap page, boolean grayscale) {
        int width = page.getWidth();
        int height = page.getHeight();
        int[] pixels = new int[width * height];
        page.getPixels(pixels, 0, width, 0, 0, width, height);
        Paper.clean(pixels, width, height, grayscale);
        page.setPixels(pixels, 0, width, 0, 0, width, height);
    }
}
