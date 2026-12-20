package org.voyager.radio;

import java.util.*;

// Joined channels are local filters. Only the names survive an app restart.
final class ChatBook {
    static final class Message {
        final String sender, text;
        final boolean mine;
        final long time = System.currentTimeMillis();
        String status;
        String audioUri;
        Message(String sender, String text, boolean mine) {
            this.sender = sender;
            this.text = text;
            this.mine = mine;
            status = mine ? "Queued" : "";
        }
    }

    static final class Room {
        final String name;
        final ArrayList<Message> messages = new ArrayList<>();
        int unread;
        String draft = "";
        Room(String name) { this.name = name; }
        String title() { return name.isEmpty() ? "General" : "#" + name; }
        Message last() { return messages.isEmpty() ? null : messages.get(messages.size()-1); }
    }

    final LinkedHashMap<String,Room> rooms = new LinkedHashMap<>();
    Room open;

    ChatBook() { join(""); }
    Room join(String name) { return rooms.computeIfAbsent(name, Room::new); }
    void select(Room room) {
        open = room;
        if (room != null) room.unread = 0;
    }

    Message add(Room room,String sender,String text,boolean mine) {
        Message m = new Message(sender,text,mine);
        room.messages.add(m);
        if (room.messages.size() > 150) room.messages.remove(0);
        if (!mine && open != room) room.unread++;
        return m;
    }

    List<Room> recent() {
        List<Room> list = new ArrayList<>(rooms.values());
        list.sort((a,b) -> Long.compare(b.last()==null ? 0 : b.last().time,
                                       a.last()==null ? 0 : a.last().time));
        return list;
    }
}
