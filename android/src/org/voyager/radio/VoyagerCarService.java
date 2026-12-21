package org.voyager.radio;

import android.content.Intent;
import androidx.car.app.*;
import androidx.car.app.messaging.model.*;
import androidx.car.app.model.*;
import androidx.car.app.validation.HostValidator;
import androidx.lifecycle.*;
import java.util.*;

public final class VoyagerCarService extends CarAppService {
    private static CarContext display;

    @Override public HostValidator createHostValidator() {
        return new HostValidator.Builder(this)
            .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build();
    }

    @Override public Session onCreateSession() {
        return new Session() {
            @Override public Screen onCreateScreen(Intent intent) {
                display = getCarContext();
                getLifecycle().addObserver(new DefaultLifecycleObserver() {
                    @Override public void onDestroy(LifecycleOwner owner) {
                        if (display == getCarContext()) display = null;
                    }
                });
                return new Chats(display);
            }
        };
    }

    static void refreshMap() {
        if (display == null) return;
        ScreenManager manager = display.getCarService(ScreenManager.class);
        if (manager.getStackSize()>0 && manager.getTop() instanceof LiveMap)
            manager.getTop().invalidate();
    }

    static void refresh() {
        if (display == null) return;
        ScreenManager manager = display.getCarService(ScreenManager.class);
        if (manager.getStackSize() == 0) return;
        if (CarMessages.phone()==null) manager.popToRoot();
        if (manager.getTop() instanceof Destination && !((Destination)manager.getTop()).valid())
            manager.popToRoot();
        manager.getTop().invalidate();
    }

    static void feedback(String text) {
        if (display != null) CarToast.makeText(display,text,CarToast.LENGTH_LONG).show();
    }

    private static Row row(String label, Runnable click) {
        return new Row.Builder().setTitle(label).setOnClickListener(click::run).build();
    }

    private static Template list(String title, ItemList.Builder items, Action header) {
        return new ListTemplate.Builder().setTitle(title).setHeaderAction(header)
            .setSingleList(items.build()).build();
    }

    private static class Chats extends Screen {
        Chats(CarContext context) { super(context); }

        @Override public Template onGetTemplate() {
            MainActivity phone = CarMessages.phone();
            if (phone == null) return new MessageTemplate.Builder(
                "While parked, connect Voyager on your phone. Open a chat, tap Attachments and enable Android Auto.")
                .setTitle("Voyager").setHeaderAction(Action.APP_ICON).build();
            ItemList.Builder items = new ItemList.Builder();
            items.addItem(row("New message or voice note",() ->
                getScreenManager().push(new Choose(getCarContext(),false))));
            items.addItem(row("Live location map",() -> {
                MainActivity app=CarMessages.phone();
                if (app==null) return;
                if (app.live.target!=null) getScreenManager().push(new LiveMap(getCarContext(),app.live.target));
                else getScreenManager().push(new Choose(getCarContext(),true));
            }));
            for (ChatBook.Room room : phone.carRooms()) {
                if (room.last() != null) items.addItem(conversation(room));
            }
            return list("Voyager",items,Action.APP_ICON);
        }

        private ConversationItem conversation(ChatBook.Room room) {
            String token = CarMessages.session;
            List<CarMessage> messages = new ArrayList<>();
            int size = room.messages.size();
            for (int i=Math.max(0,size-10); i<size; i++) {
                ChatBook.Message m = room.messages.get(i);
                messages.add(new CarMessage.Builder()
                    .setSender(m.mine ? CarMessages.SELF : CarMessages.person(m.sender,"radio:"+m.sender))
                    .setBody(CarText.create(m.text)).setReceivedTimeEpochMillis(m.time)
                    .setRead(m.mine || i < size-room.unread).build());
            }
            return new ConversationItem.Builder().setId(room.carId).setTitle(CarText.create(room.title()))
                .setSelf(CarMessages.SELF).setGroupConversation(room.secret == null)
                .setMessages(messages).setConversationCallback(new ConversationCallback() {
                    @Override public void onMarkAsRead() {
                        if (CarMessages.valid(token,room)) CarMessages.phone().markRead(room);
                    }
                    @Override public void onTextReply(String text) { CarMessages.send(token,room,text); }
                }).build();
        }
    }

    private static class Choose extends Screen {
        final boolean map;
        Choose(CarContext context,boolean map) { super(context); this.map=map; }
        @Override public Template onGetTemplate() {
            ItemList.Builder items = new ItemList.Builder().setNoItemsMessage("Enable Android Auto on the phone");
            if (CarMessages.phone() != null) for (ChatBook.Room room : CarMessages.phone().carRooms()) {
                String title=room.title();
                if (map && !room.track.peers(LiveShare.now()).isEmpty()) title+=" · Live";
                items.addItem(row(title,() -> getScreenManager().push(map ?
                    new LiveMap(getCarContext(),room) : new Destination(getCarContext(),room))));
            }
            return list(map ? "Live location" : "Send to",items,Action.BACK);
        }
    }

    private static class Destination extends Screen implements DefaultLifecycleObserver {
        private final String token = CarMessages.session;
        private final ChatBook.Room room;
        private CarRecorder recorder;
        private byte[] clip;
        private String text;

        Destination(CarContext context, ChatBook.Room room) {
            super(context);
            this.room = room;
            getLifecycle().addObserver(this);
        }

        boolean valid() { return CarMessages.valid(token,room); }
        @Override public void onStop(LifecycleOwner owner) {
            if (recorder != null) recorder.cancel();
            recorder = null;
            clip = null;
            text = null;
        }

        private void record() {
            if (!valid() || recorder != null) return;
            if (getCarContext().checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                feedback("While parked, allow microphone access on your phone.");
                return;
            }
            recorder = new CarRecorder(getCarContext(),bytes -> {
                recorder = null;
                clip = bytes;
                if (bytes == null) feedback("Recording stopped. No audio sent.");
                invalidate();
            });
            recorder.start();
            invalidate();
        }

        private void send() {
            if (!valid()) { feedback("Reconnect Voyager on your phone."); return; }
            if (clip != null) {
                if (!CarMessages.phone().offerVoice(room,clip)) {
                    feedback("Radio busy. Try again after the transfer finishes.");
                    return;
                }
                feedback("Voice note offered. Waiting for acceptance.");
            } else if (text == null || !CarMessages.send(token,room,text)) return;
            clip = null;
            text = null;
            getScreenManager().popToRoot();
        }

        @Override public Template onGetTemplate() {
            String audience = room.secret == null ? room.title() + " · Public" : room.title();
            if (!valid()) return new MessageTemplate.Builder("Chat unavailable").setHeaderAction(Action.BACK).build();
            if (recorder != null) return new MessageTemplate.Builder("Recording up to 10 seconds")
                .setTitle(audience).setHeaderAction(Action.BACK)
                .addAction(new Action.Builder().setTitle("Stop").setOnClickListener(() -> {
                    if (recorder != null) recorder.stop();
                }).build()).build();
            if (text != null || clip != null) {
                String preview = text != null ? text : room.secret == null ?
                    "Offer voice note to all nearby radios?" : "Offer encrypted voice note?";
                return new MessageTemplate.Builder(preview).setTitle(audience).setHeaderAction(Action.BACK)
                    .addAction(new Action.Builder().setTitle("Send").setOnClickListener(this::send).build())
                    .addAction(new Action.Builder().setTitle("Discard").setOnClickListener(this::finish).build()).build();
            }
            ItemList.Builder items = new ItemList.Builder();
            if (room.canSendVoice()) items.addItem(row("Record voice note",this::record));
            for (String quick : new String[]{"On my way", "I have arrived", "Please call me", "OK"}) {
                items.addItem(row(quick,() -> { text = quick; invalidate(); }));
            }
            return list(audience,items,Action.BACK);
        }
    }
}
