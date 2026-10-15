package org.enyo.lumen.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PbrImagesTest {
    @Test void encodesEveryIdByteAndPresenceFlagsWithoutChangingNeighbours() {
        try(var images=new PbrTextures.Images(4,4);var normal=new NativeImage(1,1,false);var specular=new NativeImage(1,1,false)) {
            normal.setPixel(0,0,0xffcc80e6);specular.setPixel(0,0,0xff4080c0);
            PbrTextures.paint(images,1,1,2,2,0xabcdef,normal,specular);
            int color=images.ids.getPixel(1,1);
            int id=((color>>>16)&255)|(((color>>>8)&255)<<8)|((color&255)<<16);
            assertEquals(0xabcdef,id);assertEquals(3,color>>>24);
            assertEquals(0,images.ids.getPixel(0,0));
            assertEquals(0xffcc80e6,images.normal.getPixel(2,2));
            assertEquals(0xff4080c0,images.specular.getPixel(2,2));
            assertEquals(0xff8080ff,images.normal.getPixel(3,3));
        }
    }
    @Test void unmappedDefaultsHaveFlatNormalsAndZeroPresenceFlags() {
        try(var images=new PbrTextures.Images(2,2)) {
            assertEquals(0,images.ids.getPixel(0,0));assertEquals(0xff8080ff,images.normal.getPixel(0,0));assertEquals(0,images.specular.getPixel(0,0));
        }
    }
}
