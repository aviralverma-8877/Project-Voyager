package org.voyager.radio;

import android.app.AlertDialog;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.*;
import android.widget.TextView;
import java.io.*;
import java.nio.file.Files;

// Short, foreground-only recordings. Keep recordings bound to the original audience.
final class VoiceNotes {
    static final int PERMISSION = 3;
    private static final String MIC = "android.permission.RECORD_AUDIO";
    private static final int SECONDS = 30;
    private final MainActivity app;
    private final Sharing sharing;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private MediaRecorder recorder;
    private AlertDialog recording;
    private File clip;
    private ChatBook.Room audience;
    private long started;
    private MediaPlayer player;
    private TextView playing;
    private CharSequence previous;

    VoiceNotes(MainActivity app, Sharing sharing) {
        this.app = app;
        this.sharing = sharing;
    }

    boolean available() { return clip != null && recorder == null && clip.exists() && audience == app.privateRoom(); }

    void record() {
        if (!sharing.canSend() || !app.inChat() || recorder != null) return;
        if (app.checkSelfPermission(MIC) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            app.requestPermissions(new String[]{MIC},PERMISSION);
            return;
        }
        stopPlayback();
        discard();
        try {
            audience = app.privateRoom();
            clip = File.createTempFile("voice-", ".amr", app.getCacheDir());
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.AMR_NB);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB);
            recorder.setAudioChannels(1);
            recorder.setAudioSamplingRate(8000);
            recorder.setAudioEncodingBitRate(5150);
            recorder.setMaxDuration((SECONDS+1)*1000);
            recorder.setOutputFile(clip.getAbsolutePath());
            recorder.setOnErrorListener((r,what,extra) -> {
                if (r == recorder) { finish(false); app.note("Microphone stopped."); }
            });
            recorder.prepare();
            recorder.start();
        } catch (IOException | RuntimeException e) {
            releaseRecorder();
            discard();
            app.note("Cannot record. Check microphone access or choose an audio file.");
            return;
        }
        started = SystemClock.elapsedRealtime();
        recording = new AlertDialog.Builder(app).setTitle("Recording voice note")
            .setMessage("Recording...")
            .setPositiveButton("Stop and review",(d,i) -> finish(true))
            .setNegativeButton("Discard",(d,i) -> finish(false))
            .setOnCancelListener(d -> finish(false)).show();
        update();
    }

    private void update() {
        if (recorder == null) return;
        long elapsed = (SystemClock.elapsedRealtime()-started)/1000;
        if (elapsed >= SECONDS) { finish(true); return; }
        recording.setMessage(elapsed + " / " + SECONDS + " seconds");
        timer.postDelayed(this::update,250);
    }

    private void releaseRecorder() {
        timer.removeCallbacksAndMessages(null);
        if (recorder != null) recorder.release();
        recorder = null;
        if (recording != null) recording.dismiss();
        recording = null;
    }

    private void finish(boolean keep) {
        if (recorder == null) return;
        try { recorder.stop(); }
        catch (RuntimeException e) {
            if (keep) app.note("Recording was too short. Try again.");
            keep = false;
        } finally { releaseRecorder(); }
        if (keep && clip.length() > 6) review();
        else discard();
    }

    void review() {
        if (!available()) { app.note("Recording no longer available."); return; }
        AlertDialog dialog = new AlertDialog.Builder(app).setTitle("Voice note")
            .setMessage(clip.length() + " bytes. " + sharing.audienceNotice(audience) + " Transfer may take several minutes.")
            .setNeutralButton("Play",null)
            .setNegativeButton("Discard",(d,i) -> discard())
            .setPositiveButton("Offer",(d,i) -> {
                if (!available() || !sharing.canSend()) return;
                try { sharing.sendAttachment(audience,clip.getName(),Files.readAllBytes(clip.toPath())); }
                catch (IOException e) { app.note("Recording unavailable."); }
            }).setOnDismissListener(d -> stopPlayback()).show();
        TextView preview = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        preview.setOnClickListener(v -> play(Uri.fromFile(clip),preview));
    }

    void play(Uri uri, TextView button) {
        boolean toggle = playing == button;
        stopPlayback();
        if (toggle || recorder != null) return;
        playing = button;
        previous = button.getText();
        button.setText("Stop");
        try {
            player = new MediaPlayer();
            player.setOnCompletionListener(p -> { if (player == p) stopPlayback(); });
            player.setOnErrorListener((p,what,extra) -> {
                if (player == p) playbackError();
                return true;
            });
            player.setOnPreparedListener(p -> {
                if (player == p) {
                    try { p.start(); } catch (IllegalStateException e) { playbackError(); }
                }
            });
            player.setDataSource(app,uri);
            player.prepareAsync();
        } catch (IOException | RuntimeException e) { playbackError(); }
    }

    private void playbackError() {
        stopPlayback();
        app.note("Cannot play this audio. Check the saved file.");
    }

    void stopPlayback() {
        if (player != null) player.release();
        player = null;
        if (playing != null) playing.setText(previous);
        playing = null;
    }

    void forget(ChatBook.Room room) { if (room == audience) discard(); }

    private void discard() {
        audience = null;
        if (clip != null) clip.delete();
        clip = null;
    }

    void background() { finish(false); stopPlayback(); }
    void close() { background(); discard(); }
}
