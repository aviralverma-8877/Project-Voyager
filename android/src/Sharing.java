package org.voyager.radio;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.location.*;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.widget.*;
import java.io.*;

final class Sharing implements Transfer.Host {
    private final MainActivity app;
    private final TextView progress;
    private final Transfer transfer;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final LocationManager locations;
    private LocationListener listener;
    private File saving;
    private AlertDialog prompt;
    private static final int FILE = 41, PHOTO = 42, SAVE = 43;

    Sharing(MainActivity app, TextView progress) {
        this.app = app;
        this.progress = progress;
        transfer = new Transfer(this, app.getCacheDir());
        locations = app.getSystemService(LocationManager.class);
        timer.post(new Runnable() {
            public void run() {
                transfer.tick(now());
                timer.postDelayed(this,1000);
            }
        });
    }
    private long now() { return SystemClock.elapsedRealtime(); }
    void stop() {
        stopLocation();
        timer.removeCallbacksAndMessages(null);
    }
    void disconnected() {
        stopLocation();
        transfer.pause("Disconnected. Reoffer the file to resume.");
    }
    void receive(String frame) { transfer.receive(frame,now()); }
    @Override public void write(String frame) { app.fileFrame(frame); }
    @Override public void status(String text) {
        progress.setVisibility(android.view.View.VISIBLE);
        progress.setText(text);
        if (!transfer.busy() && prompt != null) { prompt.dismiss(); prompt = null; }
    }
    @Override public void offer(String id, String name, int size) {
        status("File offer");
        prompt = new AlertDialog.Builder(app).setTitle("Receive file?")
            .setMessage(name + " (" + size + " bytes)\nSender identity is unverified.")
            .setPositiveButton("Accept",(d,i) -> transfer.answer(id,true,now()))
            .setNegativeButton("Decline",(d,i) -> transfer.answer(id,false,now()))
            .setOnCancelListener(d -> transfer.answer(id,false,now())).show();
    }

    void menu() {
        String[] actions = {"Send file","Compress and send photo","Share location","Choose group",
            "Broadcast SOS", "Cancel transfer"};
        AlertDialog sheet = new AlertDialog.Builder(app).setTitle("Share & SOS")
            .setItems(actions,(d,i) -> action(i)).create();
        sheet.getWindow().setGravity(android.view.Gravity.BOTTOM);
        sheet.show();
    }

    void photo() { action(1); }

    private void action(int i) {
        if (i == 3) { group(); return; }
        if (i == 5) { transfer.cancel(); return; }
        if (!app.connected()) { app.note("Connect a Voyager first."); return; }
        if (i == 4) {
            confirm("Broadcast SOS to all nearby nodes?", "This does not contact emergency services.",
                () -> app.transmit("SOS",true));
        } else if (i == 2) location();
        else if (transfer.busy()) app.note("Finish or cancel the active transfer first.");
        else app.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(i==0 ? "*/*" : "image/*"), i==0 ? FILE : PHOTO);
    }

    void group() {
        EditText input = new EditText(app);
        input.setSingleLine(true);
        input.setHint("Blank for general chat");
        new AlertDialog.Builder(app).setTitle("Group name")
            .setMessage("Use the same name on each phone. Groups filter messages locally. Anyone can read radio traffic.")
            .setView(input).setPositiveButton("Join",(d,i) -> {
                String group = input.getText().toString().trim();
                if (group.matches("[A-Za-z0-9_-]{0,16}")) app.join(group);
                else app.note("Use up to 16 letters, digits, _ or -.");
            }).setNegativeButton("Cancel",null).show();
    }

    private void confirm(String title, String message, Runnable action) {
        new AlertDialog.Builder(app).setTitle(title).setMessage(message)
            .setPositiveButton("Send",(d,i) -> action.run()).setNegativeButton("Cancel",null).show();
    }

    private void stopLocation() {
        if (listener != null) locations.removeUpdates(listener);
        listener = null;
    }
    void location() {
        String fine = "android.permission.ACCESS_FINE_LOCATION";
        String coarse = "android.permission.ACCESS_COARSE_LOCATION";
        if (app.checkSelfPermission(coarse) != 0) {
            app.requestPermissions(new String[]{fine,coarse},2);
            return;
        }
        stopLocation();
        String provider = app.checkSelfPermission(fine)==0 && locations.isProviderEnabled("gps") ? "gps" : "network";
        if (!locations.isProviderEnabled(provider)) {
            app.note("Enable GPS and precise location for offline sharing.");
            return;
        }
        app.note("Waiting for a location fix...");
        listener = new LocationListener() {
            public void onLocationChanged(Location l) {
                if (listener != this) return;
                stopLocation();
                String coords = String.format(java.util.Locale.US,"geo:%.6f,%.6f",l.getLatitude(),l.getLongitude());
                if (!app.inChat()) { app.note("Open a chat to share your location."); return; }
                confirm("Share location in " + app.channel() + "?",coords + "\nNearby radios can read these coordinates.",
                    () -> app.transmit(coords,false));
            }
            public void onStatusChanged(String p,int s,Bundle b) {}
            public void onProviderEnabled(String p) {}
            public void onProviderDisabled(String p) {}
        };
        LocationListener attempt = listener;
        locations.requestLocationUpdates(provider,0,0,listener);
        timer.postDelayed(() -> {
            if (listener == attempt) { stopLocation(); app.note("No location fix. Try outdoors."); }
        },60000);
    }

    private String filename(Uri uri) {
        try (Cursor c = app.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return Transfer.clean(c.getString(0));
        }
        return "file.bin";
    }

    private InputStream open(Uri uri) throws IOException {
        InputStream in = app.getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException();
        return in;
    }

    private byte[] read(Uri uri, boolean photo) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (photo) {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            try (InputStream in = open(uri)) { BitmapFactory.decodeStream(in,null,opts); }
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = 1;
            while (Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize > 640) opts.inSampleSize *= 2;
            try (InputStream in = open(uri)) {
                Bitmap b = BitmapFactory.decodeStream(in,null,opts);
                if (b == null || !b.compress(Bitmap.CompressFormat.JPEG,55,out)) throw new IOException();
                b.recycle();
            }
        } else {
            try (InputStream in = open(uri)) {
                byte[] buf = new byte[8192];
                for (int n; (n=in.read(buf)) != -1;) {
                    if (out.size()+n > Transfer.LIMIT) throw new IOException();
                    out.write(buf,0,n);
                }
            }
        }
        return out.toByteArray();
    }

    void result(int code, Uri uri) {
        if (code == SAVE && saving != null) { save(saving,uri,null); saving = null; return; }
        if (code != FILE && code != PHOTO) return;
        new Thread(() -> {
            try {
                String name = code == PHOTO ? "photo.jpg" : filename(uri);
                byte[] bytes = read(uri,code == PHOTO);
                app.runOnUiThread(() -> {
                    if (app.isDestroyed()) return;
                    confirm("Offer " + name + "?",bytes.length + " bytes. All nearby radios can read the file. The first phone to accept receives it.",() -> {
                        if (app.connected() && !transfer.busy()) transfer.send(name,bytes,now());
                        else app.note("Connect and finish any active transfer first.");
                    });
                });
            } catch (IOException | RuntimeException e) {
                app.runOnUiThread(() -> app.note("Cannot read selection. Choose a file up to 4 MiB."));
            }
        }).start();
    }

    @Override public void ready(File file, String name) {
        if (Build.VERSION.SDK_INT >= 29) save(file,null,name);
        else export(file,name);
    }
    private void export(File file, String name) {
        saving = file;
        app.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name),SAVE);
    }
    private void save(File file, Uri destination, String name) {
        boolean downloads = name != null;
        ContentResolver resolver = app.getContentResolver();
        new Thread(() -> {
            Uri uri = destination;
            try {
                if (downloads) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
                    values.put(MediaStore.MediaColumns.MIME_TYPE,"application/octet-stream");
                    values.put(MediaStore.MediaColumns.IS_PENDING,1);
                    uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
                }
                if (uri == null) throw new IOException();
                try (InputStream in = new FileInputStream(file); OutputStream out = resolver.openOutputStream(uri,"wt")) {
                    if (out == null) throw new IOException();
                    byte[] buf = new byte[8192];
                    for (int n; (n=in.read(buf)) != -1;) out.write(buf,0,n);
                }
                if (downloads) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.MediaColumns.IS_PENDING,0);
                    if (resolver.update(uri,values,null,null)==0) throw new IOException();
                }
                file.delete();
                app.runOnUiThread(() -> app.note(downloads ? "Saved to Downloads" : "File saved"));
            } catch (IOException | RuntimeException e) {
                if (downloads && uri != null) {
                    try { resolver.delete(uri,null,null); } catch (RuntimeException ignored) {}
                }
                app.runOnUiThread(() -> {
                    app.note("Could not save. Choose another destination.");
                    if (!app.isDestroyed()) export(file,downloads ? name : "download.bin");
                });
            }
        }).start();
    }
}
