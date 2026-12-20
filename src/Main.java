package org.paperleaf.notes;

import static android.content.DialogInterface.BUTTON_NEGATIVE;
import static android.content.DialogInterface.BUTTON_NEUTRAL;
import static android.content.DialogInterface.BUTTON_POSITIVE;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.DateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class Main extends Activity {

    private static final int PICK_PHOTO = 2;
    private static final int SAVE_COPY = 3;
    private static final int SHARE_PDF = 4;
    private static final int PICK_PDF = 5;
    private static final int CAMERA_PERMISSION = 10;

    private static final int SURFACE = 0xff202020;
    static final int INK = 0xfffafafa;
    static final int GRAY = 0xffb4b4b4;
    static final int BG = 0xff101010;
    static final int WHITE = Color.WHITE;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    private LinearLayout root;
    private FrameLayout layers;
    private Capture cameraView;
    private boolean inCamera;
    private boolean active;
    private boolean fromCamera;
    private boolean restorePreview;

    private File draftFolder;
    private File inputFile;
    private File pendingDownload;
    private Library library;
    private boolean inLibrary;
    private File openDocument;

    private Bitmap photo;
    private Bitmap preview;
    private Future<File> encodedPreview;
    private float[] corners;
    private int filter = PageImage.CLEAN;
    private int quarterTurns;
    private boolean busy;
    boolean compact;

    int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    LinearLayout line(boolean vertical) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER);
        return layout;
    }

    GradientDrawable fill(int color, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radius));
        return background;
    }

    TextView label(String text, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(Typeface.create("sans-serif-medium", 0));
        }
        view.setGravity(Gravity.CENTER);
        return view;
    }

    TextView button(String text, boolean primary, Runnable action) {
        TextView button = label(text, 16, primary ? BG : INK, true);
        button.setBackground(
                new RippleDrawable(
                        android.content.res.ColorStateList.valueOf(
                                primary ? 0x28000000 : 0x30ffffff),
                        fill(primary ? INK : 0xff303030, 26),
                        null));
        button.setSingleLine();
        button.setAutoSizeTextTypeUniformWithConfiguration(
                11, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        button.setPadding(dp(5), 0, dp(5), 0);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    // A height of zero lets this child fill the remaining vertical space.
    private void add(View view, int height) {
        root.addView(
                view,
                new LinearLayout.LayoutParams(
                        MATCH_PARENT, height == 0 ? 0 : dp(height), height == 0 ? 1 : 0));
    }

    private void gap(int height) {
        add(new Space(this), height);
    }

    private void row(View... items) {
        LinearLayout layout = line(false);
        for (View item : items) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, MATCH_PARENT, 1);
            if (layout.getChildCount() > 0) {
                params.leftMargin = dp(compact ? 10 : 14);
            }
            layout.addView(item, params);
        }
        add(layout, 50);
    }

    private void screen(String heading, String hint) {
        root.removeAllViews();
        if (compact) {
            return;
        }
        TextView title = label(heading, 36, INK, true);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(-0.018f);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        add(title, 54);
        TextView subtitle = label(hint, 15, GRAY, false);
        subtitle.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        add(subtitle, 42);
        gap(8);
    }

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        compact = getResources().getConfiguration().screenHeightDp < 500;
        draftFolder = new File(getFilesDir(), "draft");
        draftFolder.mkdirs();
        inputFile = new File(getFilesDir(), "input");
        library = new Library(new File(getFilesDir(), "library"));
        root = line(true);
        root.setBackgroundColor(BG);
        root.setClickable(true);
        root.setOnApplyWindowInsetsListener(
                (view, insets) -> {
                    int side = Math.max(dp(18), (view.getWidth() - dp(620)) / 2);
                    view.setPadding(
                            side + insets.getSystemWindowInsetLeft(),
                            dp(10) + insets.getSystemWindowInsetTop(),
                            side + insets.getSystemWindowInsetRight(),
                            dp(14) + insets.getSystemWindowInsetBottom());
                    return insets;
                });
        layers = new FrameLayout(this);
        layers.addView(root, MATCH_PARENT, MATCH_PARENT);
        setContentView(layers);
        if (state != null) {
            String path = state.getString("download");
            if (path != null) {
                pendingDownload = new File(path);
            }
            if (state.getBoolean("browsing")) {
                showLibrary();
                return;
            }
            filter = state.getInt("filter", PageImage.CLEAN);
            quarterTurns = state.getInt("turns");
            corners = state.getFloatArray("corners");
            fromCamera = state.getBoolean("fromCamera");
            if (state.getBoolean("finder")) {
                inCamera = true;
                return;
            }
            if (corners != null && inputFile.exists()) {
                restorePreview = state.getBoolean("preview");
                loadPhoto(null);
                return;
            }
        }
        home();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        if (pendingDownload != null) {
            state.putString("download", pendingDownload.getPath());
        }
        state.putBoolean("browsing", inLibrary);
        super.onSaveInstanceState(state);
        state.putInt("filter", filter);
        state.putBoolean("preview", preview != null);
        state.putBoolean("finder", inCamera);
        state.putBoolean("fromCamera", fromCamera);
        state.putInt("turns", quarterTurns);
        state.putFloatArray("corners", corners);
    }

    private void confirmDiscard(String question, Runnable onDiscard) {
        new AlertDialog.Builder(this)
                .setMessage(question)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Discard", (dialog, which) -> onDiscard.run())
                .show();
    }

    File[] pages() {
        File[] list = draftFolder.listFiles((d, s) -> s.endsWith(".jpg"));
        if (list == null) {
            return new File[0];
        }
        Arrays.sort(list);
        return list;
    }

    void home() {
        inLibrary = false;
        openDocument = null;
        inCamera = false;
        fromCamera = false;
        closeCamera();
        root.setVisibility(View.VISIBLE);
        photo = null;
        preview = null;
        corners = null;
        quarterTurns = 0;

        File[] files = pages();
        if (files.length > 0) {
            showDraft(files);
        } else if (library.list().length > 0) {
            showLibrary();
        } else {
            showWelcome();
        }
    }

    private void showWelcome() {
        screen("scannie", "Notes scanner");
        LinearLayout card = line(true);
        card.setBackground(fill(SURFACE, 24));
        card.addView(new Artwork(this), new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        if (!compact) {
            card.addView(label("Ready to scan", 22, INK, true));
        }
        TextView tip =
                label(
                        "Place it on a darker surface.\nKeep all four corners in the photo.",
                        15,
                        GRAY,
                        false);
        tip.setPadding(0, dp(10), 0, dp(30));
        if (!compact) {
            card.addView(tip);
        }
        add(card, 0);
        gap(18);
        add(button("Scan a page", true, this::openCamera), 58);
        gap(10);
        row(
                button("Photos", false, this::choosePhoto),
                button("Library", false, this::showLibrary));
    }

    private void showDraft(File[] files) {
        String count = files.length == 1 ? "1 page" : files.length + " pages";
        screen("Your scan", count + "  ·  Tap a page to review");
        ListView list = new ListView(this);
        list.setBackground(fill(SURFACE, 20));
        list.setDividerHeight(1);
        list.setAdapter(fileAdapter(files, this::draftRow));
        list.setOnItemClickListener((p, v, i, id) -> reviewPage(files[i], i));
        add(list, 0);
        gap(12);
        row(button("+ Scan", false, this::openCamera), button("Photos", false, this::choosePhoto));
        gap(10);
        add(button("Finish PDF", true, this::promptForPdfName), 56);
        gap(compact ? 8 : 16);
        TextView clear = button("Clear draft", false, () -> confirmClearDraft(files));
        clear.setBackgroundColor(BG);
        clear.setTextColor(GRAY);
        row(clear, button("Library", false, this::showLibrary));
    }

    private void confirmClearDraft(File[] files) {
        confirmDiscard(
                "Discard all pages in this draft? Saved PDFs will stay.",
                () -> {
                    for (File page : files) {
                        page.delete();
                    }
                    home();
                });
    }

    private interface FileRow {
        View create(File file, int position);
    }

    private BaseAdapter fileAdapter(File[] files, FileRow row) {
        return new BaseAdapter() {
            @Override
            public int getCount() {
                return files.length;
            }

            @Override
            public File getItem(int position) {
                return files[position];
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View old, ViewGroup parent) {
                return row.create(getItem(position), position);
            }
        };
    }

    private View draftRow(File file, int position) {
        LinearLayout item = line(false);
        item.setPadding(dp(14), dp(10), dp(18), dp(10));
        ImageView thumbnail = new ImageView(Main.this);
        thumbnail.setBackgroundColor(BG);
        item.addView(thumbnail, dp(64), dp(82));
        WORKER.execute(
                () -> {
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inSampleSize = 8;
                    Bitmap bitmap = BitmapFactory.decodeFile(file.getPath(), options);
                    runOnUiThread(() -> thumbnail.setImageBitmap(bitmap));
                });
        TextView title = label("    Page " + (position + 1), 17, INK, true);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        item.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        item.addView(label("›", 26, GRAY, false));
        return item;
    }

    private void reviewPage(File page, int index) {
        Dialog dialog = new Dialog(this, android.R.style.Theme_Material_NoActionBar);
        LinearLayout content = line(true);
        content.setBackgroundColor(BG);
        content.setPadding(dp(16), dp(22), dp(16), dp(24));
        ImageView image = new ImageView(this);
        image.setImageBitmap(BitmapFactory.decodeFile(page.getPath()));
        content.addView(label("Page " + (index + 1), 20, INK, true));
        content.addView(image, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        TextView removeButton =
                button(
                        "Remove page",
                        false,
                        () ->
                                confirmDiscard(
                                        "Discard this page?",
                                        () -> {
                                            page.delete();
                                            dialog.dismiss();
                                            home();
                                        }));
        removeButton.setTextColor(GRAY);
        content.addView(removeButton, MATCH_PARENT, dp(54));
        content.addView(button("Done", true, dialog::dismiss), MATCH_PARENT, dp(54));
        dialog.setContentView(content);
        dialog.show();
    }

    private void launch(Intent intent, int requestCode) {
        try {
            startActivityForResult(intent, requestCode);
        } catch (Exception e) {
            toast("No app available for this action.");
        }
    }

    void closeCamera() {
        if (cameraView != null) {
            cameraView.close();
            layers.removeView(cameraView);
            cameraView = null;
        }
    }

    @Override
    protected void onDestroy() {
        if (!busy) {
            forgetPreview();
        }
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        active = false;
        closeCamera();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        active = true;
        if (inCamera) {
            openCamera();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code != CAMERA_PERMISSION) {
            return;
        }
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) {
            openCamera();
        } else {
            home();
            toast("Allow camera access in Settings to scan, or choose a photo.");
        }
    }

    private void openCamera() {
        inLibrary = false;
        photo = null;
        preview = null;
        quarterTurns = 0;
        corners = null;
        if (!active) {
            inCamera = true;
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            inCamera = false;
            requestPermissions(new String[] {Manifest.permission.CAMERA}, CAMERA_PERMISSION);
            return;
        }
        inCamera = true;
        root.removeAllViews();
        root.setVisibility(View.GONE);
        if (cameraView != null && cameraView.closed) {
            closeCamera();
        }
        if (cameraView == null) {
            cameraView = new Capture(this);
            layers.addView(cameraView, 0, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            cameraView.requestApplyInsets();
        } else {
            cameraView.resumePreview();
        }
    }

    void captured(byte[] jpeg) {
        inCamera = false;
        fromCamera = true;
        root.setVisibility(View.VISIBLE);
        root.requestApplyInsets();
        loadPhoto(null, jpeg);
    }

    private void choosePdf() {
        Intent intent =
                new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/pdf");
        launch(intent, PICK_PDF);
    }

    private void choosePhoto() {
        launch(
                new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .setType("image/*")
                        .addCategory(Intent.CATEGORY_OPENABLE),
                PICK_PHOTO);
    }

    void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onActivityResult(int id, int result, Intent data) {
        super.onActivityResult(id, result, data);
        if (result == RESULT_OK && data != null && data.getData() != null) {
            if (id == PICK_PHOTO) {
                inLibrary = false;
                loadPhoto(data.getData());
            } else if (id == SAVE_COPY && pendingDownload != null) {
                copyTo(data.getData());
            } else if (id == PICK_PDF) {
                importPdf(data.getData());
            }
        }
    }

    // Each task returns the UI action to run once the background work succeeds.
    private void runJob(String message, Callable<Runnable> task) {
        busy = true;
        screen(message, "");
        if (compact) {
            add(label(message, 18, INK, true), 44);
        }
        add(new ProgressBar(this), 64);
        gap(1);
        WORKER.execute(
                () -> {
                    try {
                        Runnable onSuccess = task.call();
                        runOnUiThread(() -> finishJob(onSuccess));
                    } catch (Exception | OutOfMemoryError error) {
                        runOnUiThread(() -> finishJob(this::recoverFromError));
                    }
                });
    }

    private void finishJob(Runnable next) {
        if (!isDestroyed()) {
            busy = false;
            next.run();
        }
    }

    private void recoverFromError() {
        toast("Couldn’t finish. Check the file and available storage.");
        if (photo != null && corners != null) {
            showEditor();
        } else {
            home();
        }
    }

    private void loadPhoto(Uri uri) {
        loadPhoto(uri, null);
    }

    // With neither input supplied, restore the file saved before a configuration change.
    private void loadPhoto(Uri uri, byte[] jpeg) {
        runJob(
                "Finding edges…",
                () -> {
                    if (jpeg != null) {
                        try (FileOutputStream out = new FileOutputStream(inputFile)) {
                            out.write(jpeg);
                        }
                    } else if (uri != null) {
                        try (InputStream in = getContentResolver().openInputStream(uri);
                                OutputStream out = new FileOutputStream(inputFile)) {
                            transfer(in, out);
                        }
                    }

                    photo = PageImage.decode(inputFile);
                    if (quarterTurns != 0) {
                        photo = PageImage.rotate(photo, quarterTurns);
                    }
                    if (corners == null) {
                        corners = PageImage.detectCorners(photo);
                    }
                    if (restorePreview) {
                        restorePreview = false;
                        preview = PageImage.crop(photo, corners, filter);
                        return this::showPreview;
                    }
                    return this::showEditor;
                });
    }

    private void rotatePage() {
        photo = PageImage.rotate(photo, 1);
        quarterTurns = (quarterTurns + 1) % 4;

        // After a clockwise turn, the old bottom left becomes the new top left.
        float[] rotated = new float[corners.length];
        for (int current = 0; current < corners.length; current += 2) {
            int next = (current + 2) % corners.length;
            rotated[next] = 1 - corners[current + 1];
            rotated[next + 1] = corners[current];
        }
        corners = rotated;
        showEditor();
    }

    private void resetCrop(float[] newCorners) {
        corners = newCorners;
        showEditor();
    }

    private void forgetPreview() {
        if (encodedPreview == null) {
            return;
        }
        Future<File> old = encodedPreview;
        encodedPreview = null;
        WORKER.execute(
                () -> {
                    try {
                        old.get().delete();
                    } catch (Exception ignored) {
                        // A failed encode may have no temporary file to remove.
                    }
                });
    }

    private void showEditor() {
        forgetPreview();
        preview = null;

        screen("Crop page", "Drag the handles to the paper’s edges.");
        add(new Frame(this, photo, corners), 0);
        gap(12);
        row(
                button("Auto", false, () -> resetCrop(PageImage.detectCorners(photo))),
                button("Full", false, () -> resetCrop(Paper.full())),
                button("Rotate", false, this::rotatePage));
        gap(compact ? 8 : 14);
        if (fromCamera) {
            row(
                    button("Retake", false, this::discardPhoto),
                    button("Preview", false, this::renderPreview));
            gap(compact ? 8 : 18);
            row(
                    button("Finish", false, () -> savePage(false)),
                    button("Continue", true, () -> savePage(true)));
        } else {
            row(
                    button("Cancel", false, this::discardPhoto),
                    button("Next", true, this::renderPreview));
        }
    }

    private void discardPhoto() {
        forgetPreview();
        inputFile.delete();
        if (fromCamera) {
            openCamera();
        } else {
            home();
        }
    }

    @Override
    public void onBackPressed() {
        if (busy) {
            return;
        }
        if (inCamera) {
            home();
            return;
        }
        if (openDocument != null) {
            showLibrary();
            return;
        }
        if (inLibrary && (pages().length > 0 || library.list().length == 0)) {
            home();
            return;
        }
        if (preview != null) {
            showEditor();
        } else if (photo != null) {
            discardPhoto();
        } else {
            super.onBackPressed();
        }
    }

    private void renderPreview() {
        forgetPreview();
        preview = null;
        runJob(
                "Preparing page…",
                () -> {
                    preview = PageImage.crop(photo, corners, filter);
                    return this::showPreview;
                });
    }

    // Encode while the user reviews the page. Continue only needs to publish the file.
    private File encode(Bitmap page) throws IOException {
        File temp = File.createTempFile("scan-", ".tmp", getCacheDir());
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(temp))) {
            if (!page.compress(Bitmap.CompressFormat.JPEG, 94, out)) {
                throw new IOException();
            }
        } catch (IOException e) {
            temp.delete();
            throw e;
        }
        return temp;
    }

    private void savePage(boolean scanAnother) {
        if (busy) {
            return;
        }

        Future<File> pending = encodedPreview;
        runJob(
                "Saving page…",
                () -> {
                    File jpeg =
                            pending == null
                                    ? encode(PageImage.crop(photo, corners, filter))
                                    : pending.get();
                    File page = new File(draftFolder, System.currentTimeMillis() + ".jpg");
                    if (!jpeg.renameTo(page)) {
                        throw new IOException("Could not move the page into the draft");
                    }
                    inputFile.delete();
                    return () -> pageSaved(scanAnother);
                });
    }

    private void pageSaved(boolean scanAnother) {
        encodedPreview = null;
        if (scanAnother) {
            openCamera();
            return;
        }

        // home() clears the capture state. A gallery import returns to the draft.
        boolean promptForName = fromCamera;
        home();
        if (promptForName) {
            promptForPdfName();
        }
    }

    private TextView filterButton(String label, int mode) {
        return button(
                label,
                mode == filter,
                () -> {
                    if (mode != filter) {
                        filter = mode;
                        renderPreview();
                    }
                });
    }

    private void showPreview() {
        Bitmap page = preview;
        encodedPreview = WORKER.submit(() -> encode(page));
        screen(
                "Preview",
                fromCamera
                        ? "Check the result or return to adjust the edges."
                        : "Choose the clearest version of your notes.");
        ImageView image = new ImageView(this);
        image.setImageBitmap(preview);
        add(image, 0);
        gap(12);
        row(
                filterButton("Original", PageImage.ORIGINAL),
                filterButton("Clean", PageImage.CLEAN),
                filterButton("Gray", PageImage.GRAYSCALE));
        gap(compact ? 8 : 14);
        if (fromCamera) {
            row(
                    button("Crop", false, this::showEditor),
                    button("Retake", false, this::discardPhoto),
                    button("Finish", false, () -> savePage(false)));
            gap(compact ? 8 : 18);
            add(button("Continue", true, () -> savePage(true)), 52);
        } else {
            row(
                    button("Crop", false, this::showEditor),
                    button("Add page", true, () -> savePage(false)));
        }
    }

    private void promptForPdfName() {
        showNameDialog(null);
    }

    private void showNameDialog(File existing) {
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setSelectAllOnFocus(true);
        input.setText(
                existing == null
                        ? "Scan "
                                + new java.text.SimpleDateFormat("yyyy-MM-dd HHmmss", Locale.US)
                                        .format(new Date())
                        : existing.getName().replaceFirst("[.]pdf$", ""));
        FrameLayout holder = new FrameLayout(this);
        holder.setPadding(dp(20), dp(4), dp(20), 0);
        holder.addView(input, MATCH_PARENT, WRAP_CONTENT);
        AlertDialog dialog =
                new AlertDialog.Builder(this)
                        .setTitle("Name your PDF")
                        .setView(holder)
                        .setNegativeButton("Cancel", null)
                        .setNeutralButton(existing == null ? "Save" : "Rename", null)
                        .setPositiveButton("Share", null)
                        .create();
        dialog.show();
        input.requestFocus();
        for (int id : new int[] {BUTTON_POSITIVE, BUTTON_NEGATIVE, BUTTON_NEUTRAL}) {
            Button action = dialog.getButton(id);
            action.setAllCaps(false);
            action.setMinHeight(dp(48));
            action.setPadding(dp(14), 0, dp(14), 0);
        }
        dialog.getButton(BUTTON_POSITIVE)
                .setOnClickListener(view -> submitName(dialog, input, existing, true));
        dialog.getButton(BUTTON_NEUTRAL)
                .setOnClickListener(view -> submitName(dialog, input, existing, false));
    }

    private void submitName(AlertDialog dialog, EditText input, File existing, boolean send) {
        String name;
        try {
            name = Library.normalizeName(input.getText().toString());
        } catch (IllegalArgumentException error) {
            input.setError(error.getMessage());
            return;
        }

        dialog.dismiss();
        if (existing == null) {
            finishPdf(name, send);
            return;
        }

        File destination = new File(existing.getParentFile(), name);
        if (!destination.equals(existing) && !existing.renameTo(destination)) {
            toast("Couldn’t rename PDF.");
            return;
        }

        showLibrary();
        if (send) {
            share(destination);
        }
    }

    private void finishPdf(String name, boolean send) {
        File[] files = pages();
        if (files.length == 0) {
            return;
        }
        runJob(
                "Creating PDF…",
                () -> {
                    int[][] sizes = new int[files.length][2];
                    for (int i = 0; i < files.length; i++) {
                        BitmapFactory.Options options = new BitmapFactory.Options();
                        options.inJustDecodeBounds = true;
                        BitmapFactory.decodeFile(files[i].getPath(), options);
                        sizes[i] = new int[] {options.outWidth, options.outHeight};
                    }
                    File pdf = library.finish(name, files, out -> new Pdf(out).write(files, sizes));
                    return () -> {
                        showLibrary();
                        if (send) {
                            share(pdf);
                        } else {
                            toast("Saved to library");
                        }
                    };
                });
    }

    private void share(File pdf) {
        Uri uri = SharedPdf.uri(pdf);
        Intent send =
                new Intent(Intent.ACTION_SEND)
                        .setType("application/pdf")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .putExtra(Intent.EXTRA_TITLE, pdf.getName())
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newUri(getContentResolver(), pdf.getName(), uri));
        launch(Intent.createChooser(send, "Share PDF"), SHARE_PDF);
    }

    private void transfer(InputStream in, OutputStream out) throws IOException {
        if (in == null || out == null) {
            throw new IOException();
        }
        byte[] buffer = new byte[65536];
        int bytesRead;
        while ((bytesRead = in.read(buffer)) != -1) {
            out.write(buffer, 0, bytesRead);
        }
    }

    private void copyTo(Uri uri) {
        File pdf = pendingDownload;
        pendingDownload = null;
        runJob(
                "Saving copy…",
                () -> {
                    try (InputStream in = new FileInputStream(pdf);
                            OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                        transfer(in, out);
                    }
                    return () -> {
                        showLibrary();
                        toast("Copy saved");
                    };
                });
    }

    private void importPdf(Uri uri) {
        runJob(
                "Adding PDF…",
                () -> {
                    String title = "Imported scan";
                    try (android.database.Cursor cursor =
                            getContentResolver()
                                    .query(
                                            uri,
                                            new String[] {OpenableColumns.DISPLAY_NAME},
                                            null,
                                            null,
                                            null)) {
                        if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                            title = Library.normalizeName(cursor.getString(0));
                        }
                    } catch (RuntimeException ignored) {
                        // The provider may not expose a display name. Keep the default.
                    }
                    library.save(
                            title,
                            out -> {
                                try (InputStream in = getContentResolver().openInputStream(uri)) {
                                    transfer(in, out);
                                }
                            });
                    return this::showLibrary;
                });
    }

    private void showLibrary() {
        openDocument = null;
        inLibrary = true;
        File[] files = library.list();
        int draft = pages().length;
        screen(
                "Library",
                files.length + " PDF" + (files.length == 1 ? "" : "s") + "  ·  On this device");
        if (draft > 0) {
            add(
                    button(
                            "Resume draft  ·  " + draft + (draft == 1 ? " page" : " pages"),
                            true,
                            this::home),
                    52);
            gap(12);
        }
        if (files.length == 0) {
            add(label("Finished scans will appear here.", 16, GRAY, false), 0);
        } else {
            ListView list = new ListView(this);
            list.setDividerHeight(dp(8));
            list.setAdapter(fileAdapter(files, this::libraryRow));
            list.setOnItemClickListener((p, v, i, id) -> viewPdf(files[i], 0));
            add(list, 0);
        }
        gap(12);
        if (draft == 0) {
            add(button("New scan", true, this::openCamera), 54);
            gap(10);
        }
        TextView importButton = button("Import PDF", false, this::choosePdf);
        if (draft == 0) {
            row(button("Photos", false, this::choosePhoto), importButton);
        } else {
            add(importButton, 50);
        }
    }

    private View libraryRow(File pdf, int position) {
        LinearLayout item = line(false);
        item.setBackground(fill(SURFACE, 18));
        item.setPadding(dp(14), dp(15), dp(12), dp(15));

        TextView badge = label("PDF", 13, BG, true);
        badge.setBackground(fill(INK, 8));
        item.addView(badge, dp(44), dp(56));

        LinearLayout details = line(true);
        details.setPadding(dp(12), 0, dp(4), 0);
        TextView title = label(pdf.getName(), 16, INK, true);
        title.setGravity(Gravity.START);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        details.addView(title, MATCH_PARENT, WRAP_CONTENT);

        String date =
                DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(pdf.lastModified()));
        TextView meta =
                label(
                        date
                                + "  ·  "
                                + android.text.format.Formatter.formatShortFileSize(
                                        Main.this, pdf.length()),
                        13,
                        GRAY,
                        false);
        meta.setGravity(Gravity.START);
        details.addView(meta, MATCH_PARENT, WRAP_CONTENT);
        item.addView(details, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));

        TextView menu = button("•••", false, () -> showPdfActions(pdf));
        menu.setContentDescription("Options for " + pdf.getName());
        menu.setFocusable(false);
        item.addView(menu, dp(48), dp(48));
        return item;
    }

    private void showPdfActions(File pdf) {
        String[] options = {"Open", "Rename or share", "Save a copy", "Delete"};
        new AlertDialog.Builder(this)
                .setTitle(pdf.getName())
                .setItems(
                        options,
                        (dialog, action) -> {
                            switch (action) {
                                case 0:
                                    viewPdf(pdf, 0);
                                    break;
                                case 1:
                                    showNameDialog(pdf);
                                    break;
                                case 2:
                                    chooseDestination(pdf);
                                    break;
                                case 3:
                                    confirmDelete(pdf);
                                    break;
                            }
                        })
                .show();
    }

    private void chooseDestination(File pdf) {
        pendingDownload = pdf;
        Intent intent =
                new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/pdf")
                        .putExtra(Intent.EXTRA_TITLE, pdf.getName());
        launch(intent, SAVE_COPY);
    }

    private void confirmDelete(File pdf) {
        confirmDiscard(
                "Remove " + pdf.getName() + " from this library?",
                () -> {
                    if (pdf.delete()) {
                        pdf.getParentFile().delete();
                    } else {
                        toast("Couldn’t delete PDF.");
                    }
                    showLibrary();
                });
    }

    private void viewPdf(File file, int index) {
        openDocument = file;
        screen(file.getName(), "Loading page…");
        TextView pending = label("Opening PDF…", 16, GRAY, false);
        add(pending, 0);
        add(button("Library", false, this::showLibrary), 50);
        WORKER.execute(() -> renderPdfPage(file, index, pending));
    }

    private void renderPdfPage(File file, int index, TextView pending) {
        try (ParcelFileDescriptor descriptor =
                        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
                PdfRenderer pdf = new PdfRenderer(descriptor);
                PdfRenderer.Page page = pdf.openPage(index)) {
            int count = pdf.getPageCount();
            float scale = 2000f / Math.max(page.getWidth(), page.getHeight());
            int width = Math.max(1, Math.round(page.getWidth() * scale));
            int height = Math.max(1, Math.round(page.getHeight() * scale));
            Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(WHITE);
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            runOnUiThread(() -> displayPdfPage(file, index, count, bitmap, pending));
        } catch (Exception | OutOfMemoryError error) {
            String message = "Preview unavailable. Use the library menu to save a copy.";
            runOnUiThread(() -> pending.setText(message));
        }
    }

    private void displayPdfPage(File file, int index, int count, Bitmap bitmap, TextView pending) {
        if (isDestroyed() || pending.getParent() == null) {
            return;
        }
        root.removeAllViews();
        TextView name = label(file.getName(), 19, INK, true);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        add(name, 48);
        ImageView image = new ImageView(this);
        image.setImageBitmap(bitmap);
        add(image, 0);
        gap(8);
        TextView previous = button("Previous", false, () -> viewPdf(file, index - 1));
        TextView next = button("Next", false, () -> viewPdf(file, index + 1));
        previous.setEnabled(index > 0);
        next.setEnabled(index + 1 < count);
        if (!previous.isEnabled()) {
            previous.setAlpha(0.35f);
        }
        if (!next.isEnabled()) {
            next.setAlpha(0.35f);
        }
        if (count > 1) {
            row(previous, label((index + 1) + " / " + count, 15, GRAY, true), next);
            gap(10);
        }
        row(
                button("Library", false, this::showLibrary),
                button("Share", true, () -> showNameDialog(file)));
    }
}
