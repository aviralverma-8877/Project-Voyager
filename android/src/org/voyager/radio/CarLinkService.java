package org.voyager.radio;

import android.app.*;
import android.content.*;
import android.os.IBinder;
import android.os.Build;
import android.content.pm.ServiceInfo;

// Keep the user-enabled Bluetooth link eligible for audio focus while the
// phone is backgrounded.
public final class CarLinkService extends Service {
    private MainActivity owner;
    @Override public int onStartCommand(Intent intent, int flags, int id) {
        String channel = "car_link";
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(channel,"Android Auto connection",NotificationManager.IMPORTANCE_LOW));
        Intent open = new Intent(this,MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        Notification notification = new Notification.Builder(this,channel)
            .setSmallIcon(R.drawable.ic_transfer).setOngoing(true)
            .setContentTitle("Voyager · Android Auto enabled")
            .setContentText("Disable in the chat attachment menu or disconnect the radio.")
            .setContentIntent(PendingIntent.getActivity(this,1,open,PendingIntent.FLAG_IMMUTABLE)).build();
        try {
            boolean gps=intent.getBooleanExtra("gps",false);
            if (Build.VERSION.SDK_INT>=29) {
                int type=ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
                if (gps) type|=ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
                startForeground(43,notification,type);
            } else startForeground(43,notification);
            owner=CarMessages.phone();
            if (owner==null) stopSelf(id);
            else {
                owner.live.carReady=true;
                owner.live.carGps=gps;
            }
        } catch (SecurityException | IllegalStateException denied) {
            if (CarMessages.phone() != null) {
                CarMessages.phone().note("Android Auto unavailable. Check Nearby devices permission.");
                CarMessages.disable(CarMessages.phone());
            }
            stopSelf(id);
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        if (owner!=null) owner.live.carOff();
        owner=null;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
