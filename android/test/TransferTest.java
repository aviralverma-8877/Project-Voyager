package org.voyager.radio;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

public class TransferTest implements Transfer.Host {
    final File dir = Files.createTempDirectory("voyager").toFile();
    Transfer engine = new Transfer(this,dir);
    final Queue<String> sent = new ArrayDeque<>();
    boolean active, delayAnswer;
    int starts;
    public void active(boolean running) {
        assert active != running : "Duplicate foreground transition";
        active = running;
        if (running) starts++;
    }
    boolean accept = true;
    PrivateChat secret;
    void usePrivate(PrivateChat chat) {
        secret = chat;
        engine = new Transfer(this,dir,chat);
    }
    String status;
    byte[] saved;
    String savedName;
    long now;

    TransferTest() throws IOException { dir.deleteOnExit(); }
    public void write(String frame) {
        assert frame.length()+11 <= 251;
        if (secret != null) {
            assert frame.startsWith("P:" + secret.group + ":");
            assert !frame.contains(secret.invite()) && !frame.contains("test-tone.wav");
        }
        sent.add(frame);
    }
    public void offer(String id,String name,int size) {
        assert !name.contains("/");
        assert !active;
        if (!delayAnswer) engine.answer(id,accept,now);
    }
    public void status(String text) { status=text; }
    public void ready(File file,String name) {
        try {
            savedName = name;
            saved = Files.readAllBytes(file.toPath());
            Files.delete(file.toPath());
        } catch (IOException e) { throw new AssertionError(e); }
    }
    void deliver(TransferTest other) { other.engine.receive(sent.remove(),++other.now); }
    void retry() { engine.tick(now+=25000); }

    private static void audioRoundTrip(boolean encrypted) throws Exception {
        // Generate one second of mono PCM without relying on a microphone or audio hardware.
        byte[] pcm = new byte[16000];
        java.nio.ByteBuffer samples = java.nio.ByteBuffer.wrap(pcm).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (int i=0; i<8000; i++) samples.putShort((short)(5000*Math.sin(2*Math.PI*440*i/8000)));
        ByteArrayOutputStream wav = new ByteArrayOutputStream();
        javax.sound.sampled.AudioFormat format = new javax.sound.sampled.AudioFormat(8000,16,1,true,false);
        try (javax.sound.sampled.AudioInputStream stream = new javax.sound.sampled.AudioInputStream(
                new ByteArrayInputStream(pcm),format,8000)) {
            javax.sound.sampled.AudioSystem.write(stream,javax.sound.sampled.AudioFileFormat.Type.WAVE,wav);
        }
        TransferTest sender = new TransferTest(), receiver = new TransferTest();
        if (encrypted) {
            sender.usePrivate(PrivateChat.create());
            receiver.usePrivate(PrivateChat.fromInvite(sender.secret.invite()));
        }
        sender.engine.send("test-tone.wav",wav.toByteArray(),0);
        sender.deliver(receiver);
        receiver.deliver(sender);
        sender.deliver(receiver);
        receiver.sent.clear();
        sender.retry();
        while (sender.engine.busy()) {
            sender.deliver(receiver);
            receiver.deliver(sender);
        }
        assert !sender.active && !receiver.active;
        assert sender.starts == 1 && receiver.starts == 1;
        assert "test-tone.wav".equals(receiver.savedName);
        assert Arrays.equals(wav.toByteArray(),receiver.saved);
        System.out.println((encrypted ? "Private" : "Public") + " audio round trip passed");
    }

    private static void privateFiles() throws Exception {
        TransferTest a = new TransferTest(), b = new TransferTest(), outsider = new TransferTest();
        a.usePrivate(PrivateChat.create());
        b.usePrivate(PrivateChat.fromInvite(a.secret.invite()));
        byte[] data = new byte[600];
        new Random(34).nextBytes(data);
        String filename = "a".repeat(68) + ".bin";
        a.engine.send(filename,data,0);
        String offer = a.sent.element();
        outsider.engine.receive(offer,0);
        assert !outsider.engine.busy() && outsider.sent.isEmpty();
        outsider.usePrivate(PrivateChat.create());
        outsider.engine.receive(offer.replace(a.secret.group,outsider.secret.group),0);
        assert !outsider.engine.busy() && outsider.sent.isEmpty();
        assert b.secret.open(offer.substring(16)) == null;
        b.engine.receive("P:" + a.secret.group + ":" + a.secret.seal("O:abcdef12"),0);
        b.engine.receive(offer.substring(0,22) + (offer.charAt(22)=='A' ? "B":"A") + offer.substring(23),0);
        assert !b.engine.busy() && b.sent.isEmpty();
        a.deliver(b);
        b.engine.receive(offer,1);
        assert b.sent.size()==1;
        b.deliver(a);
        a.deliver(b);
        b.sent.clear();
        a.engine.pause("disconnect");
        b.engine.pause("disconnect");
        a.engine.send(filename,data,5);
        a.deliver(b);
        PrivateChat observer = PrivateChat.fromInvite(a.secret.invite());
        assert observer.openFile(b.sent.element()).endsWith(":84");
        b.deliver(a);
        while (a.engine.busy()) {
            a.deliver(b);
            if (!b.engine.busy()) {
                b.sent.clear();
                a.retry();
                a.deliver(b);
            }
            b.deliver(a);
        }
        assert Arrays.equals(data,b.saved) && b.savedName.endsWith(".bin");
        assert a.status.startsWith("Peer verified");
        a.engine.send("voice.amr",data,a.now);
        b.accept=false;
        a.deliver(b);
        b.deliver(a);
        assert !a.engine.busy() && !b.engine.busy();
        // Largest data frame at a seven-digit offset still fits the radio.
        String max = "D:01234567:89abcdef:4000000:" + "A".repeat(112);
        assert a.secret.sealFile(max).length()+11 <= 251;
        System.out.println("Private transfer isolation, resume, retry and decline passed");
    }

    public static void main(String[] args) throws Exception {
        TransferTest sender = new TransferTest(), receiver = new TransferTest();
        receiver.delayAnswer = true;
        sender.engine.send("delayed.bin",new byte[2048],0);
        assert sender.active;
        sender.deliver(receiver);
        assert !receiver.active && receiver.engine.busy();
        receiver.engine.tick(121000);
        assert !receiver.active && receiver.starts == 0 && !receiver.engine.busy();
        sender.engine.pause("disconnect");
        assert !sender.active;
        System.out.println("Foreground lifecycle for pending offers and disconnect passed");
        audioRoundTrip(false);
        audioRoundTrip(true);
        privateFiles();
        for (int size : new int[]{0,1,143,144,145,512,4096}) {
            TransferTest a=new TransferTest(), b=new TransferTest();
            byte[] data=new byte[size];
            new Random(15).nextBytes(data);
            a.engine.send("../example.bin",data,0);
            a.sent.clear();
            a.retry();
            a.deliver(b);
            b.sent.clear();
            a.retry();
            a.deliver(b);
            b.deliver(a);
            if (size>144) {
                a.deliver(b);
                b.sent.clear();
                a.retry();
                a.deliver(b);
                b.deliver(a);
                a.engine.pause("disconnect");
                if (size != 512) b.engine.pause("disconnect");
                a.sent.clear();
                if (size != 512) b.engine = new Transfer(b,b.dir);
                a.engine.send("example.bin",data,a.now);
                a.deliver(b);
                assert b.sent.element().endsWith(":144");
                b.deliver(a);
            }
            while (a.engine.busy()) {
                a.deliver(b);
                if (b.sent.element().startsWith("F:")) {
                    b.sent.clear();
                    a.retry();
                    a.deliver(b);
                }
                b.deliver(a);
            }
            assert !a.active && !b.active;
            assert Arrays.equals(b.saved,data);
            assert a.status.startsWith("Peer verified");
        }

        TransferTest a=new TransferTest(), b=new TransferTest();
        b.accept=false;
        a.engine.send("x",new byte[4],0);
        a.deliver(b);
        b.deliver(a);
        assert !a.engine.busy() && !b.engine.busy() && b.saved==null;

        b.accept=true;
        a.engine.send("x",new byte[4],0);
        a.deliver(b);
        b.deliver(a);
        b.engine.receive(a.sent.remove().replace("AAAAAA","BAAAAA"),1);
        assert b.status.startsWith("Integrity") && b.saved==null;
        b.deliver(a);
        assert !a.engine.busy();

        a.engine.send("x",new byte[32],0);
        a.deliver(b);
        b.deliver(a);
        a.sent.clear();
        a.engine.cancel();
        a.deliver(b);
        assert !b.engine.busy();
        a.engine.send("x",new byte[32],0);
        for (int i=0; i<7; i++) a.retry();
        assert !a.engine.busy() && a.status.contains("paused");
        assert !a.active && !b.active;
        System.out.println("Transfer tests passed");
    }
}
