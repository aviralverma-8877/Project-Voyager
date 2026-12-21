package org.voyager.radio;

import java.util.*;

// Joined channels are local filters. Room names and private keys survive an app restart.
final class ChatBook {
    static final class Message {
        final String sender, text;
        final boolean mine;
        final long time = System.currentTimeMillis();
        String status;
        String audioUri;
        java.io.File attachment;
        Message(String sender, String text, boolean mine) {
            this.sender = sender;
            this.text = text;
            this.mine = mine;
            status = mine ? "Queued" : "";
        }
    }

    static final class Room {
        final String name;
        LiveTrack track = new LiveTrack();
        final String carId = UUID.randomUUID().toString();
        // Public file frames have no group field.
        boolean canSendVoice() { return secret != null || name.isEmpty(); }
        final ArrayList<Message> messages = new ArrayList<>();
        int unread;
        String draft = "";
        final PrivateChat secret;
        private long revision;
        private String label = "";
        boolean pendingTitle;

        String label() { return label; }
        String titleState() { return revision + ":" + label; }

        // Empty resets the title. Reject control characters and direction overrides.
        private static boolean valid(String s) {
            return s.equals(s.trim()) && s.codePointCount(0,s.length()) <= 32
                && s.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 96
                && !s.matches("(?s).*[\\p{Cc}\\p{Zl}\\p{Zp}\\u202a-\\u202e\\u2066-\\u2069].*")
                && (s.isEmpty() || s.codePoints().anyMatch(c -> !Character.isSpaceChar(c)
                    && Character.getType(c) != Character.FORMAT));
        }

        boolean rename(String value) {
            if (secret == null || !valid(value)) return false;
            if (!label.equals(value)) {
                label = value;
                revision++;
                pendingTitle = true;
            }
            return true;
        }

        // Equal counters indicate simultaneous edits. Both phones pick the same winner.
        boolean mergeTitle(String state) {
            if (secret == null) return false;
            int sep = state.indexOf(':');
            if (sep < 1 || sep > 16 || !state.substring(0,sep).matches("[1-9][0-9]*")) return false;
            long next = Long.parseLong(state.substring(0,sep));
            String value = state.substring(sep+1);
            if (!valid(value) || next < revision || (next == revision && value.compareTo(label) <= 0))
                return false;
            revision = next;
            label = value;
            pendingTitle = false;
            return true;
        }

        String receiveTitle(String frame) {
            if (secret == null) return null;
            String data = secret.openTitle(frame);
            if (data == null) return null;
            if (data.equals("A" + titleState())) pendingTitle = false;
            if (!data.startsWith("R")) return null;
            mergeTitle(data.substring(1));
            return data.substring(1).equals(titleState()) ? "A" + titleState() : null;
        }
        Room(String name) { this.name = name; secret = null; }
        Room(PrivateChat chat) { name = chat.group; secret = chat; }
        String title() {
            if (secret != null) return label.isEmpty() ? "Private " + name.substring(1,7)
                    : "\uD83D\uDD12 " + label;
            return name.isEmpty() ? "General" : "#" + name;
        }
        Message last() { return messages.isEmpty() ? null : messages.get(messages.size()-1); }
    }

    final LinkedHashMap<String,Room> rooms = new LinkedHashMap<>();
    Room open;

    ChatBook() { join(""); }
    Room join(String name) {
        if (name.startsWith("!")) throw new IllegalArgumentException();
        return rooms.computeIfAbsent(name, Room::new);
    }
    Room joinPrivate(PrivateChat chat) {
        return rooms.computeIfAbsent(chat.group, id -> new Room(chat));
    }
    void select(Room room) {
        open = room;
        if (room != null) room.unread = 0;
    }

    Message add(Room room,String sender,String text,boolean mine) {
        Message m = new Message(sender,text,mine);
        room.messages.add(m);
        if (room.messages.size() > 150) {
            Message expired = room.messages.remove(0);
            if (expired.attachment != null) expired.attachment.delete();
        }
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
