package org.voyager.radio;

import com.google.zxing.*;
import com.google.zxing.common.*;
import com.google.zxing.qrcode.*;

final class PairQr {
    static BitMatrix encode(Pairing host) throws WriterException {
        return new QRCodeWriter().encode(host.qr(), BarcodeFormat.QR_CODE, 512, 512);
    }

    static Pairing decode(byte[] frame, int width, int height) {
        int side = Math.min(width, height);
        LuminanceSource image = new PlanarYUVLuminanceSource(frame, width, height,
                (width-side)/2, (height-side)/2, side, side, false);
        try {
            BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(image));
            return Pairing.scan(new QRCodeReader().decode(bitmap).getText());
        } catch (ReaderException | IllegalArgumentException invalid) {
            return null;
        }
    }
}
