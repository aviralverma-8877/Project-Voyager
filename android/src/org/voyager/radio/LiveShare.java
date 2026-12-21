package org.voyager.radio;

import android.app.*;
import android.content.*;
import android.location.*;
import android.os.*;
import android.view.View;
import android.widget.TextView;
import java.util.*;
import java.security.GeneralSecurityException;

final class LiveShare implements LocationListener {
    static final int PERMISSION = 47;
    static final String PHONE = "Phone GPS", BOARD = "Device GPS";
    final MainActivity app;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final LocationManager gps;
    private final TextView banner;
    ChatBook.Room target;
    String source, id;
    private long until, nextSend, nextQuery, lastStamp;
    private LiveTrack.Point fix;
    private boolean running, carStarted;
    private LiveService service;
    boolean carReady, carGps;
    private PowerManager.WakeLock wake;
    private AlertDialog viewer;
    private ChatBook.Room viewed;
    private TextView details;
    private ConvoyView plot;

    LiveShare(MainActivity app,TextView banner) {
        this.app=app;
        this.banner=banner;
        gps=app.getSystemService(LocationManager.class);
        banner.setOnClickListener(v -> {
            ChatBook.Room room = target;
            if (room == null) for (ChatBook.Room r : app.carRooms())
                if (!r.track.peers(now()).isEmpty()) { room=r; break; }
            if (room != null) show(room);
        });
    }

    static long now() { return SystemClock.elapsedRealtime(); }
    long minutes() { return Math.max(0,(until-now()+59999)/60000); }
    LiveTrack.Point local() { return fix != null && fix.expires>now() ? fix : null; }
    String status() {
        return source + " · " + minutes() + " min left · " +
            (local() == null ? "Waiting for fix" : "Sharing");
    }
    static String audience(ChatBook.Room room) {
        return room.secret == null ? room.title()+" · Public. All nearby radios can read your location."
            : room.title()+" · Encrypted for this private chat.";
    }

    void show(ChatBook.Room room) {
        if (viewer != null) viewer.dismiss();
        viewed=room;
        details=new TextView(app);
        int pad=(int)(20*app.getResources().getDisplayMetrics().density);
        details.setPadding(pad,pad,pad,pad);
        details.setTextSize(16);
        details.setTextIsSelectable(true);
        android.widget.ScrollView scroll=new android.widget.ScrollView(app);
        android.widget.LinearLayout column=new android.widget.LinearLayout(app);
        column.setOrientation(android.widget.LinearLayout.VERTICAL);
        plot=new ConvoyView(app);
        column.addView(plot,-1,pad*11);
        column.addView(details);
        scroll.addView(column);
        AlertDialog.Builder b=new AlertDialog.Builder(app).setTitle("Live location · "+room.title())
            .setView(scroll).setNegativeButton("Close",null);
        if (target == null) b.setPositiveButton("Share live",(d,i) -> choose(room));
        else b.setPositiveButton("Stop sharing",(d,i) -> stop(true));
        b.setNeutralButton("Open map",(d,i) -> {
            List<LiveTrack.Point> points=new ArrayList<>(room.track.peers(now()).values());
            if (target == room && local()!=null) points.add(local());
            if (points.isEmpty()) { app.note("No recent fix."); return; }
            String[] labels=new String[points.size()];
            for (int j=0;j<labels.length;j++) labels[j]=(points.get(j)==fix?"You · ":"Peer · ")+points.get(j).coords();
            new AlertDialog.Builder(app).setTitle("Open in maps").setItems(labels,(dialog,j) -> {
                String coords=points.get(j).coords().replace(" ","");
                try { app.startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("geo:"+coords+"?q="+coords))); }
                catch (ActivityNotFoundException e) { app.note("Install a maps app to view this point."); }
            }).show();
        });
        viewer=b.create();
        viewer.setOnDismissListener(d -> { if (viewer==d) { viewer=null; viewed=null; details=null; plot=null; } });
        viewer.show();
        update();
    }

    private void choose(ChatBook.Room room) {
        new AlertDialog.Builder(app).setTitle("GPS source").setItems(new String[]{PHONE,BOARD},(d,index) -> {
            String selected=index==0?PHONE:BOARD;
            if (index==0 && !precise()) {
                app.requestPermissions(new String[]{android.Manifest.permission.ACCESS_COARSE_LOCATION,
                    android.Manifest.permission.ACCESS_FINE_LOCATION},PERMISSION);
                return;
            }
            int[] options={15,60,480};
            new AlertDialog.Builder(app).setTitle("Share live location for")
                .setItems(new String[]{"15 minutes","1 hour","8 hours"},(list,i) ->
                    new AlertDialog.Builder(app).setTitle("Share using "+selected+"?")
                        .setMessage(audience(room)+"\nEvery 20 seconds for "+options[i]+" minutes, including when locked.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Share",(confirm,j) ->
                            start(room,selected,options[i],false)).show()).show();
        }).show();
    }

    boolean precise() {
        return app.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
            == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    void notice(String text) { app.note(text); VoyagerCarService.feedback(text); }

    boolean start(ChatBook.Room room,String selected,int minutes,boolean car) {
        if (target!=null || !app.connected() || app.room(room.name)!=room) {
            notice("Connect the radio and stop any previous share first."); return false;
        }
        if (PHONE.equals(selected) && (!precise() || !gps.isProviderEnabled(LocationManager.GPS_PROVIDER))) {
            notice("While parked, enable precise GPS and start sharing on the phone."); return false;
        }
        if (car && (!carReady || PHONE.equals(selected) && !carGps)) {
            notice("While parked, enable Android Auto with phone GPS in Voyager."); return false;
        }
        target=room;
        source=selected;
        carStarted=car;
        id=UUID.randomUUID().toString().replace("-","").substring(0,12);
        until=now()+minutes*60000L;
        nextSend=nextQuery=lastStamp=0;
        LiveService.bind(this);
        try {
            if (car) {
                // Reuse the connected-device service started from the visible phone.
                NotificationManager manager=app.getSystemService(NotificationManager.class);
                if (manager.areNotificationsEnabled()) manager.notify(45,LiveService.notification(this));
                ready(null);
                return running;
            }
            app.startForegroundService(new Intent(app,LiveService.class).putExtra("id",id));
        } catch (SecurityException | IllegalStateException denied) {
            failed(); return false;
        }
        update();
        return true;
    }

    void ready(LiveService owner) {
        service=owner;
        running=true;
        wake=app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Voyager:Live");
        wake.acquire(minutes()*60000L+10000);
        if (PHONE.equals(source)) {
            if (!precise()) { failed(); return; }
            try { gps.requestLocationUpdates(LocationManager.GPS_PROVIDER,3000,0,this); }
            catch (SecurityException | IllegalArgumentException unavailable) { failed(); return; }
        }
        update();
    }

    void failed() {
        stop(false);
        notice("Live location unavailable. Start from the phone while parked.");
    }
    void carOff() { carReady=carGps=false; if (carStarted) stop(true); }
    void stop(boolean notify) {
        if (target==null) return;
        if (notify && lastStamp!=0 && app.connected()) transmit(null);
        running=false;
        if (wake!=null && wake.isHeld()) wake.release();
        wake=null;
        if (carStarted) app.getSystemService(NotificationManager.class).cancel(45);
        carStarted=false;
        if (PHONE.equals(source)) gps.removeUpdates(this);
        target=null;
        fix=null;
        LiveService.bind(null);
        if (service!=null) service.stopSelf();
        service=null;
        if (viewer!=null) viewer.dismiss();
        update();
    }
    void disconnect() {
        stop(false);
        if (viewer!=null) viewer.dismiss();
        viewer=null; viewed=null; details=null; plot=null;
        for (ChatBook.Room r : app.carRooms()) r.track=new LiveTrack();
        timer.removeCallbacksAndMessages(null);
        banner.setVisibility(View.GONE);
    }

    @Override public void onLocationChanged(Location l) {
        if (!running || !PHONE.equals(source)) return;
        long age=now()-l.getElapsedRealtimeNanos()/1000000L;
        if (age<0 || age>15000 || !Double.isFinite(l.getLatitude()) || !Double.isFinite(l.getLongitude())) return;
        point((int)Math.round(l.getLatitude()*1e6),(int)Math.round(l.getLongitude()*1e6),now()-age);
    }
    @Override public void onStatusChanged(String p,int s,Bundle b) {}
    @Override public void onProviderEnabled(String p) {}
    @Override public void onProviderDisabled(String p) { fix=null; update(); }
    void board(boolean valid,int lat,int lon) {
        if (!running || !BOARD.equals(source)) return;
        if (valid) point(lat,lon,now());
        else { fix=null; update(); }
    }
    private void point(int lat,int lon,long time) {
        try { fix=new LiveTrack.Point(lat,lon,time,time+15000); }
        catch (IllegalArgumentException invalid) { fix=null; }
        update();
    }
    private void transmit(LiveTrack.Point p) {
        long stamp=Math.max(System.currentTimeMillis(),lastStamp+1);
        try {
            app.fileFrame(LiveTrack.frame(target,id,stamp,until-now(),p));
            lastStamp=stamp;
        } catch (GeneralSecurityException error) { notice("Location encryption failed. Nothing sent."); }
    }

    void receive(String frame) {
        int sep=frame.indexOf(':',2);
        if (sep<2 || sep>18) return;
        ChatBook.Room room=app.room(frame.substring(2,sep));
        if (room!=null && room.track.receive(room,frame,System.currentTimeMillis(),now())) update();
    }
    static float distance(LiveTrack.Point a,LiveTrack.Point b) {
        float[] result=new float[1];
        Location.distanceBetween(a.latitude(),a.longitude(),b.latitude(),b.longitude(),result);
        return result[0];
    }

    private void update() {
        timer.removeCallbacksAndMessages(null);
        long t=now();
        if (target!=null && t>=until) { stop(true); return; }
        if (running && PHONE.equals(source) && !precise()) { failed(); return; }
        if (running && BOARD.equals(source) && t>=nextQuery) {
            nextQuery=t+5000;
            app.queryGps();
        }
        LiveTrack.Point here=local();
        if (running && here!=null && t>=nextSend) {
            nextSend=t+20000;
            transmit(here);
        }
        String label=target==null ? "" : target.title()+" · "+status();
        for (ChatBook.Room r : app.carRooms()) {
            int count=r.track.peers(t).size();
            if (count>0) { label+=(label.isEmpty()?"":"\n")+r.title()+" · "+count+" sharing"; break; }
        }
        banner.setVisibility(label.isEmpty()?View.GONE:View.VISIBLE);
        banner.setText("Live location · "+label);
        if (viewer!=null && viewed!=null) {
            StringBuilder description=new StringBuilder();
            if (target!=null) description.append("You → ").append(target.title()).append("\n").append(status()).append("\n");
            if (target==viewed && here!=null) description.append(here.coords()).append("\n");
            Map<String,LiveTrack.Point> others=viewed.track.peers(t);
            plot.plot(target==viewed ? here : null,others);
            if (others.isEmpty()) description.append("\nNo recent peer location.");
            for (String key : others.keySet()) {
                LiveTrack.Point p=others.get(key);
                description.append("\nCar ").append(key.substring(0,4)).append(" · ").append((t-p.seen)/1000).append("s ago\n")
                    .append(p.coords()).append("\n");
                if (here!=null && target==viewed) description.append(Math.round(distance(here,p))).append(" m away\n");
            }
            details.setText(description);
        }
        VoyagerCarService.refreshMap();
        if (!label.isEmpty()) {
            long delay=5000;
            if (target!=null) delay=Math.min(delay,until-t);
            if (running && here!=null && nextSend>t) delay=Math.min(delay,nextSend-t);
            if (running && BOARD.equals(source)) delay=Math.min(delay,nextQuery-t);
            timer.postDelayed(this::update,delay);
        }
    }
}
