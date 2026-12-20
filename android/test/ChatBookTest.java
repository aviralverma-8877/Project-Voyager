package org.voyager.radio;

public class ChatBookTest {
    public static void main(String[] args) {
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
        System.out.println("Chat tests passed");
    }
}
