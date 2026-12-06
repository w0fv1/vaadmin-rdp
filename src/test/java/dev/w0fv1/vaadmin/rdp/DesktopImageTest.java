package dev.w0fv1.vaadmin.rdp;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DesktopImageTest {
    @Test void snapshotsKeepTheirPixelsAfterLaterUpdates() throws Exception {
        DesktopImage desktop = new DesktopImage(1, 1);
        assertNull(desktop.snapshotAfter(0));
        desktop.bitmap(pixel(0x00ff0000));
        DesktopImage.Snapshot first = desktop.snapshotAfter(0);
        assertNotNull(first);
        desktop.bitmap(pixel(0x0000ff00));
        DesktopImage.Snapshot second = desktop.snapshotAfter(first.revision());
        assertNotNull(second);
        assertEquals(0xffff0000, first.image().getRGB(0, 0));
        assertEquals(0xff00ff00, second.image().getRGB(0, 0));
        assertNull(desktop.snapshotAfter(second.revision()));
    }

    private static ByteBuffer pixel(int rgb) {
        ByteBuffer packet = ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN);
        packet.putShort((short) 1).putShort((short) 1);
        packet.putLong(0);
        packet.putShort((short) 1).putShort((short) 1).putShort((short) 24);
        packet.putShort((short) 0).putShort((short) 4);
        packet.putInt(rgb);
        return packet.flip();
    }
}
