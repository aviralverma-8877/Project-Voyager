package org.voyager.radio;

public class ChatBookTest {
    private static void sharedNames() throws Exception {
        ChatBook book = new ChatBook();
        ChatBook.Room a = book.joinPrivate(PrivateChat.create());
        ChatBook.Room b = new ChatBook().joinPrivate(PrivateChat.fromInvite(a.secret.invite()));
        String original = a.title();
        a.draft = "Unsent";
        assert !book.join("").rename("Denied");
        assert !a.rename("x".repeat(33)) && !a.rename("bad\nname") && !a.rename("\u202e");
        assert a.rename("Base: Camp \u2603") && a.pendingTitle;
        String first = a.titleState();
        String request = a.secret.sealTitle("R" + first);
        assert !request.contains("Base") && b.secret.open(request.substring(16)) == null;
        assert b.secret.openFile("P" + request.substring(1)) == null;
        assert b.receiveTitle(request).equals("A" + first);
        assert a.title().equals(b.title()) && b.receiveTitle(request) == null;
        // Retry after a lost acknowledgment.
        String reply = b.receiveTitle(a.secret.sealTitle("R" + first));
        a.receiveTitle(b.secret.sealTitle(reply));
        assert !a.pendingTitle && book.rooms.get(a.name) == a && a.draft.equals("Unsent");
        assert b.rename("North");
        a.receiveTitle(b.secret.sealTitle("R" + b.titleState()));
        assert a.label().equals("North");
        assert a.receiveTitle(b.secret.sealTitle("R" + first)) == null;
        assert a.label().equals("North");
        assert a.rename("East") && b.rename("West");
        String left = a.secret.sealTitle("R" + a.titleState());
        String right = b.secret.sealTitle("R" + b.titleState());
        a.receiveTitle(right);
        b.receiveTitle(left);
        assert a.titleState().equals(b.titleState());
        ChatBook.Room restored = new ChatBook.Room(PrivateChat.fromInvite(a.secret.invite()));
        assert restored.mergeTitle(a.titleState()) && restored.title().equals(b.title());
        assert a.rename("");
        b.receiveTitle(a.secret.sealTitle("R" + a.titleState()));
        assert a.title().equals(original) && b.title().equals(original);
        assert a.rename("\u4e00".repeat(32));
        assert a.secret.sealTitle("R" + a.titleState()).length()+11 <= 251;
        System.out.println("Private chat rename, retry, conflict, persistence and reset passed");
    }

    public static void main(String[] args) throws Exception {
        sharedNames();
        ChatBook book = new ChatBook();
        ChatBook.Room general = book.join(""), hikers = book.join("Hikers");
        assert book.rooms.size() == 2;
        book.select(general);
        general.draft = "Unsent";
        book.add(hikers,"Peer","Hello",false);
        assert hikers.unread == 1 && book.recent().get(0)==hikers;
        assert general.messages.isEmpty();
        book.select(hikers);
        assert hikers.unread==0;
        ChatBook.Message sent = book.add(hikers,"You","Reply",true);
        book.select(null);
        sent.status = "Radio ACK";
        assert hikers.last().status.equals("Radio ACK") && hikers.unread==0;
        for (int i=0; i<160; i++) book.add(general,"Peer","m"+i,false);
        assert general.messages.size()==150 && general.last().text.equals("m159");
        book.select(general);
        assert general.draft.equals("Unsent") && general.unread==0;
        PrivateChat alice = PrivateChat.create();
        PrivateChat bob = PrivateChat.fromInvite(alice.invite());
        assert alice.group.equals(bob.group) && alice.group.length() <= 16;
        assert !alice.group.matches("[A-Za-z0-9_-]+");
        ChatBook.Room direct = book.joinPrivate(alice);
        assert direct == book.joinPrivate(bob);
        assert direct != general && direct != hikers;
        assert !direct.title().contains(alice.invite());
        String code = alice.invite();
        for (String bad : new String[]{"",code.substring(0,22),code.substring(0,24)+"!",
                code.substring(0,24) + (code.endsWith("A") ? "B" : "A")}) {
            try { PrivateChat.fromInvite(bad); throw new AssertionError("Bad invite accepted"); }
            catch (IllegalArgumentException expected) { }
        }
        String text = "Hello \u2603";
        String packet = alice.seal(text);
        assert !packet.equals(alice.seal(text));
        assert alice.open(packet) == null;
        assert PrivateChat.create().open(packet) == null;
        assert bob.open("plaintext") == null;
        String modified = (packet.startsWith("A") ? "B" : "A") + packet.substring(1);
        assert bob.open(modified) == null;
        assert text.equals(bob.open(packet));
        assert bob.open(packet) == null;
        assert "Reply".equals(alice.open(bob.seal("Reply")));
        String mac = "54:43:B2:16:E8:EC";
        String largest = alice.seal(new String(new char[63]).replace((char)0, 'x'));
        String radio = "{\"data\":\"{\\\"pack_type\\\":\\\"msg\\\",\\\"data\\\":\\\"" + largest
                + "\\\",\\\"group\\\":\\\"" + alice.group + "\\\"}\",\"mac\":\"" + mac
                + "\",\"name\":\"" + mac + "\"}";
        assert radio.length() <= 251 && !radio.contains(code) && !radio.contains(text);
        System.out.println("Chat and private invite tests passed");
    }
}
