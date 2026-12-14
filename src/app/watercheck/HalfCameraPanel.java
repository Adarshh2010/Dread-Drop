package app.watercheck;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.function.BiConsumer;

import static app.watercheck.Views.*;

/**
 * Lightweight half-screen Camera2 sheet inspired by quick inline camera drawers.
 * Runs camera setup and JPEG compression off the UI thread to keep input lag-free.
 */
final class HalfCameraPanel {
    private final Context context;
    private final FrameLayout scrim;
    private final LinearLayout sheet;
    private final TextureView preview;
    private final TextView captionView;
    private final Button snapButton;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final BiConsumer<File, Bitmap> onSnapped;

    private HandlerThread camThread;
    private Handler camHandler;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private Size previewSize;
    private boolean useFront;
    private boolean openRequested;
    private boolean capturing;
    private int sensorOrientation;

    HalfCameraPanel(Context context, BiConsumer<File, Bitmap> onSnapped) {
        this.context = context;
        this.onSnapped = onSnapped;

        scrim = new FrameLayout(context);
        scrim.setBackgroundColor(0x99000000);
        scrim.setVisibility(View.GONE);
        scrim.setOnClickListener(v -> close());

        sheet = column(context);
        sheet.setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 16));
        sheet.setBackground(tile(context, PANEL, 22));
        sheet.setClickable(true);

        LinearLayout header = row(context);
        LinearLayout titles = column(context);
        titles.addView(caption(context, "WATER CAM", SALMON));
        captionView = text(context, "Frame your glass or bottle", 13, MUTED, "sans-serif");
        titles.addView(captionView);
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));

        Button flip = button(context, "Flip", false, this::flipCamera);
        flip.setMinimumHeight(dp(context, 38));
        flip.setMinHeight(dp(context, 38));
        LinearLayout.LayoutParams flipLp = new LinearLayout.LayoutParams(-2, -2);
        flipLp.rightMargin = dp(context, 8);
        header.addView(flip, flipLp);

        Button closeBtn = button(context, "Close", false, this::close);
        closeBtn.setMinimumHeight(dp(context, 38));
        closeBtn.setMinHeight(dp(context, 38));
        header.addView(closeBtn);
        sheet.addView(header);

        FrameLayout viewport = new FrameLayout(context);
        outlined(context, viewport, SALMON);
        viewport.setClipToOutline(true);
        preview = new TextureView(context);
        preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
                if (openRequested) startCamera(width, height);
            }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
                configureTransform(width, height);
            }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
                stopCamera();
                return true;
            }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture surface) { }
        });
        viewport.addView(preview, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams viewLp = new LinearLayout.LayoutParams(-1, 0, 1);
        viewLp.topMargin = dp(context, 10);
        viewLp.bottomMargin = dp(context, 12);
        sheet.addView(viewport, viewLp);

        snapButton = button(context, "Snap water pic", true, this::capture);
        sheet.addView(snapButton);

        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                contentWidth(context), sheetHeight(), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        scrim.addView(sheet, sheetLp);
    }

    private int sheetHeight() {
        return Math.min(dp(context, 440), Math.round(context.getResources().getDisplayMetrics().heightPixels * 0.50f));
    }

    View view() {
        return scrim;
    }

    boolean isOpen() {
        return openRequested;
    }

    void open() {
        if (openRequested) return;
        openRequested = true;
        capturing = false;
        captionView.setText("Starting camera...");
        snapButton.setEnabled(true);
        ensureThread();
        scrim.setVisibility(View.VISIBLE);
        int sheetH = sheetHeight();
        sheet.setTranslationY(sheetH);
        sheet.animate().translationY(0).setDuration(200).start();
        if (preview.isAvailable()) {
            startCamera(preview.getWidth(), preview.getHeight());
        }
    }

    void close() {
        if (!openRequested && scrim.getVisibility() == View.GONE) return;
        openRequested = false;
        stopCamera();
        quitThread();
        int sheetH = sheetHeight();
        sheet.animate().translationY(sheetH).setDuration(160).withEndAction(() -> {
            if (!openRequested) scrim.setVisibility(View.GONE);
        }).start();
    }

    private void flipCamera() {
        if (!openRequested) return;
        useFront = !useFront;
        stopCamera();
        if (preview.isAvailable()) startCamera(preview.getWidth(), preview.getHeight());
    }

    private void ensureThread() {
        if (camThread != null && camThread.isAlive()) return;
        camThread = new HandlerThread("WaterCam");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());
    }

    private void quitThread() {
        if (camThread != null) {
            camThread.quitSafely();
            camThread = null;
            camHandler = null;
        }
    }

    @SuppressLint("MissingPermission")
    private void startCamera(int viewW, int viewH) {
        if (!openRequested || context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        ensureThread();
        Handler bg = camHandler;
        if (bg == null) return;
        bg.post(() -> {
            if (!openRequested) return;
            CameraManager manager = context.getSystemService(CameraManager.class);
            if (manager == null) return;
            try {
                String id = pickCameraId(manager);
                if (id == null) {
                    ui.post(() -> captionView.setText("No camera available."));
                    return;
                }
                CameraCharacteristics chars = manager.getCameraCharacteristics(id);
                Integer orient = chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
                sensorOrientation = orient == null ? 90 : orient;
                StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                previewSize = choosePreviewSize(map);
                ui.post(() -> configureTransform(viewW, viewH));
                manager.openCamera(id, new CameraDevice.StateCallback() {
                    @Override public void onOpened(CameraDevice device) {
                        if (!openRequested) {
                            device.close();
                            return;
                        }
                        camera = device;
                        createSession(device);
                    }
                    @Override public void onDisconnected(CameraDevice device) {
                        device.close();
                        if (camera == device) camera = null;
                    }
                    @Override public void onError(CameraDevice device, int error) {
                        device.close();
                        if (camera == device) camera = null;
                        ui.post(() -> captionView.setText("Camera busy."));
                    }
                }, bg);
            } catch (CameraAccessException | SecurityException e) {
                ui.post(() -> captionView.setText("Camera unavailable."));
            }
        });
    }

    private String pickCameraId(CameraManager manager) throws CameraAccessException {
        String[] ids = manager.getCameraIdList();
        if (ids.length == 0) return null;
        int wanted = useFront ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK;
        for (String id : ids) {
            Integer facing = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
            if (facing != null && facing == wanted) return id;
        }
        return ids[0];
    }

    private static Size choosePreviewSize(StreamConfigurationMap map) {
        if (map == null) return new Size(640, 480);
        Size[] choices = map.getOutputSizes(SurfaceTexture.class);
        if (choices == null || choices.length == 0) return new Size(640, 480);
        Size best = choices[0];
        int bestScore = Integer.MAX_VALUE;
        for (Size option : choices) {
            int w = option.getWidth();
            int h = option.getHeight();
            if (w > 1280 || h > 960) continue;
            int score = Math.abs(w - 960) + Math.abs(h - 720);
            if (score < bestScore) {
                bestScore = score;
                best = option;
            }
        }
        return best;
    }

    private void createSession(CameraDevice device) {
        SurfaceTexture texture = preview.getSurfaceTexture();
        if (texture == null || previewSize == null) return;
        texture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
        Surface surface = new Surface(texture);
        try {
            CaptureRequest.Builder req = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            req.addTarget(surface);
            req.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            device.createCaptureSession(Collections.singletonList(surface), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    if (!openRequested || camera == null) {
                        s.close();
                        return;
                    }
                    session = s;
                    try {
                        s.setRepeatingRequest(req.build(), null, camHandler);
                        ui.post(() -> captionView.setText("Frame your glass or bottle"));
                    } catch (CameraAccessException | IllegalStateException ignored) { }
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) {
                    ui.post(() -> captionView.setText("Preview unavailable."));
                }
            }, camHandler);
        } catch (CameraAccessException | IllegalStateException ignored) { }
    }

    private void configureTransform(int viewW, int viewH) {
        if (previewSize == null || viewW <= 0 || viewH <= 0) return;
        WindowManager wm = context.getSystemService(WindowManager.class);
        int rotation = wm != null && wm.getDefaultDisplay() != null ? wm.getDefaultDisplay().getRotation() : Surface.ROTATION_0;
        Matrix matrix = new Matrix();
        float cx = viewW / 2f;
        float cy = viewH / 2f;
        float bufW = previewSize.getWidth();
        float bufH = previewSize.getHeight();
        boolean rotated90 = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270;
        if (rotated90) {
            RectF viewRect = new RectF(0, 0, viewW, viewH);
            RectF bufRect = new RectF(0, 0, bufH, bufW);
            bufRect.offset(cx - bufRect.centerX(), cy - bufRect.centerY());
            matrix.setRectToRect(viewRect, bufRect, Matrix.ScaleToFit.FILL);
            float scale = Math.max(viewH / bufH, viewW / bufW);
            matrix.postScale(scale, scale, cx, cy);
            matrix.postRotate(90f * (rotation - 2), cx, cy);
        } else {
            boolean portraitSensor = sensorOrientation == 90 || sensorOrientation == 270;
            float srcW = portraitSensor ? bufH : bufW;
            float srcH = portraitSensor ? bufW : bufH;
            float scale = Math.max(viewW / srcW, viewH / srcH);
            matrix.setScale((srcW * scale) / viewW, (srcH * scale) / viewH, cx, cy);
        }
        preview.setTransform(matrix);
    }

    private void capture() {
        if (!openRequested || capturing || !preview.isAvailable()) return;
        capturing = true;
        snapButton.setEnabled(false);
        captionView.setText("Saving...");
        int w = Math.max(1, preview.getWidth());
        int h = Math.max(1, preview.getHeight());
        float scale = Math.min(1f, 720f / Math.max(w, h));
        Bitmap frame = preview.getBitmap(Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)));
        if (frame == null) {
            capturing = false;
            snapButton.setEnabled(true);
            captionView.setText("Try again");
            return;
        }
        ensureThread();
        Handler bg = camHandler;
        if (bg == null) return;
        bg.post(() -> {
            File dir = new File(context.getFilesDir(), "pics");
            if (!dir.exists()) dir.mkdirs();
            File out = new File(dir, "water_" + System.currentTimeMillis() + ".jpg");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                frame.compress(Bitmap.CompressFormat.JPEG, 85, fos);
                ui.post(() -> {
                    capturing = false;
                    close();
                    onSnapped.accept(out, frame);
                });
            } catch (IOException e) {
                ui.post(() -> {
                    capturing = false;
                    snapButton.setEnabled(true);
                    captionView.setText("Save failed");
                });
            }
        });
    }

    private void stopCamera() {
        Handler bg = camHandler;
        CameraCaptureSession s = session;
        CameraDevice c = camera;
        session = null;
        camera = null;
        if (bg != null) {
            bg.post(() -> closeSync(s, c));
        } else {
            closeSync(s, c);
        }
    }

    private static void closeSync(CameraCaptureSession s, CameraDevice c) {
        if (s != null) {
            try { s.close(); } catch (RuntimeException ignored) { }
        }
        if (c != null) {
            try { c.close(); } catch (RuntimeException ignored) { }
        }
    }
}
