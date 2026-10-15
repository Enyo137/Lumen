package org.enyo.lumen.client.render;

import org.enyo.lumen.client.pack.NativeShaderPack;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StorageShaderCacheTest {
    @Test void cachesByLivePackIdentityAndReleasesOnlyThatPack(){
        var first=new NativeShaderPack("cache","cache","vertex","fragment");
        var equal=new NativeShaderPack("cache","cache","vertex","fragment");
        assertEquals(first,equal);
        var firstViews=StorageShader.imageViews(first);
        var equalViews=StorageShader.imageViews(equal);
        assertSame(firstViews,StorageShader.imageViews(first));
        assertNotSame(firstViews,equalViews);
        StorageShader.releaseImageViews(first);
        assertNotSame(firstViews,StorageShader.imageViews(first));
        assertSame(equalViews,StorageShader.imageViews(equal));
        StorageShader.releaseImageViews(first);StorageShader.releaseImageViews(equal);
    }
}
