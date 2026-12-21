package org.voyager.radio;

import java.io.*;
import java.security.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

// One stop-and-wait transfer per phone. All calls run on the same event loop.
final class Transfer {
    static final int LIMIT = 4 * 1024 * 1024, CHUNK = 144;
    interface Host {
        void write(String frame);
        void offer(String id, String name, int size);
        void status(String text);
        void active(boolean running);
        void ready(File file, String name);
        default void verified(String name) {}
    }
    // 251 bytes less JSON (11), route (16), Base64 and GCM (28 raw)
    // leaves 140 ASCII bytes for a transfer frame including its offset.
    private final PrivateChat secret;
    private final int chunk;
    private final Host host;
    private final File dir;
    private String id, peer, name, hash, last, completed, rejected;
    private int size, offset, start, retries;
    private long since, deadline;
    private byte[] source;
    private File partial;
    private boolean waiting;

    Transfer(Host host, File dir) { this(host,dir,null); }
    Transfer(Host host, File dir, PrivateChat secret) {
        this.host = host;
        this.dir = dir;
        this.secret = secret;
        chunk = secret == null ? CHUNK : 84;
    }
    boolean busy() { return id != null; }
    private static String token() { return UUID.randomUUID().toString().substring(0, 8); }
    private static String encode(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }
    private static byte[] decode(String s) { return Base64.getUrlDecoder().decode(s); }
    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }

    static String clean(String name) {
        String s = name.replaceAll("[^a-zA-Z0-9._ -]", "_").replaceFirst("^[. ]+", "");
        if (s.isEmpty()) return "download.bin";
        return s.length() <= 72 ? s : s.substring(s.length()-72);
    }

    void send(String filename, byte[] bytes, long now) {
        if (busy() || bytes.length > LIMIT) throw new IllegalStateException();
        id = token();
        name = clean(filename);
        if (secret != null && name.length() > 54) name = clean(name.substring(name.length()-54));
        source = bytes;
        size = bytes.length;
        offset = start = 0;
        since = now;
        host.active(true);
        host.status("Waiting for acceptance: " + name);
        transmit("O:"+id+":"+size+":"+encode(digest().digest(bytes))+":"+encode(name.getBytes(UTF_8)), now);
    }

    private void write(String frame) {
        try {
            // Reseal retries with fresh nonces so authenticated duplicates can be dropped.
            String wire = secret == null ? frame : secret.sealFile(frame);
            if (wire.length() > 240) { pause("Transfer frame too large"); return; }
            host.write(wire);
        } catch (GeneralSecurityException e) { pause("Cannot encrypt transfer"); }
    }

    private void transmit(String frame, long now) {
        last = frame;
        retries = 0;
        deadline = now + (peer == null ? 20000 : 7000);
        write(frame);
    }

    void tick(long now) {
        if (!busy() || now < deadline) return;
        if (source == null || ++retries > 6) {
            pause("Transfer paused. Reoffer the same file to resume.");
            return;
        }
        deadline = now + (peer == null ? 20000 : 7000);
        write(last);
    }

    void pause(String reason) {
        if (!busy()) return;
        if (!waiting) host.active(false);
        id = peer = last = null;
        partial = null;
        source = null;
        waiting = false;
        host.status(reason);
    }

    void cancel() {
        if (!busy()) return;
        rejected = id;
        write("X:"+id+(peer == null ? "" : ":"+peer));
        pause("Transfer cancelled");
    }

    void answer(String session, boolean accept, long now) {
        if (!waiting || !session.equals(id)) return;
        if (!accept) { cancel(); return; }
        waiting = false;
        host.active(true);
        peer = token();
        partial = new File(dir, (secret == null ? "" : secret.group + "-") + hash + ".part");
        offset = (int)partial.length();
        if (offset > size || (offset != size && offset % chunk != 0)) {
            if (!partial.delete()) { pause("Cannot reset partial file"); return; }
            offset = 0;
        }
        since = now;
        start = offset;
        acknowledge(now);
    }

    private void progress(long now) {
        double rate = (offset-start)*1000.0 / Math.max(1,now-since);
        host.status(String.format(Locale.US,"%s %s   %d%%   %.0f B/s   %s",
            source == null ? "Receiving" : "Sending", name, offset*100/Math.max(1,size),rate,
            rate > 0 ? (long)Math.ceil((size-offset)/rate)+" s left" : "Estimating"));
    }

    private void acknowledge(long now) {
        deadline = now + 120000;
        if (offset < size) {
            progress(now);
            write("A:"+id+":"+peer+":"+offset);
            return;
        }
        try {
            if (size == 0) partial.createNewFile();
            MessageDigest md = digest();
            try (InputStream in = new FileInputStream(partial)) {
                byte[] buf = new byte[8192];
                for (int n; (n=in.read(buf)) != -1;) md.update(buf,0,n);
            }
            if (!encode(md.digest()).equals(hash)) {
                partial.delete();
                write("X:"+id+":"+peer);
                pause("Integrity check failed. Send again.");
                return;
            }
            completed = id+":"+peer;
            write("F:"+completed);
            File verified = partial;
            pause("Verified " + name);
            host.ready(verified,name);
        } catch (IOException e) { pause("Cannot verify file"); }
    }

    void receive(String frame, long now) {
        if (secret != null) {
            frame = secret.openFile(frame);
            if (frame == null) return;
        } else if (frame.startsWith("P:")) return;
        String[] f = frame.split(":",-1);
        if (f.length < 2 || !f[1].matches("[a-f0-9]{8}")) return;
        String op = f[0], session = f[1];
        try {
            if ("O".equals(op) && f.length == 5) {
                if (session.equals(rejected)) { write("X:"+session); return; }
                if (session.equals(id) && partial != null) { acknowledge(now); return; }
                if (completed != null && completed.startsWith(session+":")) { write("F:"+completed); return; }
                if (!f[3].matches("[A-Za-z0-9_-]{43}") || f[4].length()>96) return;
                int length = Integer.parseInt(f[2]);
                if (length < 0 || length > LIMIT) return;
                String incoming = clean(new String(decode(f[4]), UTF_8));
                if (busy()) {
                    if (partial == null || !f[3].equals(hash) || length != size) return;
                    // The sender may have reconnected before our inactivity timeout.
                    pause("New offer for interrupted transfer");
                }
                name = incoming;
                size = length;
                hash = f[3];
                id = session;
                waiting = true;
                deadline = now + 120000;
                host.offer(id,name,size);
                return;
            }
            if ("D".equals(op) && f.length == 5 && (session+":"+f[2]).equals(completed)) {
                write("F:"+completed);
                return;
            }
            if (!session.equals(id)) return;
            if ("X".equals(op)) {
                if (peer == null || (f.length == 3 && peer.equals(f[2])))
                    pause("Peer declined or cancelled");
                return;
            }
            // A different receiver was selected for this offer.
            if ("D".equals(op) && f.length == 5 && source == null && !f[2].equals(peer)) {
                pause("Another phone accepted the transfer");
                return;
            }
            if (f.length < 3 || !f[2].matches("[a-f0-9]{8}") || (peer != null && !peer.equals(f[2]))) return;
            if (source != null) {
                if ("F".equals(op)) {
                    if (peer == null || offset+chunk >= size) {
                        pause("Peer verified " + name);
                        host.verified(name);
                    }
                    return;
                }
                if (!"A".equals(op) || f.length != 4) return;
                int next = Integer.parseInt(f[3]);
                if (next < 0 || next >= size || next % chunk != 0 ||
                    (peer != null && next != offset + chunk)) return;
                if (peer == null) { start = next; since = now; }
                peer = f[2];
                offset = next;
                progress(now);
                byte[] data = Arrays.copyOfRange(source,offset,Math.min(size,offset+chunk));
                transmit("D:"+id+":"+peer+":"+offset+":"+encode(data),now);
            } else if (partial != null && "D".equals(op) && f.length == 5) {
                if (Integer.parseInt(f[3]) == offset) {
                    byte[] data = decode(f[4]);
                    if (data.length != Math.min(chunk,size-offset)) return;
                    try (FileOutputStream out = new FileOutputStream(partial,true)) { out.write(data); }
                    offset += data.length;
                }
                acknowledge(now);
            }
        } catch (IllegalArgumentException ignored) {
            // Malformed frames never advance the transfer.
        } catch (IOException e) { pause("Cannot write partial file"); }
    }
}
