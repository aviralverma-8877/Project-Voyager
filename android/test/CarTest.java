package org.voyager.radio;

import java.nio.*;

public final class CarTest {
    public static void main(String[] args) throws Exception {
        ChatBook book = new ChatBook();
        ChatBook.Room general = book.join(""), group = book.join("Trail");
        ChatBook.Room peer = book.joinPrivate(PrivateChat.create());
        assert general.canSendVoice() && peer.canSendVoice();
        assert !group.canSendVoice();
        assert !general.carId.equals(group.carId);
        assert book.join("Trail").carId.equals(group.carId);
        book.rooms.remove(group.name);
        assert !book.join("Trail").carId.equals(group.carId);

        byte[] input = new byte[CarAudio.LIMIT];
        ByteBuffer.wrap(input).order(ByteOrder.LITTLE_ENDIAN)
            .putShort((short)32000).putShort((short)30000)
            .putShort((short)-32000).putShort((short)-30000);
        byte[] output = CarAudio.narrowband(input,input.length);
        assert output.length == 160000;
        ByteBuffer samples = ByteBuffer.wrap(output).order(ByteOrder.LITTLE_ENDIAN);
        assert samples.getShort() == 31000 && samples.getShort() == -31000;
        assert CarAudio.narrowband(input,639).length == 0;
        assert CarAudio.narrowband(input,1279).length == 320;
        System.out.println("Car voice routing, room identity and PCM conversion passed");
    }
}
