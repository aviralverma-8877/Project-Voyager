package org.voyager.radio;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

// One foreground pairing attempt. Only the scanner drives retries.
// Every retry is freshly sealed so PrivateChat can still reject duplicate packets.
final class Pairing {
    private static final int CHALLENGE_LENGTH = 16;
    private static final String PREFIX = "voyager:pair:1:";
    private final PrivateChat setup;
    final boolean host;
    private String challenge;
    private PrivateChat chat;
    private boolean complete;

    private Pairing(PrivateChat setup, boolean host) {
        this.setup = setup;
        this.host = host;
        if (!host) {
            byte[] bytes = new byte[12];
            new SecureRandom().nextBytes(bytes);
            challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        }
    }

    static Pairing start() { return new Pairing(PrivateChat.create(), true); }
    static Pairing scan(String qr) {
        if (!qr.startsWith(PREFIX)) throw new IllegalArgumentException();
        return new Pairing(PrivateChat.fromInvite(qr.substring(PREFIX.length())), false);
    }

    String qr() { return PREFIX + setup.invite(); }
    String group() { return setup.group; }
    PrivateChat result() { return complete ? chat : null; }

    String retry() throws GeneralSecurityException {
        if (host || complete) return null;
        return chat == null ? setup.seal("H" + challenge) : chat.seal("C" + challenge);
    }

    // H = hello, A = answer, C = confirm, D = done. All use the temporary
    // routing group. C and D must authenticate under the new chat key.
    String receive(String group, String packet) throws GeneralSecurityException {
        if (!group().equals(group)) return null;
        if (host) {
            if (chat != null && ("C" + challenge).equals(chat.open(packet))) {
                String done = chat.seal("D" + challenge);
                complete = true;
                return done;
            }
            if (complete) return null;
            String hello = setup.open(packet);
            if (hello == null || !hello.matches("H[A-Za-z0-9_-]{" + CHALLENGE_LENGTH + "}")) return null;
            if (chat == null) {
                challenge = hello.substring(1);
                chat = PrivateChat.create();
            }
            if (!hello.equals("H" + challenge)) return null;
            return setup.seal("A" + challenge + chat.invite());
        }
        if (chat == null) {
            String answer = setup.open(packet);
            if (answer == null || !answer.startsWith("A" + challenge)) return null;
            try { chat = PrivateChat.fromInvite(answer.substring(1 + CHALLENGE_LENGTH)); }
            catch (IllegalArgumentException invalid) { return null; }
            return retry();
        }
        if (("D" + challenge).equals(chat.open(packet))) complete = true;
        return null;
    }
}
