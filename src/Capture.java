package org.paperleaf.notes;

import static android.hardware.camera2.CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES;
import static android.hardware.camera2.CameraCharacteristics.LENS_FACING;
import static android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK;
import static android.hardware.camera2.CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP;
import static android.hardware.camera2.CameraCharacteristics.SENSOR_ORIENTATION;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureFailure;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.Looper;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.nio.ByteBuffer;
import java.util.Arrays;

// All session callbacks run on the main looper. Old callbacks are ignored after close.
final class Capture extends FrameLayout implements TextureView.SurfaceTextureListener {

    final Main owner;
    final TextureView viewfinder;
    final FrameLayout stage;
    final TextView pageNumber;
    final TextView status;
    final View shutter;
    final Handler mainHandler = new Handler(Looper.getMainLooper());

    CameraDevice device;
    CameraCaptureSession session;
    CaptureRequest previewRequest;
    ImageReader reader;
    Surface surface;
    Size previewSize;
    int sensorOrientation;

    boolean closed;
    boolean shooting;
    boolean reviewing;
    boolean supportsContinuousFocus;
    boolean supportsZeroShutterLag;
    final Runnable timeout = () -> fail("Camera timed out. Try scanning again.");

    Capture(Main activity) {
        super(activity);
        owner = activity;
        setBackgroundColor(Main.BG);
        LinearLayout stack = activity.line(true);
        addView(stack, MATCH_PARENT, MATCH_PARENT);
        stack.setOnApplyWindowInsetsListener(
                (view, insets) -> {
                    view.setPadding(
                            insets.getSystemWindowInsetLeft() + activity.dp(12),
                            insets.getSystemWindowInsetTop(),
                            insets.getSystemWindowInsetRight() + activity.dp(12),
                            insets.getSystemWindowInsetBottom() + activity.dp(8));
                    return insets;
                });
        status = activity.label("Opening camera…", 15, Main.GRAY, false);
        stack.addView(status, MATCH_PARENT, activity.dp(activity.compact ? 30 : 52));
        stage = new FrameLayout(activity);
        stack.addView(stage, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        viewfinder = new TextureView(activity);
        viewfinder.setSurfaceTextureListener(this);
        stage.addView(
                viewfinder,
                new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER));
        stage.addOnLayoutChangeListener(
                (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                        fitPreview());
        LinearLayout bar = activity.line(false);
        stack.addView(bar, MATCH_PARENT, activity.dp(activity.compact ? 80 : 104));
        pageNumber = activity.label("", 15, Main.GRAY, true);
        bar.addView(pageNumber, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        shutter = new View(activity);
        shutter.setBackground(activity.fill(Color.WHITE, 40));
        shutter.setContentDescription("Take photo");
        shutter.setOnClickListener(view -> takePhoto());
        FrameLayout ring = new FrameLayout(activity);
        android.graphics.drawable.GradientDrawable border = activity.fill(Color.TRANSPARENT, 40);
        border.setStroke(activity.dp(2), Color.WHITE);
        ring.setBackground(border);
        ring.addView(
                shutter,
                new FrameLayout.LayoutParams(activity.dp(60), activity.dp(60), Gravity.CENTER));
        bar.addView(ring, activity.dp(72), activity.dp(72));
        TextView done =
                activity.button(
                        "Done",
                        false,
                        () -> {
                            if (!shooting) {
                                activity.home();
                            }
                        });
        done.setBackgroundColor(Main.BG);
        bar.addView(done, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        enableShutter(false);
        updateCount();
    }

    private void updateCount() {
        pageNumber.setText("Page " + (owner.pages().length + 1));
    }

    private void enableShutter(boolean enabled) {
        shutter.setEnabled(enabled);
        shutter.setAlpha(enabled ? 1f : 0.3f);
    }

    private int displayRotation() {
        return owner.getWindowManager().getDefaultDisplay().getRotation() * 90;
    }

    private int jpegOrientation() {
        return (sensorOrientation - displayRotation() + 360) % 360;
    }

    private void fitPreview() {
        if (previewSize == null || stage.getWidth() == 0 || stage.getHeight() == 0) {
            return;
        }
        boolean swapAxes = jpegOrientation() % 180 != 0;
        int streamWidth = swapAxes ? previewSize.getHeight() : previewSize.getWidth();
        int streamHeight = swapAxes ? previewSize.getWidth() : previewSize.getHeight();
        float scale =
                Math.min(
                        (float) stage.getWidth() / streamWidth,
                        (float) stage.getHeight() / streamHeight);
        int width = Math.round(streamWidth * scale);
        int height = Math.round(streamHeight * scale);
        if (viewfinder.getLayoutParams().width != width
                || viewfinder.getLayoutParams().height != height) {
            viewfinder.setLayoutParams(new FrameLayout.LayoutParams(width, height, Gravity.CENTER));
        }
        Matrix transform = new Matrix();
        if (displayRotation() % 180 != 0) {
            transform.setScale(
                    (float) height / width, (float) width / height, width / 2f, height / 2f);
        }
        transform.postRotate(-displayRotation(), width / 2f, height / 2f);
        viewfinder.setTransform(transform);
    }

    // Prefer a matching field of view and avoid decoding full sensor resolution.
    private static Size chooseSize(Size[] sizes, int targetWidth, double aspectRatio) {
        Size best = null;
        double cost = Double.MAX_VALUE;
        for (Size size : sizes) {
            double score =
                    Math.abs(size.getWidth() - targetWidth)
                            + Math.abs((double) size.getWidth() / size.getHeight() - aspectRatio)
                                    * 4000;
            if (score < cost) {
                best = size;
                cost = score;
            }
        }
        return best;
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture surfaceTexture, int width, int height) {
        if (closed) {
            return;
        }
        try {
            CameraManager manager = owner.getSystemService(CameraManager.class);
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics info = manager.getCameraCharacteristics(id);
                if (info.get(LENS_FACING) != LENS_FACING_BACK) {
                    continue;
                }
                StreamConfigurationMap map = info.get(SCALER_STREAM_CONFIGURATION_MAP);
                if (map == null) {
                    continue;
                }
                configureOutputs(surfaceTexture, info, map);
                mainHandler.postDelayed(timeout, 10_000);
                manager.openCamera(id, deviceCallback, mainHandler);
                return;
            }
            fail("No rear camera found. Choose a photo instead.");
        } catch (Exception e) {
            fail("Couldn’t open the rear camera. Check camera access.");
        }
    }

    private void configureOutputs(
            SurfaceTexture surfaceTexture, CameraCharacteristics info, StreamConfigurationMap map) {
        sensorOrientation = info.get(SENSOR_ORIENTATION);
        for (int mode : info.get(CONTROL_AF_AVAILABLE_MODES)) {
            if (mode == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) {
                supportsContinuousFocus = true;
            }
        }
        supportsZeroShutterLag =
                info.getAvailableCaptureRequestKeys().contains(CaptureRequest.CONTROL_ENABLE_ZSL);
        Size jpeg = chooseSize(map.getOutputSizes(ImageFormat.JPEG), 2560, 4.0 / 3);
        previewSize =
                chooseSize(
                        map.getOutputSizes(SurfaceTexture.class),
                        1280,
                        (double) jpeg.getWidth() / jpeg.getHeight());
        surfaceTexture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
        fitPreview();
        surface = new Surface(surfaceTexture);
        reader = ImageReader.newInstance(jpeg.getWidth(), jpeg.getHeight(), ImageFormat.JPEG, 2);
        reader.setOnImageAvailableListener(this::onImageReady, mainHandler);
    }

    private final CameraDevice.StateCallback deviceCallback =
            new CameraDevice.StateCallback() {

                @Override
                public void onOpened(CameraDevice camera) {
                    if (closed) {
                        camera.close();
                        return;
                    }
                    device = camera;
                    createSession();
                }

                @Override
                public void onDisconnected(CameraDevice camera) {
                    camera.close();
                    fail("Camera disconnected.");
                }

                @Override
                public void onError(CameraDevice camera, int errorCode) {
                    camera.close();
                    fail("Camera unavailable. Check camera access and try again.");
                }
            };

    private CaptureRequest.Builder buildRequest(int template, Surface target)
            throws CameraAccessException {
        CaptureRequest.Builder builder = device.createCaptureRequest(template);
        builder.addTarget(target);
        if (supportsContinuousFocus) {
            builder.set(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        }
        return builder;
    }

    private void createSession() {
        try {
            previewRequest = buildRequest(CameraDevice.TEMPLATE_PREVIEW, surface).build();
            device.createCaptureSession(
                    Arrays.asList(surface, reader.getSurface()),
                    new CameraCaptureSession.StateCallback() {

                        @Override
                        public void onConfigured(CameraCaptureSession captureSession) {
                            if (closed) {
                                captureSession.close();
                                return;
                            }
                            session = captureSession;
                            resumePreview();
                        }

                        @Override
                        public void onConfigureFailed(CameraCaptureSession captureSession) {
                            fail("Camera preview unavailable.");
                        }
                    },
                    mainHandler);
        } catch (Exception e) {
            fail("Couldn’t start the camera.");
        }
    }

    void resumePreview() {
        reviewing = false;
        updateCount();
        if (session == null || closed) {
            return;
        }
        try {
            session.setRepeatingRequest(previewRequest, null, mainHandler);
            mainHandler.removeCallbacks(timeout);
            status.setText("Keep all four corners in view");
            enableShutter(true);
        } catch (Exception e) {
            fail("Couldn’t restart the camera.");
        }
    }

    private void takePhoto() {
        if (closed || session == null || shooting || reviewing) {
            return;
        }
        shooting = true;
        enableShutter(false);
        status.setText("Capturing…");
        try {
            CaptureRequest.Builder builder =
                    buildRequest(CameraDevice.TEMPLATE_STILL_CAPTURE, reader.getSurface());
            builder.set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation());
            if (supportsZeroShutterLag) {
                builder.set(CaptureRequest.CONTROL_ENABLE_ZSL, true);
            }
            mainHandler.postDelayed(timeout, 8_000);
            session.capture(
                    builder.build(),
                    new CameraCaptureSession.CaptureCallback() {

                        @Override
                        public void onCaptureFailed(
                                CameraCaptureSession captureSession,
                                CaptureRequest captureRequest,
                                CaptureFailure failure) {
                            if (shooting) {
                                fail("Capture failed. Try scanning again.");
                            }
                        }
                    },
                    mainHandler);
        } catch (Exception e) {
            fail("Couldn’t take a photo.");
        }
    }

    private void onImageReady(ImageReader imageReader) {
        if (closed) {
            return;
        }
        try (Image image = imageReader.acquireLatestImage()) {
            if (image == null || !shooting) {
                return;
            }
            ByteBuffer data = image.getPlanes()[0].getBuffer();
            byte[] jpeg = new byte[data.remaining()];
            data.get(jpeg);
            mainHandler.removeCallbacks(timeout);
            shooting = false;
            reviewing = true;
            try {
                session.stopRepeating();
            } catch (CameraAccessException ignored) {
                // The captured JPEG is already available even if preview cannot be paused.
            }
            owner.captured(jpeg);
        } catch (Exception e) {
            fail("Couldn’t read this photo.");
        }
    }

    private void fail(String message) {
        if (closed) {
            return;
        }
        owner.toast(message);
        if (reviewing) {
            owner.closeCamera();
        } else {
            owner.home();
        }
    }

    void close() {
        if (closed) {
            return;
        }
        closed = true;
        mainHandler.removeCallbacks(timeout);
        if (session != null) {
            session.close();
        }
        if (device != null) {
            device.close();
        }
        if (reader != null) {
            reader.close();
        }
        if (surface != null) {
            surface.release();
        }
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture surfaceTexture, int width, int height) {
        fitPreview();
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture surfaceTexture) {}

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture surfaceTexture) {
        close();
        return true;
    }
}
