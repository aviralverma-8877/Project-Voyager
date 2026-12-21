package org.voyager.radio;

import java.security.*;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import static java.nio.charset.StandardCharsets.UTF_8;

// Setup and chat keys use the same encoding. Only sealed payloads go over SPP.
final class PrivateChat {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder ENCODE = Base64.getUrlEncoder().withoutPadding();
    private final SecretKeySpec key;
    final String group;
    private final LinkedHashSet<String> recent = new LinkedHashSet<>();

    static PrivateChat create() {
        byte[] secret = new byte[16];
        RANDOM.nextBytes(secret);
        return new PrivateChat(secret);
    }

    static PrivateChat fromInvite(String code) {
        if (code.length() != 25) throw new IllegalArgumentException();
        byte[] secret = Base64.getUrlDecoder().decode(code.substring(0,22));
        PrivateChat chat = new PrivateChat(secret);
        if (!chat.invite().equals(code)) throw new IllegalArgumentException();
        return chat;
    }

    private PrivateChat(byte[] secret) {
        key = new SecretKeySpec(secret,"AES");
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(secret);
            // '!' cannot occur in a public group name.
            group = "!" + ENCODE.encodeToString(Arrays.copyOf(hash,9));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    String invite() { return ENCODE.encodeToString(key.getEncoded()) + group.substring(1,4); }

    private Cipher cipher(int mode, byte[] nonce, String domain) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode,key,new GCMParameterSpec(128,nonce));
        c.updateAAD((domain + group).getBytes(UTF_8));
        return c;
    }

    private void remember(String packet) {
        recent.add(packet);
        if (recent.size() > 150) recent.remove(recent.iterator().next());
    }

    String seal(String text) throws GeneralSecurityException { return seal(text,""); }

    String sealTitle(String update) throws GeneralSecurityException {
        return "N:" + group + ":" + seal(update,"title:1:");
    }

    String openTitle(String wire) {
        String prefix = "N:" + group + ":";
        return wire.startsWith(prefix) ? open(wire.substring(prefix.length()),"title:1:") : null;
    }

    String sealLocation(String update) throws GeneralSecurityException { return seal(update,"location:1:"); }
    String openLocation(String packet) { return open(packet,"location:1:"); }

    String sealFile(String frame) throws GeneralSecurityException {
        return "P:" + group + ":" + seal(frame,"file:1:");
    }

    String openFile(String wire) {
        String prefix = "P:" + group + ":";
        return wire.startsWith(prefix) ? open(wire.substring(prefix.length()),"file:1:") : null;
    }

    private String seal(String text, String domain) throws GeneralSecurityException {
        byte[] nonce = new byte[12];
        RANDOM.nextBytes(nonce);
        byte[] body = cipher(Cipher.ENCRYPT_MODE,nonce,domain).doFinal(text.getBytes(UTF_8));
        byte[] packet = Arrays.copyOf(nonce,nonce.length + body.length);
        System.arraycopy(body,0,packet,nonce.length,body.length);
        String encoded = ENCODE.encodeToString(packet);
        remember(encoded);
        return encoded;
    }

    String open(String packet) { return open(packet,""); }

    private String open(String packet, String domain) {
        if (recent.contains(packet) || packet.length() > 251) return null;
        try {
            byte[] raw = Base64.getUrlDecoder().decode(packet);
            if (raw.length <= 28 || !ENCODE.encodeToString(raw).equals(packet)) return null;
            byte[] text = cipher(Cipher.DECRYPT_MODE,Arrays.copyOf(raw,12),domain)
                    .doFinal(raw,12,raw.length-12);
            remember(packet);
            return new String(text,UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException invalid) {
            return null;
        }
    }
}
