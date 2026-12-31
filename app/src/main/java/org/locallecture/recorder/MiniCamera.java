package org.locallecture.recorder;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.*;
import android.util.Size;
import android.view.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Lightweight native Camera2 controller for in-recording mini-camera overlay.
 * Still-only capture (no audio track) so microphone AudioRecord runs uninterrupted.
 */
final class MiniCamera {
    static final int FLASH_OFF = 0, FLASH_AUTO = 1, FLASH_ON = 2;

    private final Context context;
    private final TextureView preview;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicBoolean capturing = new AtomicBoolean(false);

    private HandlerThread bgThread;
    private Handler bg;
    private CameraManager manager;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private CaptureRequest.Builder previewReq;

    private String backId, frontId, currentId;
    private boolean front, flashSupported, torchOn;
    private int flashMode = FLASH_OFF;
    private int sensorOrientation = 90;
    private int afMode = CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE;
    private Size previewSize = new Size(1280, 720);
    private Size captureSize = new Size(1920, 1080);
    private Rect activeArray;
    private volatile float maxZoom = 1f;
    private volatile float zoom = 1f;
    private final Runnable applyPreviewTask = this::applyPreviewNow;

    private volatile boolean closed;
    private boolean pendingPrecapture;
    private Consumer<byte[]> pendingPhoto;
    private Consumer<String> pendingError;
    private Consumer<String> errorHandler;
    private Runnable stateChanged;
    private Runnable precaptureTimeout;

    MiniCamera(Context context, TextureView preview, Runnable onStateChanged, Consumer<String> onError) {
        this.context = context.getApplicationContext();
        this.preview = preview;
        this.stateChanged = onStateChanged;
        this.errorHandler = onError;
        this.manager = context.getSystemService(CameraManager.class);
        discoverCameras();
    }

    private void discoverCameras() {
        if (manager == null) return;
        try {
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics ch = manager.getCameraCharacteristics(id);
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                if (facing == null) continue;
                if (facing == CameraCharacteristics.LENS_FACING_BACK && backId == null) backId = id;
                else if (facing == CameraCharacteristics.LENS_FACING_FRONT && frontId == null) frontId = id;
            }
            if (backId == null && frontId != null) front = true;
        } catch (Exception ignored) {}
    }

    boolean canFlip() { return backId != null && frontId != null; }
    boolean isFront() { return front; }
    boolean hasFlash() { return flashSupported; }
    int flashMode() { return flashMode; }
    boolean isTorchOn() { return torchOn; }
    boolean canZoom() { return activeArray != null && maxZoom > 1.05f; }
    float zoom() { return zoom; }
    float maxZoom() { return maxZoom; }

    /** Pure sensor digital crop on the active module (never switches physical lenses). */
    static Rect computeCropRegion(Rect sensor, float zoomRatio) {
        if (sensor == null || zoomRatio <= 1.001f) return sensor;
        int w = sensor.width(), h = sensor.height();
        int cropW = Math.max(2, Math.round(w / zoomRatio));
        int cropH = Math.max(2, Math.round(h / zoomRatio));
        int left = sensor.left + (w - cropW) / 2;
        int top = sensor.top + (h - cropH) / 2;
        return new Rect(left, top, left + cropW, top + cropH);
    }

    void setZoom(float next) {
        if (closed || !canZoom()) return;
        float clamped = Math.max(1f, Math.min(maxZoom, next));
        if (clamped < 1.03f) clamped = 1f;
        if (Math.abs(clamped - zoom) < 0.005f) return;
        zoom = clamped;
        updatePreviewSettings();
    }

    void cycleZoom() {
        if (closed || !canZoom()) return;
        float next;
        if (zoom < 1.5f) next = Math.min(maxZoom, 2f);
        else if (zoom < 2.6f && maxZoom >= 2.75f) next = Math.min(maxZoom, 3f);
        else next = 1f;
        zoom = next;
        updatePreviewSettings();
        notifyState();
    }

    String flashLabel() {
        if (!flashSupported) return L10n.t(context, "Недоступна", "Unavailable");
        return flashMode == FLASH_ON ? L10n.t(context, "Вкл", "On")
                : flashMode == FLASH_AUTO ? L10n.t(context, "Авто", "Auto")
                : L10n.t(context, "Выкл", "Off");
    }

    void start() {
        if (closed) return;
        startBg();
        if (preview.isAvailable()) {
            openCamera();
        } else {
            preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { openCamera(); }
                @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { applyTransform(w, h); }
                @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return true; }
                @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {}
            });
        }
    }

    void toggleFacing() {
        if (!canFlip() || closed) return;
        front = !front;
        torchOn = false;
        zoom = 1f;
        reopen();
    }

    void cycleFlash() {
        if (!flashSupported || closed) return;
        flashMode = (flashMode + 1) % 3;
        if (flashMode != FLASH_OFF) torchOn = false;
        updatePreviewSettings();
        notifyState();
    }

    void toggleTorch() {
        if (!flashSupported || closed) return;
        torchOn = !torchOn;
        if (torchOn) flashMode = FLASH_OFF;
        updatePreviewSettings();
        notifyState();
    }

    void capture(Consumer<byte[]> onJpeg, Consumer<String> onError) {
        if (closed || device == null || session == null || reader == null) {
            if (onError != null) ui.post(() -> onError.accept(L10n.t(context, "Камера ещё запускается", "Camera is still starting")));
            return;
        }
        if (!capturing.compareAndSet(false, true)) return;
        Handler h = bg;
        if (h == null) {
            capturing.set(false);
            return;
        }
        h.post(() -> {
            if (closed || device == null || session == null) {
                capturing.set(false);
                return;
            }
            pendingPhoto = onJpeg;
            pendingError = onError;
            boolean needPrecapture = flashSupported && !torchOn && (flashMode == FLASH_ON || flashMode == FLASH_AUTO);
            if (needPrecapture && previewReq != null) {
                try {
                    pendingPrecapture = true;
                    CaptureRequest.Builder pre = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                    SurfaceTexture st = preview.getSurfaceTexture();
                    if (st != null) pre.addTarget(new Surface(st));
                    applyControlModes(pre, false);
                    pre.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER,
                            CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_START);
                    session.capture(pre.build(), captureCallback, h);
                    precaptureTimeout = () -> {
                        if (pendingPrecapture) {
                            pendingPrecapture = false;
                            fireStillCapture();
                        }
                    };
                    h.postDelayed(precaptureTimeout, 900);
                    return;
                } catch (Exception ignored) {
                    pendingPrecapture = false;
                }
            }
            fireStillCapture();
        });
    }

    void close() {
        if (closed) return;
        closed = true;
        capturing.set(false);
        pendingPrecapture = false;
        preview.setSurfaceTextureListener(null);
        closeCameraSync();
        stopBg();
    }

    private void reopen() {
        Handler h = bg;
        if (h == null) { openCamera(); return; }
        h.post(() -> {
            closeCameraSync();
            ui.post(() -> { if (!closed) openCamera(); });
        });
    }

    private void startBg() {
        if (bgThread != null) return;
        bgThread = new HandlerThread("Umarell-camera");
        bgThread.start();
        bg = new Handler(bgThread.getLooper());
    }

    private void stopBg() {
        HandlerThread t = bgThread;
        bgThread = null;
        bg = null;
        if (t != null) {
            t.quitSafely();
            try { t.join(500); } catch (InterruptedException ignored) {}
        }
    }

    private void closeCameraSync() {
        try {
            if (session != null) {
                try { session.stopRepeating(); } catch (Exception ignored) {}
                session.close();
            }
        } catch (Exception ignored) {}
        session = null;
        try { if (device != null) device.close(); } catch (Exception ignored) {}
        device = null;
        try { if (reader != null) reader.close(); } catch (Exception ignored) {}
        reader = null;
        previewReq = null;
    }

    @SuppressLint("MissingPermission")
    private void openCamera() {
        if (closed || manager == null) return;
        String id = front ? frontId : backId;
        if (id == null) id = backId != null ? backId : frontId;
        if (id == null) {
            fail(L10n.t(context, "Камера не найдена", "Camera not found"));
            return;
        }
        currentId = id;
        try {
            CameraCharacteristics ch = manager.getCameraCharacteristics(id);
            Boolean flash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            flashSupported = flash != null && flash;
            if (!flashSupported) {
                torchOn = false;
                flashMode = FLASH_OFF;
            }
            Integer orient = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOrientation = orient != null ? orient : 90;
            activeArray = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            Float mz = ch.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
            maxZoom = (activeArray != null && mz != null && mz > 1.05f) ? Math.min(mz, 6f) : 1f;
            zoom = 1f;
            afMode = chooseAfMode(ch);
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map != null) {
                captureSize = chooseCaptureSize(map.getOutputSizes(ImageFormat.JPEG));
                previewSize = choosePreviewSize(map.getOutputSizes(SurfaceTexture.class), captureSize);
            }
            notifyState();
            applyTransform(preview.getWidth(), preview.getHeight());
            Handler h = bg;
            if (h == null) return;
            reader = ImageReader.newInstance(captureSize.getWidth(), captureSize.getHeight(), ImageFormat.JPEG, 2);
            reader.setOnImageAvailableListener(this::onImageReady, h);
            manager.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice cam) {
                    if (closed) { cam.close(); return; }
                    device = cam;
                    createSession();
                }
                @Override public void onDisconnected(CameraDevice cam) {
                    cam.close();
                    if (device == cam) device = null;
                }
                @Override public void onError(CameraDevice cam, int error) {
                    cam.close();
                    if (device == cam) device = null;
                    fail(L10n.t(context, "Не удалось открыть камеру (" + error + ")", "Failed to open camera (" + error + ")"));
                }
            }, h);
        } catch (SecurityException se) {
            fail(L10n.t(context, "Нет разрешения на камеру", "Camera permission denied"));
        } catch (Exception e) {
            fail(L10n.t(context, "Ошибка камеры: ", "Camera error: ") + e.getMessage());
        }
    }

    private void createSession() {
        if (closed || device == null || reader == null) return;
        SurfaceTexture st = preview.getSurfaceTexture();
        if (st == null) return;
        st.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
        Surface previewSurface = new Surface(st);
        Surface jpegSurface = reader.getSurface();
        try {
            previewReq = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            previewReq.addTarget(previewSurface);
            applyControlModes(previewReq, false);
            device.createCaptureSession(Arrays.asList(previewSurface, jpegSurface), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    if (closed || device == null) { s.close(); return; }
                    session = s;
                    updatePreviewSettings();
                    ui.post(() -> applyTransform(preview.getWidth(), preview.getHeight()));
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) {
                    fail(L10n.t(context, "Не удалось запустить предпросмотр камеры", "Failed to start camera preview"));
                }
            }, bg);
        } catch (Exception e) {
            fail(L10n.t(context, "Ошибка запуска камеры", "Camera startup failed"));
        }
    }

    private void updatePreviewSettings() {
        Handler h = bg;
        if (closed || session == null || previewReq == null || h == null) return;
        h.removeCallbacks(applyPreviewTask);
        h.post(applyPreviewTask);
    }

    private void applyPreviewNow() {
        Handler h = bg;
        if (closed || session == null || previewReq == null || h == null) return;
        try {
            applyControlModes(previewReq, false);
            session.setRepeatingRequest(previewReq.build(), captureCallback, h);
        } catch (Exception ignored) {}
    }

    private void applyControlModes(CaptureRequest.Builder b, boolean stillCapture) {
        b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
        b.set(CaptureRequest.CONTROL_AF_MODE, afMode);
        if (activeArray != null && maxZoom > 1.05f) {
            b.set(CaptureRequest.SCALER_CROP_REGION, computeCropRegion(activeArray, zoom));
        }
        if (flashSupported && torchOn) {
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
            b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH);
        } else if (flashSupported && flashMode == FLASH_ON) {
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH);
            b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF);
        } else if (flashSupported && flashMode == FLASH_AUTO) {
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH);
            b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF);
        } else {
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
            b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF);
        }
        if (stillCapture) {
            b.set(CaptureRequest.JPEG_QUALITY, (byte) 90);
            b.set(CaptureRequest.JPEG_ORIENTATION, computeJpegOrientation());
        }
    }

    private void fireStillCapture() {
        Handler h = bg;
        if (h != null && precaptureTimeout != null) {
            h.removeCallbacks(precaptureTimeout);
            precaptureTimeout = null;
        }
        if (closed || device == null || session == null || reader == null) {
            finishCaptureError(L10n.t(context, "Камера закрыта", "Camera closed"));
            return;
        }
        try {
            CaptureRequest.Builder req = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            req.addTarget(reader.getSurface());
            applyControlModes(req, true);
            session.capture(req.build(), new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest r, TotalCaptureResult res) {
                    updatePreviewSettings();
                }
                @Override public void onCaptureFailed(CameraCaptureSession s, CaptureRequest r, CaptureFailure f) {
                    finishCaptureError(L10n.t(context, "Не удалось сделать снимок", "Failed to take photo"));
                    updatePreviewSettings();
                }
            }, h);
        } catch (Exception e) {
            finishCaptureError(L10n.t(context, "Не удалось сделать снимок", "Failed to take photo"));
        }
    }

    private final CameraCaptureSession.CaptureCallback captureCallback = new CameraCaptureSession.CaptureCallback() {
        @Override public void onCaptureProgressed(CameraCaptureSession s, CaptureRequest r, CaptureResult res) { checkPrecapture(res); }
        @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest r, TotalCaptureResult res) { checkPrecapture(res); }
        private void checkPrecapture(CaptureResult res) {
            if (!pendingPrecapture) return;
            Integer ae = res.get(CaptureResult.CONTROL_AE_STATE);
            if (ae == null || ae == CaptureResult.CONTROL_AE_STATE_CONVERGED
                    || ae == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED
                    || ae == CaptureResult.CONTROL_AE_STATE_LOCKED) {
                pendingPrecapture = false;
                fireStillCapture();
            }
        }
    };

    private void onImageReady(ImageReader ir) {
        byte[] bytes = null;
        try (Image img = ir.acquireLatestImage()) {
            if (img != null && img.getPlanes().length > 0) {
                ByteBuffer buf = img.getPlanes()[0].getBuffer();
                bytes = new byte[buf.remaining()];
                buf.get(bytes);
            }
        } catch (Exception ignored) {}
        Consumer<byte[]> ok = pendingPhoto;
        Consumer<String> err = pendingError;
        pendingPhoto = null;
        pendingError = null;
        capturing.set(false);
        if (bytes != null && bytes.length > 0) {
            byte[] out = bytes;
            if (ok != null) ui.post(() -> ok.accept(out));
        } else {
            if (err != null) ui.post(() -> err.accept(L10n.t(context, "Пустой снимок", "Empty photo")));
        }
    }

    private void finishCaptureError(String msg) {
        Consumer<String> err = pendingError;
        pendingPhoto = null;
        pendingError = null;
        capturing.set(false);
        if (err != null) ui.post(() -> err.accept(msg));
    }

    private int displayRotation() {
        Display d = preview.getDisplay();
        return d != null ? d.getRotation() : Surface.ROTATION_0;
    }

    private int computeJpegOrientation() {
        int rot = displayRotation();
        int deg = rot == Surface.ROTATION_90 ? 90 : rot == Surface.ROTATION_180 ? 180 : rot == Surface.ROTATION_270 ? 270 : 0;
        return front ? (sensorOrientation + deg) % 360 : (sensorOrientation - deg + 360) % 360;
    }

    private void applyTransform(int viewW, int viewH) {
        if (viewW <= 0 || viewH <= 0 || previewSize == null) return;
        int rot = displayRotation();
        Matrix m = new Matrix();
        RectF viewRect = new RectF(0, 0, viewW, viewH);
        float cx = viewRect.centerX(), cy = viewRect.centerY();
        int pw = previewSize.getWidth(), ph = previewSize.getHeight();
        if (rot == Surface.ROTATION_90 || rot == Surface.ROTATION_270) {
            RectF bufRect = new RectF(0, 0, ph, pw);
            bufRect.offset(cx - bufRect.centerX(), cy - bufRect.centerY());
            m.setRectToRect(viewRect, bufRect, Matrix.ScaleToFit.FILL);
            float scale = Math.max((float) viewH / ph, (float) viewW / pw);
            m.postScale(scale, scale, cx, cy);
            m.postRotate(90 * (rot - 2), cx, cy);
        } else {
            if (rot == Surface.ROTATION_180) m.postRotate(180, cx, cy);
            boolean swapped = sensorOrientation == 90 || sensorOrientation == 270;
            float natW = swapped ? ph : pw;
            float natH = swapped ? pw : ph;
            float viewAspect = (float) viewW / viewH;
            float imgAspect = natW / natH;
            float sx = 1f, sy = 1f;
            if (viewAspect > imgAspect) sy = viewAspect / imgAspect;
            else sx = imgAspect / viewAspect;
            m.postScale(sx, sy, cx, cy);
        }
        preview.setTransform(m);
    }

    private static int chooseAfMode(CameraCharacteristics ch) {
        int[] modes = ch.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        if (modes != null) {
            for (int m : modes) if (m == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) return m;
            for (int m : modes) if (m == CaptureRequest.CONTROL_AF_MODE_AUTO) return m;
        }
        return CaptureRequest.CONTROL_AF_MODE_OFF;
    }

    private static Size chooseCaptureSize(Size[] sizes) {
        if (sizes == null || sizes.length == 0) return new Size(1920, 1080);
        Size best = null;
        long bestArea = 0;
        for (Size s : sizes) {
            int maxDim = Math.max(s.getWidth(), s.getHeight());
            long area = (long) s.getWidth() * s.getHeight();
            if (maxDim <= 2560 && area > bestArea) {
                best = s;
                bestArea = area;
            }
        }
        if (best != null) return best;
        Arrays.sort(sizes, Comparator.comparingLong(s -> (long) s.getWidth() * s.getHeight()));
        return sizes[0];
    }

    private static Size choosePreviewSize(Size[] sizes, Size target) {
        if (sizes == null || sizes.length == 0) return new Size(1280, 720);
        double targetRatio = (double) target.getWidth() / target.getHeight();
        Size best = null;
        double bestScore = Double.MAX_VALUE;
        for (Size s : sizes) {
            int maxDim = Math.max(s.getWidth(), s.getHeight());
            int minDim = Math.min(s.getWidth(), s.getHeight());
            if (maxDim > 1920 || minDim < 480) continue;
            double ratioDiff = Math.abs((double) s.getWidth() / s.getHeight() - targetRatio);
            double sizePenalty = Math.abs(maxDim - 1280) / 4000.0;
            double score = ratioDiff * 10.0 + sizePenalty;
            if (score < bestScore) {
                bestScore = score;
                best = s;
            }
        }
        return best != null ? best : sizes[0];
    }

    private void notifyState() {
        Runnable r = stateChanged;
        if (r != null) ui.post(r);
    }

    private void fail(String msg) {
        Consumer<String> eh = errorHandler;
        if (eh != null) ui.post(() -> eh.accept(msg));
    }
}
