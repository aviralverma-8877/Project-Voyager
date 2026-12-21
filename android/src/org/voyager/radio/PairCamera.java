package org.voyager.radio;

import android.graphics.*;
import android.hardware.Camera;
import android.view.TextureView;
import java.util.concurrent.*;
import java.util.function.Consumer;

// The legacy camera API also works on API 26 devices without CameraX.
@SuppressWarnings("deprecation")
final class PairCamera implements TextureView.SurfaceTextureListener {
    private final TextureView view;
    private final Consumer<Pairing> result;
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private Camera camera;
    private int width, height, orientation;

    PairCamera(TextureView view, Consumer<Pairing> result) {
        this.view = view;
        this.result = result;
        view.setSurfaceTextureListener(this);
    }

    public void onSurfaceTextureAvailable(SurfaceTexture surface, int w, int h) {
        if (decoder.isShutdown()) return;
        try {
            Camera.CameraInfo info = new Camera.CameraInfo();
            int id = 0;
            for (; id < Camera.getNumberOfCameras(); id++) {
                Camera.getCameraInfo(id, info);
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) break;
            }
            if (id == Camera.getNumberOfCameras()) { result.accept(null); return; }
            orientation = info.orientation;
            camera = Camera.open(id);
            Camera.Parameters p = camera.getParameters();
            Camera.Size best = p.getPreviewSize();
            for (Camera.Size size : p.getSupportedPreviewSizes()) {
                if (Math.abs(size.height-720) < Math.abs(best.height-720)) best = size;
            }
            width = best.width;
            height = best.height;
            p.setPreviewSize(width,height);
            p.setPreviewFormat(ImageFormat.NV21);
            if (p.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            camera.setParameters(p);
            onSurfaceTextureSizeChanged(surface,w,h);
            camera.setPreviewTexture(surface);
            camera.startPreview();
            next();
        } catch (java.io.IOException | RuntimeException unavailable) {
            close();
            result.accept(null);
        }
    }

    private void next() {
        if (camera == null) return;
        camera.setOneShotPreviewCallback((bytes, source) -> {
            if (camera != source) return;
            if (bytes == null || bytes.length < width * height) {
                result.accept(null);
                return;
            }
            decoder.execute(() -> {
                Pairing found = PairQr.decode(bytes,width,height);
                view.post(() -> {
                    if (camera != source) return;
                    if (found != null) result.accept(found);
                    else view.postDelayed(this::next,100);
                });
            });
        });
    }

    public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int w, int h) {
        if (camera == null) return;
        int rotation = (orientation - 90 * view.getDisplay().getRotation() + 360) % 360;
        camera.setDisplayOrientation(rotation);
        float ratio = rotation % 180 == 0 ? (float) width/height : (float) height/width;
        Matrix transform = new Matrix();
        float scale = ratio*h/w;
        transform.setScale(Math.max(1f,scale),Math.max(1f,1f/scale),w/2f,h/2f);
        view.setTransform(transform);
    }

    public void onSurfaceTextureUpdated(SurfaceTexture surface) {}
    public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) { release(); return true; }

    private void release() {
        if (camera != null) {
            camera.release();
            camera = null;
        }
    }

    void close() {
        view.setSurfaceTextureListener(null);
        release();
        decoder.shutdownNow();
    }
}
