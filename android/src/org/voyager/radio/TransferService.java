package org.voyager.radio;

import android.app.*;
import android.content.*;
import android.os.*;
import android.widget.Toast;

// The RFCOMM reader and transfer timer share this process. Keep it active
// only between a user-initiated send/accept and the transfer's terminal event.
public final class TransferService extends Service {
    private static final String CHANNEL = "radio_transfers";
    private static final int NOTIFICATION = 42;
    // Main thread only. A cached or empty file may finish before onStartCommand.
    private static boolean requested, started;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock cpu;

    static void setActive(Context context, boolean running) {
        if (requested == running) return;
        requested = running;
        Intent service = new Intent(context,TransferService.class);
        if (!running) {
            // A pending foreground start must call startForeground before stopping.
            if (started) {
                started = false;
                context.stopService(service);
            }
            return;
        }
        try {
            context.startForegroundService(service);
        } catch (IllegalStateException | SecurityException denied) {
            requested = false;
            warn(context);
        }
    }

    private static void warn(Context context) {
        Toast.makeText(context,"Background transfer unavailable. Keep Voyager open and the screen on.",
                Toast.LENGTH_LONG).show();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                "LoRa transfers",NotificationManager.IMPORTANCE_LOW));
        Intent open = new Intent(this,MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this,CHANNEL)
                .setSmallIcon(R.drawable.ic_transfer)
                .setContentTitle("Voyager transfer active")
                .setContentText("Tap to view progress or cancel.")
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(tap).build();
        try {
            startForeground(NOTIFICATION,notification);
            if (!requested) {
                stopSelf(startId);
                return START_NOT_STICKY;
            }
            started = true;
            if (cpu == null) {
                cpu = getSystemService(PowerManager.class).newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK,"Voyager:LoRaTransfer");
                cpu.setReferenceCounted(false);
                renew();
            }
        } catch (SecurityException | IllegalStateException denied) {
            requested = false;
            warn(this);
            stopSelf(startId);
        }
        return START_NOT_STICKY;
    }

    private void renew() {
        if (!requested) return;
        // Long files can take hours. Bound each lease if the main loop stalls.
        cpu.acquire(180_000L);
        timer.postDelayed(this::renew,60_000L);
    }

    @Override public void onDestroy() {
        started = false;
        timer.removeCallbacksAndMessages(null);
        if (cpu != null && cpu.isHeld()) cpu.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
