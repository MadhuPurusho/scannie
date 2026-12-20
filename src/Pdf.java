package org.paperleaf.notes;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Streams JPEG pages into a PDF without decoding or recompressing them. */
final class Pdf {
    private static final float LONG_EDGE_POINTS = 842f;
    private final OutputStream output;
    private final List<Long> offsets = new ArrayList<>();
    private final byte[] buffer = new byte[64 * 1024];
    private long position;

    Pdf(OutputStream output) {
        this.output = output;
    }

    void write(File[] pages, int[][] sizes) throws IOException {
        writePageTree(pages.length);
        for (int index = 0; index < pages.length; index++) {
            writePage(index, pages[index], sizes[index][0], sizes[index][1]);
        }
        writeCrossReference();
        output.flush();
    }

    private void writeAscii(String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.US_ASCII);
        output.write(bytes);
        position += bytes.length;
    }

    private void startObject(String header) throws IOException {
        offsets.add(position);
        writeAscii(offsets.size() + " 0 obj\n" + header);
    }

    // The catalog and page tree occupy objects 1 and 2. Each page then uses
    // three consecutive objects for its dictionary, drawing commands and JPEG.
    private static int pageObjectId(int index) {
        return 3 + 3 * index;
    }

    private void writePageTree(int count) throws IOException {
        writeAscii("%PDF-1.4\n");
        startObject("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        startObject("<< /Type /Pages /Count " + count + " /Kids [");
        for (int index = 0; index < count; index++) {
            writeAscii(pageObjectId(index) + " 0 R ");
        }
        writeAscii("] >>\nendobj\n");
    }

    private void writePage(int index, File jpeg, int width, int height) throws IOException {
        if (width <= 0 || height <= 0) {
            throw new IOException("Invalid dimensions for page " + (index + 1));
        }

        int longEdge = Math.max(width, height);
        int pageWidth = Math.round(LONG_EDGE_POINTS * width / longEdge);
        int pageHeight = Math.round(LONG_EDGE_POINTS * height / longEdge);
        int contentId = pageObjectId(index) + 1;
        int imageId = pageObjectId(index) + 2;

        String bounds = "[0 0 " + pageWidth + " " + pageHeight + "]";
        String resources = "<< /XObject << /Photo " + imageId + " 0 R >> >>";
        startObject("<< /Type /Page /Parent 2 0 R /MediaBox " + bounds);
        writeAscii(" /Resources " + resources + " /Contents " + contentId + " 0 R >>\nendobj\n");

        String drawPhoto = "q " + pageWidth + " 0 0 " + pageHeight + " 0 0 cm /Photo Do Q\n";
        startObject("<< /Length " + drawPhoto.length() + " >>\nstream\n");
        writeAscii(drawPhoto + "endstream\nendobj\n");
        writeImage(jpeg, width, height);
    }

    private void writeImage(File jpeg, int width, int height) throws IOException {
        startObject("<< /Type /XObject /Subtype /Image /Width " + width + " /Height " + height);
        writeAscii(" /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode");
        writeAscii(" /Length " + jpeg.length() + " >>\nstream\n");

        try (InputStream input = new FileInputStream(jpeg)) {
            int bytesRead;
            while ((bytesRead = input.read(buffer)) != -1) {
                output.write(buffer, 0, bytesRead);
                position += bytesRead;
            }
        }
        writeAscii("\nendstream\nendobj\n");
    }

    private void writeCrossReference() throws IOException {
        long start = position;
        int count = offsets.size() + 1; // PDF reserves entry zero for the free object.
        writeAscii("xref\n0 " + count + "\n0000000000 65535 f \n");
        for (long offset : offsets) {
            writeAscii(String.format(Locale.US, "%010d 00000 n \n", offset));
        }
        writeAscii(
                "trailer\n<< /Size "
                        + count
                        + " /Root 1 0 R >>\nstartxref\n"
                        + start
                        + "\n%%EOF\n");
    }
}
