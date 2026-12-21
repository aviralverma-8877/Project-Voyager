package org.voyager.radio;

import android.media.*;
import android.os.*;
import androidx.car.app.CarContext;
import androidx.car.app.media.CarAudioRecord;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.function.Consumer;

final class CarRecorder {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CarContext context;
    private final Consumer<byte[]> done;
    private final AudioManager audio;
    private final AudioFocusRequest focus;
    private CarAudioRecord mic;
    private volatile boolean stopped, cancelled;
    private boolean delivered;

    CarRecorder(CarContext context, Consumer<byte[]> done) {
        this.context = context;
        this.done = done;
        audio = context.getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(new AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).build())
            .setOnAudioFocusChangeListener(change -> { if (change < 0) finish(null); },main).build();
    }

    void start() {
        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) { finish(null); return; }
        try {
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                finish(null);
                return;
            }
            mic = CarAudioRecord.create(context);
            mic.startRecording();
            final CarAudioRecord input = mic;
            main.postDelayed(this::stop,10000);
            main.postDelayed(() -> finish(null),15000);
            new Thread(() -> capture(input),"Car voice note").start();
        } catch (RuntimeException unavailable) { finish(null); }
    }

    void stop() {
        if (stopped) return;
        stopped = true;
        try { if (mic != null) mic.stopRecording(); }
        catch (RuntimeException ignored) { /* host closed the stream */ }
        mic = null;
        audio.abandonAudioFocusRequest(focus);
    }

    void cancel() { cancelled = true; finish(null); }

    private void finish(byte[] result) {
        if (delivered) return;
        delivered = true;
        main.removeCallbacksAndMessages(null);
        stop();
        if (!cancelled) done.accept(result);
    }

    private void capture(CarAudioRecord input) {
        byte[] pcm = new byte[CarAudio.LIMIT];
        int count = 0;
        try {
            while (!stopped && count < pcm.length) {
                int n = input.read(pcm,count,Math.min(CarAudioRecord.AUDIO_CONTENT_BUFFER_SIZE,pcm.length-count));
                if (n <= 0) {
                    if (!stopped) count = 0;
                    break;
                }
                count += n;
            }
        } catch (RuntimeException closed) { if (!stopped) count = 0; }
        main.post(this::stop);
        byte[] encoded = null;
        if (!cancelled && count >= 16000) {
            try { encoded = encode(CarAudio.narrowband(pcm,count)); }
            catch (IOException | RuntimeException unsupported) { /* report failure on main thread */ }
        }
        byte[] result = encoded;
        main.post(() -> finish(result));
    }

    private byte[] encode(byte[] samples) throws IOException {
        MediaCodec codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AMR_NB);
        try {
            MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AMR_NB,8000,1);
            format.setInteger(MediaFormat.KEY_BIT_RATE,5150);
            codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(new byte[]{'#','!','A','M','R',10});
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int offset = 0;
            long deadline = SystemClock.elapsedRealtime()+4500;
            while (!cancelled && SystemClock.elapsedRealtime() < deadline) {
                int index = offset > samples.length ? -1 : codec.dequeueInputBuffer(1000);
                if (index >= 0) {
                    int n = Math.min(CarAudio.FRAME,samples.length-offset);
                    codec.getInputBuffer(index).put(samples,offset,n);
                    codec.queueInputBuffer(index,0,n,offset*1000000L/16000,
                        n == 0 ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                    offset += CarAudio.FRAME;
                }
                int i = codec.dequeueOutputBuffer(info,1000);
                if (i < 0) continue;
                if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    ByteBuffer data = codec.getOutputBuffer(i);
                    byte[] frame = new byte[info.size];
                    data.get(frame);
                    out.write(frame);
                }
                codec.releaseOutputBuffer(i,false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0)
                    return out.size() > 6 ? out.toByteArray() : null;
            }
            return null;
        } finally { codec.release(); }
    }
}
