package org.voyager.radio;

import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.BarcodeFormat;
import java.util.Arrays;

public class PairingTest {
    // Simulate a sideways QR centered in a landscape camera luminance plane.
    static Pairing scan(BitMatrix qr) {
        byte[] frame = new byte[800 * 600];
        Arrays.fill(frame,(byte)255);
        for (int y=0; y<512; y++) for (int x=0; x<512; x++)
            if (qr.get(x,y)) frame[(x+44)*800+144+511-y] = 0;
        return PairQr.decode(frame,800,600);
    }

    static String onAir(String data, Pairing pair) {
        assert data != null && !data.contains(pair.qr().substring(15));
        // Firmware envelope with a 32-byte sender name, escaped inner JSON.
        String frame = "{\"data\":\"{\\\"pack_type\\\":\\\"msg\\\",\\\"data\\\":\\\"" + data
                + "\\\",\\\"group\\\":\\\"" + pair.group() + "\\\"}\",\"mac\":\"54:43:B2:16:E8:EC\","
                + "\"name\":\"12345678901234567890123456789012\"}";
        assert frame.length() <= 251;
        return data;
    }

    public static void main(String[] args) throws Exception {
        Pairing a = Pairing.start(), b = scan(PairQr.encode(a));
        assert b != null && b.group().equals(a.group());
        assert scan(new QRCodeWriter().encode("unrelated",BarcodeFormat.QR_CODE,512,512)) == null;
        assert PairQr.decode(new byte[640*480],640,480) == null;
        String g = a.group();
        String hello = onAir(b.retry(),b);
        assert a.receive("unrelated",hello) == null;
        assert a.receive(g,"forged") == null;
        String answer = onAir(a.receive(g,hello),a);
        assert a.receive(g,hello) == null;
        Pairing other = Pairing.scan(a.qr());
        assert a.receive(g,other.retry()) == null;
        assert other.receive(g,answer) == null;
        assert a.result() == null && b.result() == null;
        // Drop answer, then drop confirm, then drop the final response.
        String confirm = onAir(b.receive(g,a.receive(g,b.retry())),b);
        assert b.receive(g,confirm) == null;
        assert a.result() == null && b.result() == null;
        String done = onAir(a.receive(g,b.retry()),a);
        assert a.result() != null && b.result() == null;
        assert !done.contains(a.result().invite());
        assert b.receive(g,"invalid") == null && b.result() == null;
        b.receive(g,a.receive(g,b.retry()));
        assert b.result() != null && b.retry() == null;
        assert a.result().group.equals(b.result().group) && !g.equals(a.result().group);
        assert "Hello".equals(b.result().open(a.result().seal("Hello")));
        assert "Reply".equals(a.result().open(b.result().seal("Reply")));
        assert Pairing.start().receive(g,hello) == null;
        System.out.println("QR scan, pairing, lost packets and bidirectional chat passed");
    }
}
