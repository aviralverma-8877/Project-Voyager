package org.voyager.radio;

import android.app.*;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.*;
import java.lang.ref.WeakReference;

// The activity owns the Bluetooth socket. Never restore location consent
// after process death, radio disconnection or a new connection.
public final class LiveService extends Service {
    private static WeakReference<LiveShare> current=new WeakReference<>(null);
    static void bind(LiveShare live) { current=new WeakReference<>(live); }

    private String active;

    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        LiveShare live=current.get();
        String id=intent==null ? null : intent.getStringExtra("id");
        if (live==null || live.target==null || !live.id.equals(id)) {
            if (live==null) stopSelf(startId);
            return START_NOT_STICKY;
        }
        if ("stop".equals(intent.getAction())) { live.stop(true); stopSelf(startId); return START_NOT_STICKY; }
        Notification note=notification(live);
        try {
            if (Build.VERSION.SDK_INT>=29) {
                int type=ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
                if (LiveShare.PHONE.equals(live.source)) type|=ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
                startForeground(44,note,type);
            } else startForeground(44,note);
            active=id;
            live.ready(this);
        } catch (SecurityException | IllegalStateException denied) {
            live.failed();
            stopSelf(startId);
        }
        return START_NOT_STICKY;
    }

    static Notification notification(LiveShare live) {
        MainActivity app=live.app;
        String id=live.id;
        String channel="live_location";
        app.getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(channel,"Live location",NotificationManager.IMPORTANCE_LOW));
        Intent stop=new Intent(app,LiveService.class).setAction("stop").putExtra("id",id);
        PendingIntent cancel=PendingIntent.getService(app,id.hashCode(),stop,PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(app,channel).setSmallIcon(R.drawable.ic_transfer)
            .setContentTitle("Live location · "+live.target.title())
            .setContentText(live.source+" · Up to "+live.minutes()+" min")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOngoing(true)
            .addAction(new Notification.Action.Builder(null,"Stop sharing",cancel).build()).build();
    }

    @Override public void onDestroy() {
        LiveShare live=current.get();
        if (live!=null && live.id.equals(active)) live.stop(false);
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
