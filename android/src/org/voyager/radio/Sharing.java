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
    private final java.util.Map<ChatBook.Room,Transfer> channels = new java.util.HashMap<>();
    private Transfer transfer;
    private ChatBook.Room audience, pickerRoom;
    private boolean pickerPending, savingCopy;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final LocationManager locations;
    private LocationListener listener;
    final VoiceNotes voice;
    private File saving;
    private String savingName;
    private AlertDialog prompt;
    static final int NOTIFICATIONS = 45;
    private static final int FILE = 41, PHOTO = 42, SAVE = 43, AUDIO = 44;

    Sharing(MainActivity app, TextView progress) {
        this.app = app;
        this.progress = progress;
        voice = new VoiceNotes(app,this);
        select(null);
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
        voice.close();
        for (ChatBook.Room room : channels.keySet()) {
            if (room == null) continue;
            for (ChatBook.Message m : room.messages)
                if (m.attachment != null) m.attachment.delete();
        }
        stopLocation();
        timer.removeCallbacksAndMessages(null);
    }
    void disconnected() {
        voice.background();
        stopLocation();
        transfer.pause("Disconnected. Reoffer the file to resume.");
    }
    // All public chats still share one broadcast channel. Each private chat
    // has its own transfer state, including cached completion receipts.
    private void select(ChatBook.Room room) {
        audience = room;
        transfer = channels.computeIfAbsent(room, r ->
            new Transfer(this,app.getCacheDir(),r == null ? null : r.secret));
    }

    boolean busyIn(ChatBook.Room room) { return room == audience && transfer.busy(); }

    void forget(ChatBook.Room room) {
        if (room.secret == null) return;
        if (room == audience) {
            select(null);
            progress.setVisibility(android.view.View.GONE);
        }
        channels.remove(room);
        voice.forget(room);
        for (ChatBook.Message message : room.messages)
            if (message.attachment != null) message.attachment.delete();
        File[] parts = app.getCacheDir().listFiles((dir,name) -> name.startsWith(room.name + "-"));
        if (parts != null) for (File part : parts) part.delete();
    }

    void receive(String frame) {
        ChatBook.Room target = null;
        if (frame.startsWith("P:")) {
            if (frame.length() <= 16 || frame.charAt(15) != ':') return;
            target = app.room(frame.substring(2,15));
            if (target == null || target.secret == null) return;
        }
        if (target != audience) {
            if (transfer.busy()) return;
            select(target);
        }
        transfer.receive(frame,now());
    }
    @Override public void write(String frame) { app.fileFrame(frame); }
    @Override public void active(boolean running) {
        TransferService.setActive(app,running);
        if (running && Build.VERSION.SDK_INT >= 33 &&
                app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
                !app.getPreferences(0).getBoolean("askedTransferNotifications",false)) {
            app.getPreferences(0).edit().putBoolean("askedTransferNotifications",true).apply();
            app.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},NOTIFICATIONS);
        }
    }
    @Override public void status(String text) {
        progress.setVisibility(android.view.View.VISIBLE);
        progress.setText(audience == null ? text : audience.title() + " / " + text);
        if (!transfer.busy() && prompt != null) { prompt.dismiss(); prompt = null; }
    }
    @Override public void offer(String id, String name, int size) {
        voice.background();
        status("File offer");
        Transfer offered = transfer;
        prompt = new AlertDialog.Builder(app).setTitle(audioMime(name) != null ? "Receive audio?" : "Receive file?")
            .setMessage(name + " (" + size + " bytes)\n" + (audience == null
                ? "Public broadcast. Sender identity is unverified."
                : "Encrypted in " + audience.title() + ". Kept in Voyager until you save a copy."))
            .setPositiveButton("Accept",(d,i) -> offered.answer(id,true,now()))
            .setNegativeButton("Decline",(d,i) -> offered.answer(id,false,now()))
            .setOnCancelListener(d -> offered.answer(id,false,now())).show();
    }

    void menu() {
        java.util.List<String> labels = new java.util.ArrayList<>();
        java.util.List<Runnable> actions = new java.util.ArrayList<>();
        if (!transfer.busy()) {
            labels.add("Record voice note"); actions.add(voice::record);
            if (voice.available()) {
                labels.add("Review last recording"); actions.add(voice::review);
            }
            labels.add("Send audio file"); actions.add(() -> pick(AUDIO,"audio/*"));
            labels.add("Send file"); actions.add(() -> pick(FILE,"*/*"));
            if (!app.isPrivate()) { labels.add("Compress and send photo"); actions.add(this::photo); }
        } else {
            labels.add("Cancel transfer"); actions.add(transfer::cancel);
        }
        if (!app.isPrivate()) {
            labels.add("Share location"); actions.add(() -> { if (online()) location(); });
            labels.add("Choose group"); actions.add(this::group);
            labels.add("Broadcast SOS"); actions.add(() -> {
                if (online()) confirm("Broadcast SOS to all nearby nodes?", "This does not contact emergency services.",
                    () -> app.transmit("SOS",true));
            });
        }
        labels.add("Live location"); actions.add(() -> { if (app.inChat()) app.live.show(app.currentRoom()); });
        labels.add(CarMessages.phone() == app ? "Disable Android Auto" : "Enable Android Auto");
        actions.add(app::toggleCar);
        AlertDialog sheet = new AlertDialog.Builder(app).setTitle(app.isPrivate() ? "Encrypted attachments" : "Share & SOS")
            .setItems(labels.toArray(new String[0]),(d,i) -> actions.get(i).run()).create();
        sheet.getWindow().setGravity(android.view.Gravity.BOTTOM);
        sheet.show();
    }

    private boolean online() {
        if (app.connected()) return true;
        app.note("Connect a Voyager first.");
        return false;
    }

    boolean canSend() {
        if (!online()) return false;
        if (!transfer.busy()) return true;
        app.note("Finish or cancel the active transfer first.");
        return false;
    }

    String audienceNotice(ChatBook.Room room) {
        return room == null ? "Public broadcast. All nearby radios can read this attachment."
                            : "Encrypted for " + room.title() + ".";
    }

    void sendAttachment(ChatBook.Room room, String name, byte[] bytes) {
        if (!app.inChat() || app.privateRoom() != room) {
            app.note("Chat changed. Select the attachment again.");
            return;
        }
        if (!canSend()) return;
        select(room);
        transfer.send(name,bytes,now());
    }

    boolean offerVoice(ChatBook.Room target, byte[] clip) {
        if (!target.canSendVoice() || transfer.busy()) return false;
        select(target.secret == null ? null : target);
        transfer.send("voice-" + System.currentTimeMillis() + ".amr",clip,now());
        return true;
    }

    void photo() { pick(PHOTO,"image/*"); }

    private void pick(int code, String type) {
        if (!canSend() || !app.inChat()) return;
        pickerRoom = app.privateRoom();
        pickerPending = true;
        app.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(type),code);
    }

    private static String audioMime(String name) {
        String ext = name.substring(name.lastIndexOf('.')+1).toLowerCase(java.util.Locale.ROOT);
        if ("amr".equals(ext)) return "audio/amr";
        if ("m4a".equals(ext)) return "audio/mp4";
        if ("opus".equals(ext)) return "audio/opus";
        String mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        return mime != null && mime.startsWith("audio/") ? mime : null;
    }

    private String audioName(Uri uri) {
        String name = filename(uri);
        if (audioMime(name) != null) return name;
        String type = app.getContentResolver().getType(uri);
        if (type == null || !type.startsWith("audio/")) return name;
        String ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type);
        return ext == null ? name : Transfer.clean(name + "." + ext);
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
        if (app.checkSelfPermission(coarse) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            app.requestPermissions(new String[]{fine,coarse},2);
            return;
        }
        stopLocation();
        String provider = app.checkSelfPermission(fine) == android.content.pm.PackageManager.PERMISSION_GRANTED && locations.isProviderEnabled("gps") ? "gps" : "network";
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
        if (code == SAVE && saving != null) { save(saving,uri,savingName,savingCopy); saving = null; return; }
        if (!pickerPending || (code != FILE && code != PHOTO && code != AUDIO)) return;
        ChatBook.Room target = pickerRoom;
        pickerPending = false;
        pickerRoom = null;
        new Thread(() -> {
            try {
                String name = code == PHOTO ? "photo.jpg" : code == AUDIO ? audioName(uri) : filename(uri);
                byte[] bytes = read(uri,code == PHOTO);
                app.runOnUiThread(() -> {
                    if (app.isDestroyed()) return;
                    confirm("Offer " + name + "?",bytes.length + " bytes. " + audienceNotice(target),
                        () -> sendAttachment(target,name,bytes));
                });
            } catch (IOException | RuntimeException e) {
                app.runOnUiThread(() -> app.note("Cannot read selection. Choose a file up to 4 MiB."));
            }
        }).start();
    }

    @Override public void verified(String name) {
        if (audience != null) app.privateAttachment(audience,null,name,false);
    }

    @Override public void ready(File file, String name) {
        if (audience != null) {
            try {
                File cached = File.createTempFile(audience.name + "-", ".received",app.getCacheDir());
                java.nio.file.Files.move(file.toPath(),cached.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                app.privateAttachment(audience,cached,name,audioMime(name) != null);
            } catch (IOException e) { app.note("Cannot cache private attachment. Please reoffer."); }
        } else if (Build.VERSION.SDK_INT >= 29) save(file,null,name,false);
        else export(file,name,false);
    }
    void exportPrivate(File file, String name) {
        if (!file.exists()) { app.note("Attachment no longer in cache. Ask the sender to reoffer."); return; }
        export(file,name,true);
    }
    private void export(File file, String name, boolean copy) {
        savingCopy = copy;
        saving = file;
        savingName = name;
        String mime = audioMime(name);
        app.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mime == null ? "application/octet-stream" : mime)
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name),SAVE);
    }
    private void save(File file, Uri destination, String name, boolean copy) {
        boolean downloads = destination == null;
        String mime = audioMime(name);
        ContentResolver resolver = app.getContentResolver();
        new Thread(() -> {
            Uri uri = destination;
            try {
                if (downloads && Build.VERSION.SDK_INT >= 29) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
                    values.put(MediaStore.MediaColumns.MIME_TYPE,mime == null ? "application/octet-stream" : mime);
                    values.put(MediaStore.MediaColumns.IS_PENDING,1);
                    uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
                }
                if (uri == null) throw new IOException();
                try (InputStream in = new FileInputStream(file); OutputStream out = resolver.openOutputStream(uri,"wt")) {
                    if (out == null) throw new IOException();
                    byte[] buf = new byte[8192];
                    for (int n; (n=in.read(buf)) != -1;) out.write(buf,0,n);
                }
                if (downloads && Build.VERSION.SDK_INT >= 29) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.MediaColumns.IS_PENDING,0);
                    if (resolver.update(uri,values,null,null)==0) throw new IOException();
                }
                if (!copy) file.delete();
                Uri saved = uri;
                app.runOnUiThread(() -> {
                    if (app.isDestroyed()) return;
                    if (copy) app.note("Copy saved");
                    else if (mime != null) app.audioReceived(name,saved);
                    else app.note(downloads ? "Saved to Downloads" : "File saved");
                });
            } catch (IOException | RuntimeException e) {
                if (downloads && uri != null) {
                    try { resolver.delete(uri,null,null); } catch (RuntimeException ignored) {}
                }
                app.runOnUiThread(() -> {
                    app.note("Could not save. Choose another destination.");
                    if (!app.isDestroyed()) export(file,name,copy);
                });
            }
        }).start();
    }
}
