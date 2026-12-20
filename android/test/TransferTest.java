package org.voyager.radio;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

public class TransferTest implements Transfer.Host {
    final File dir = Files.createTempDirectory("voyager").toFile();
    Transfer engine = new Transfer(this,dir);
    final Queue<String> sent = new ArrayDeque<>();
    boolean accept = true;
    String status;
    byte[] saved;
    long now;

    TransferTest() throws IOException { dir.deleteOnExit(); }
    public void write(String frame) {
        assert frame.length()+11 <= 251;
        sent.add(frame);
    }
    public void offer(String id,String name,int size) {
        assert !name.contains("/");
        engine.answer(id,accept,now);
    }
    public void status(String text) { status=text; }
    public void ready(File file,String name) {
        try {
            saved = Files.readAllBytes(file.toPath());
            Files.delete(file.toPath());
        } catch (IOException e) { throw new AssertionError(e); }
    }
    void deliver(TransferTest other) { other.engine.receive(sent.remove(),++other.now); }
    void retry() { engine.tick(now+=25000); }

    public static void main(String[] args) throws Exception {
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
        System.out.println("Transfer tests passed");
    }
}
