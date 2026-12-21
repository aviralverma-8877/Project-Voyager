package org.voyager.radio;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import java.security.GeneralSecurityException;

final class PairDialog {
    private final MainActivity app;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private AlertDialog dialog;
    private PairCamera camera;
    private Pairing active, responder;
    private TextView status;
    private FrameLayout preview;
    private long deadline;

    PairDialog(MainActivity app) { this.app = app; }

    void start(boolean host) {
        cancel();
        LinearLayout layout = new LinearLayout(app);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(20 * app.getResources().getDisplayMetrics().density);
        layout.setPadding(pad,pad,pad,pad);
        status = new TextView(app);
        status.setTextSize(16);
        status.setText(host ? "On the other phone, choose + then Scan private QR. Only show this code to your chat partner."
                            : "Center the Voyager QR code in the camera view.");
        layout.addView(status);
        preview = new FrameLayout(app);
        int size = Math.min(app.getResources().getDisplayMetrics().heightPixels / 2,
                app.getResources().getDisplayMetrics().widthPixels - 5*pad);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1,size);
        params.topMargin = pad;
        layout.addView(preview,params);
        dialog = new AlertDialog.Builder(app).setTitle(host ? "Start private chat" : "Scan private QR")
                .setView(layout).setNegativeButton("Cancel",(d,i) -> cancel())
                .setOnCancelListener(d -> cancel()).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        if (host) {
            active = Pairing.start();
            try {
                BitMatrix matrix = PairQr.encode(active);
                int n = matrix.getWidth();
                int[] pixels = new int[n*n];
                for (int y=0; y<n; y++) for (int x=0; x<n; x++)
                    pixels[y*n+x] = matrix.get(x,y) ? 0xff000000 : 0xffffffff;
                ImageView qr = new ImageView(app);
                qr.setContentDescription("Private pairing QR code");
                qr.setImageBitmap(Bitmap.createBitmap(pixels,n,n,Bitmap.Config.ARGB_8888));
                preview.addView(qr);
            } catch (WriterException error) { fail("Could not create QR code."); return; }
        } else {
            TextureView texture = new TextureView(app);
            camera = new PairCamera(texture, found -> {
                if (found == null) { fail("Cannot access the rear camera."); return; }
                active = found;
                waiting();
                retry();
            });
            preview.addView(texture);
        }
        deadline = SystemClock.elapsedRealtime() + 120000;
        timer.postDelayed(timeout,120000);
    }

    private final Runnable timeout = () -> fail("Pairing timed out. Check both radios and start again.");

    private void waiting() {
        if (preview.getVisibility() == View.GONE) return;
        if (camera != null) { camera.close(); camera = null; }
        preview.removeAllViews();
        preview.setVisibility(View.GONE);
        status.setText("Confirming over LoRa... Keep both phones connected.");
        deadline = SystemClock.elapsedRealtime() + 45000;
        timer.removeCallbacks(timeout);
        timer.postDelayed(timeout,45000);
    }

    private final Runnable retransmit = this::retry;

    private void retry() {
        if (active == null || expired()) return;
        try {
            app.pairFrame(active.group(),active.retry());
            timer.postDelayed(retransmit,5000);
        } catch (GeneralSecurityException error) { fail("Could not encrypt pairing request."); }
    }

    private boolean expired() {
        if (SystemClock.elapsedRealtime() < deadline) return false;
        timeout.run();
        return true;
    }

    void receive(String group, String packet) {
        try {
            // If the last response was lost, answer fresh confirmations for a short grace period.
            if (responder != null && responder.group().equals(group)) {
                String reply = responder.receive(group,packet);
                if (reply != null) app.pairFrame(group,reply);
                return;
            }
            if (active == null || !active.group().equals(group) || expired()) return;
            String response = active.receive(group,packet);
            if (response != null) {
                waiting();
                app.pairFrame(group,response);
            }
            PrivateChat chat = active.result();
            if (chat != null) {
                if (active.host) {
                    Pairing finished = active;
                    responder = finished;
                    timer.postDelayed(() -> { if (responder == finished) responder = null; },60000);
                }
                cancel();
                app.openPrivate(chat);
            }
        } catch (GeneralSecurityException error) { fail("Pairing failed. Please start again."); }
    }

    private void fail(String message) {
        cancel();
        app.note(message);
    }

    void cancel() {
        active = null;
        timer.removeCallbacks(retransmit);
        timer.removeCallbacks(timeout);
        if (camera != null) { camera.close(); camera = null; }
        if (dialog != null) { dialog.dismiss(); dialog = null; }
        preview = null;
        status = null;
    }

    void disconnect() {
        cancel();
        responder = null;
        timer.removeCallbacksAndMessages(null);
    }
}
