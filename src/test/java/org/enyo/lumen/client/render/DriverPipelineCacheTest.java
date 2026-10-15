package org.enyo.lumen.client.render;
import java.nio.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class DriverPipelineCacheTest {
    @Test void validatesDeviceDriverHeaderAndChecksum(){
        byte[] identity=ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN).putInt(4318).putInt(123).putInt(456).array();
        byte[] payload=ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).putInt(32).putInt(1).putInt(4318).putInt(123).array();
        var stored=DriverPipelineCache.encode(payload,identity);
        assertArrayEquals(payload,DriverPipelineCache.decode(stored,identity));
        byte[] changed=identity.clone();changed[8]++;assertNull(DriverPipelineCache.decode(stored,changed));
        changed=stored.clone();changed[63]++;assertNull(DriverPipelineCache.decode(changed,identity));
        payload[8]++;assertNull(DriverPipelineCache.decode(DriverPipelineCache.encode(payload,identity),identity));
        assertNull(DriverPipelineCache.decode(new byte[3],identity));
    }
}
