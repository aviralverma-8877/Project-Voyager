package org.voyager.radio;

import java.nio.*;

final class CarAudio {
    static final int LIMIT = 16000 * 2 * 10;
    static final int FRAME = 320; // 20 ms at 8 kHz, mono signed PCM16

    // Average adjacent 16 kHz samples, keeping complete AMR frames only.
    static byte[] narrowband(byte[] input, int length) {
        ByteBuffer source = ByteBuffer.wrap(input,0,length).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer output = ByteBuffer.allocate(length/(2*FRAME)*FRAME).order(ByteOrder.LITTLE_ENDIAN);
        while (output.hasRemaining()) output.putShort((short)((source.getShort()+source.getShort())/2));
        return output.array();
    }
}
