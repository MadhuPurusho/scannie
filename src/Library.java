package org.paperleaf.notes;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.UUID;

final class Library {

    private final File root;

    Library(File root) {
        this.root = root;
    }

    File[] list() {
        ArrayList<File> result = new ArrayList<>();
        File[] folders = root.listFiles();
        if (folders != null) {
            for (File folder : folders) {
                File[] pdfs =
                        folder.listFiles(file -> file.isFile() && file.getName().endsWith(".pdf"));
                if (pdfs != null) {
                    Collections.addAll(result, pdfs);
                }
            }
        }
        result.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return result.toArray(new File[0]);
    }

    static String normalizeName(String input) {
        String text = input.trim().replaceFirst("(?i)([.]pdf)+$", "").trim();
        if (text.isEmpty()
                || text.startsWith(".")
                || text.contains("/")
                || text.contains("\\")
                || text.matches("(?s).*[\\p{Cntrl}].*")
                || text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 200) {
            throw new IllegalArgumentException(
                    "Enter a shorter name without slashes or a leading dot.");
        }
        return text + ".pdf";
    }

    interface Writer {

        void write(OutputStream out) throws IOException;
    }

    File finish(String name, File[] pages, Writer writer) throws IOException {
        // Keep the draft until the entire PDF has been written and renamed.
        File pdf = save(name, writer);
        for (File page : pages) {
            page.delete();
        }
        return pdf;
    }

    File save(String name, Writer writer) throws IOException {
        String filename = normalizeName(name);
        File folder = new File(root, UUID.randomUUID().toString());
        if (!folder.mkdirs()) {
            throw new IOException();
        }
        File temporaryFile = new File(folder, "pending");
        File pdf = new File(folder, filename);
        try {
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(temporaryFile))) {
                writer.write(out);
            }
            if (temporaryFile.length() == 0 || !temporaryFile.renameTo(pdf)) {
                throw new IOException();
            }
            return pdf;
        } finally {
            temporaryFile.delete();
            if (!pdf.exists()) {
                folder.delete();
            }
        }
    }
}
