package org.paperleaf.notes;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;

import javax.imageio.ImageIO;

public class Test {

    public static void main(String[] args) throws Exception {
        File output = new File(args[0]);
        BufferedImage image = checkPageDetection();
        checkNotebookFolds();
        checkInvalidCrops();
        File[] pages = checkFilters(image, output);
        checkPdfAndLibrary(output, pages);
        System.out.println("Crop, filters, PDF export and library checks passed.");
    }

    private static BufferedImage checkPageDetection() {
        BufferedImage image = new BufferedImage(320, 300, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setPaint(new GradientPaint(0, 0, Color.WHITE, 300, 0, Color.LIGHT_GRAY));
        int[] x = {60, 255, 280, 33};
        int[] y = {25, 42, 264, 275};
        graphics.fillPolygon(x, y, 4);
        graphics.setColor(Color.BLUE);
        graphics.drawString("Test page", 90, 120);
        graphics.dispose();
        int[] rgb = image.getRGB(0, 0, 320, 300, null, 0, 320);
        float[] corners = Paper.detect(rgb.clone(), 320, 300);
        for (int i = 0; i < 4; i++) {
            assert Math.abs(corners[2 * i] * 319 - x[i]) < 4 : Arrays.toString(corners);
            assert Math.abs(corners[2 * i + 1] * 299 - y[i]) < 4;
        }
        return image;
    }

    private static void checkNotebookFolds() {
        // Two connected pages with a shaded binding. Test both facing directions.
        for (boolean mirror : new boolean[] {false, true}) {
            int[] notebook = new int[240 * 320];
            for (int row = 0; row < 320; row++) {
                for (int col = 0; col < 240; col++) {
                    int xPos = mirror ? 239 - col : col;
                    int fold = 184 + row / 40;
                    int shade = 25;
                    if (row >= 32 && row <= 298 && xPos >= 25) {
                        shade = xPos >= fold ? 212 : 210 - Math.max(0, 24 - (fold - xPos)) * 3;
                        if (row % 18 == 0) {
                            shade -= 28;
                        }
                    }
                    notebook[row * 240 + col] = shade * 65793;
                }
            }
            float[] corners = Paper.detect(notebook, 240, 320);
            int top = mirror ? 0 : 2;
            int bottom = mirror ? 6 : 4;
            assert Math.abs(corners[top] * 239 - (mirror ? 55 : 184)) < 5
                    : Arrays.toString(corners);
            assert Math.abs(corners[bottom] * 239 - (mirror ? 48 : 191)) < 5
                    : Arrays.toString(corners);
        }
    }

    private static void checkInvalidCrops() {
        assert Arrays.equals(Paper.full(), Paper.detect(new int[400], 20, 20));
        assert !Paper.valid(new float[] {0, 0, 1, 1, 1, 0, 0, 1});
    }

    private static File[] checkFilters(BufferedImage image, File output) throws IOException {
        int[] rgb = image.getRGB(0, 0, 320, 300, null, 0, 320);
        int sample = 150 * 320 + 230;
        int originalBrightness = Paper.light(rgb[sample]);
        Paper.clean(rgb, 320, 300, false);
        assert Paper.light(rgb[sample]) > originalBrightness + 25;
        assert Arrays.stream(rgb).anyMatch(v -> (v & 255) > (v >> 16 & 255) + 100);
        File originalPage = new File(output, "a.jpg");
        File grayPage = new File(output, "b.jpg");
        ImageIO.write(image, "jpg", originalPage);
        Paper.clean(rgb, 320, 300, true);
        for (int c : rgb) {
            assert (c & 255) == (c >> 16 & 255) && (c & 255) == (c >> 8 & 255);
        }
        image.setRGB(0, 0, 320, 300, rgb, 0, 320);
        ImageIO.write(image, "jpg", grayPage);
        return new File[] {originalPage, grayPage};
    }

    private static void checkPdfAndLibrary(File output, File[] pages) throws IOException {
        File originalPage = pages[0];
        File grayPage = pages[1];
        try (OutputStream out = new FileOutputStream(new File(output, "test.pdf"))) {
            new Pdf(out)
                    .write(
                            new File[] {originalPage, grayPage},
                            new int[][] {{320, 300}, {320, 300}});
        }
        File libraryFolder = new File(output, "library");
        Library library = new Library(libraryFolder);
        assert Library.normalizeName("Class notes.PDF").equals("Class notes.pdf");
        for (String invalid : new String[] {"../notes", "a/b", "x\\y", "", " .pdf", "a\nb"}) {
            try {
                Library.normalizeName(invalid);
                throw new AssertionError();
            } catch (IllegalArgumentException expected) {
            }
        }

        try {
            library.finish(
                    "broken",
                    pages,
                    out -> {
                        out.write(1);
                        throw new IOException();
                    });
            throw new AssertionError();
        } catch (IOException expected) {
        }
        assert library.list().length == 0 && originalPage.exists() && grayPage.exists();
        Library.Writer write =
                out -> new Pdf(out).write(pages, new int[][] {{320, 300}, {320, 300}});
        File first = library.save("Math", write);
        File second = library.finish("Math.pdf", pages, write);
        assert !first.equals(second) && first.exists() && second.exists();
        assert !originalPage.exists() && !grayPage.exists();
        assert new Library(libraryFolder).list().length == 2;
        assert first.length() == new File(output, "test.pdf").length();
    }
}
