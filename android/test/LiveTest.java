package org.voyager.radio;

import java.util.*;

public final class LiveTest {
    public static void main(String[] args) throws Exception {
        ChatBook book=new ChatBook();
        ChatBook.Room general=book.join(""), trail=book.join("Trail");
        ChatBook.Room alice=book.joinPrivate(PrivateChat.create());
        ChatBook.Room bob=new ChatBook().joinPrivate(PrivateChat.fromInvite(alice.secret.invite()));
        String id="0123456789ab";
        long wall=1797820000000L;
        LiveTrack.Point p=new LiveTrack.Point(12971600,77594600,0,0);
        String frame=LiveTrack.frame(alice,id,wall,900000,p);
        assert frame.length()+11<=251 && !frame.contains(id) && !frame.contains("12971600");
        assert !general.track.receive(general,frame,wall,0);
        assert !bob.track.receive(bob,frame.replace(frame.substring(16),alice.secret.seal("hello")),wall,0);
        assert bob.track.receive(bob,frame,wall,0);
        assert !bob.track.receive(bob,frame,wall,100);
        assert bob.track.peers(0).get(id).lat==12971600;
        String stop=LiveTrack.frame(alice,id,wall+10000,0,null);
        assert bob.track.receive(bob,stop,wall+10000,10000);
        assert bob.track.peers(10000).isEmpty();
        assert !bob.track.receive(bob,LiveTrack.frame(alice,id,wall+1,60000,p),wall+10001,10001);

        String group=LiveTrack.frame(trail,id,wall,600000,p);
        assert !general.track.receive(general,group,wall,100);
        assert !trail.track.receive(trail,group,wall+65000,100);
        assert !trail.track.receive(trail,group,wall-31000,100);
        assert !trail.track.receive(trail,group.replace("77594600","180000001"),wall,100);
        assert trail.track.receive(trail,group,wall+5000,100);
        assert !trail.track.receive(trail,group,wall+5000,200);
        assert trail.track.receive(trail,LiveTrack.frame(trail,"abcdef987654",wall,10000,p),wall,100);
        assert trail.track.peers(9999).size()==2;
        assert trail.track.peers(10100).size()==1;
        assert trail.track.peers(60100).isEmpty();
        System.out.println("Live position routing, privacy, timestamps, stop, expiry and multiple cars passed");
    }
}
