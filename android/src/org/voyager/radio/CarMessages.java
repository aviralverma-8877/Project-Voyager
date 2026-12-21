package org.voyager.radio;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;
import androidx.core.app.RemoteInput;
import java.util.*;
import java.lang.ref.WeakReference;

// Main thread only. A session lasts until explicit disable or Bluetooth disconnect.
public final class CarMessages extends BroadcastReceiver {
    static final int PERMISSIONS = 46;
    private static WeakReference<MainActivity> current = new WeakReference<>(null);
    static MainActivity phone() { return current.get(); }
    static String session;
    static final Person SELF = person("You","self");
    private static final String CHANNEL = "radio_chats", REPLY = "reply", READ = "read";

    static Person person(String name,String key) {
        return new Person.Builder().setName(name).setKey(key).build();
    }

    static void enable(MainActivity app,boolean gps) {
        if (phone() != null) disable(phone());
        try { app.startForegroundService(new Intent(app,CarLinkService.class).putExtra("gps",gps)); }
        catch (IllegalStateException | SecurityException denied) {
            app.note("Cannot start Android Auto. Check Nearby devices permission.");
            return;
        }
        current = new WeakReference<>(app);
        session = UUID.randomUUID().toString();
        app.getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL,"Radio messages",NotificationManager.IMPORTANCE_DEFAULT));
        List<String> permissions = new ArrayList<>();
        if (app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            permissions.add(android.Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            permissions.add(android.Manifest.permission.POST_NOTIFICATIONS);
        if (!permissions.isEmpty()) app.requestPermissions(permissions.toArray(new String[0]),PERMISSIONS);
        VoyagerCarService.refresh();
    }

    static void disable(MainActivity app) {
        if (phone() != app) return;
        for (ChatBook.Room room : app.carRooms()) clear(app,room);
        app.live.carOff();
        current.clear();
        app.stopService(new Intent(app,CarLinkService.class));
        session = null;
        VoyagerCarService.refresh();
    }

    static boolean valid(String token, ChatBook.Room room) {
        MainActivity phone = phone();
        return phone != null && session.equals(token) && phone.connected()
            && phone.room(room.name) == room;
    }

    static boolean send(String token, ChatBook.Room room, String text) {
        if (!valid(token,room) || !phone().sendTo(room,text.trim(),false,false,true)) {
            VoyagerCarService.feedback("Not sent. Check connection, message length and pending sends.");
            return false;
        }
        phone().markRead(room);
        VoyagerCarService.feedback("Queued for radio");
        return true;
    }

    static void clear(Context context, ChatBook.Room room) {
        context.getSystemService(NotificationManager.class).cancel(room.carId,1);
    }

    private static NotificationCompat.Action action(ChatBook.Room room, boolean reply) {
        MainActivity phone = phone();
        Intent intent = new Intent(phone,CarMessages.class).setAction(reply ? REPLY : READ)
            .setData(Uri.parse("voyager://" + session + "/" + room.carId));
        int flags = reply ? PendingIntent.FLAG_MUTABLE : PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(phone,0,intent,flags | PendingIntent.FLAG_UPDATE_CURRENT);
        NotificationCompat.Action.Builder b = new NotificationCompat.Action.Builder(
            R.drawable.ic_send, reply ? "Reply" : "Mark as read",pi)
            .setShowsUserInterface(false).setSemanticAction(reply ?
                NotificationCompat.Action.SEMANTIC_ACTION_REPLY : NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ);
        if (reply) b.addRemoteInput(new RemoteInput.Builder(REPLY).setLabel("Reply").build());
        return b.build();
    }

    static void incoming(MainActivity app, ChatBook.Room room, ChatBook.Message message) {
        if (phone() != app) return;
        VoyagerCarService.refresh();
        NotificationManager manager = app.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) return;
        NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(SELF)
            .setConversationTitle(room.title()).setGroupConversation(room.secret == null);
        for (int i = Math.max(0, room.messages.size()-Math.max(1,room.unread)); i < room.messages.size(); i++) {
            ChatBook.Message m = room.messages.get(i);
            if (!m.mine) style.addMessage(m.text,m.time,person(m.sender,"radio:"+m.sender));
        }
        Notification n = new NotificationCompat.Builder(app,CHANNEL)
            .setSmallIcon(R.drawable.ic_transfer).setStyle(style).setWhen(message.time)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(action(room,true)).addAction(action(room,false)).build();
        manager.notify(room.carId,1,n);
    }

    @Override public void onReceive(Context context, Intent intent) {
        MainActivity phone = phone();
        Uri data = intent.getData();
        if (phone == null || data == null || !session.equals(data.getHost())) return;
        for (ChatBook.Room room : phone.carRooms()) {
            if (!room.carId.equals(data.getLastPathSegment())) continue;
            if (READ.equals(intent.getAction())) phone.markRead(room);
            if (REPLY.equals(intent.getAction())) {
                Bundle result = RemoteInput.getResultsFromIntent(intent);
                CharSequence text = result == null ? null : result.getCharSequence(REPLY);
                if (text != null) send(session,room,text.toString());
            }
            return;
        }
    }
}
