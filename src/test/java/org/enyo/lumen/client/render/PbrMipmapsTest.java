package org.enyo.lumen.client.render;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import com.mojang.blaze3d.platform.NativeImage;

class PbrMipmapsTest {
    @Test void compilesLabPbrSamplingWithIntegerMipSelection(){
        var materials=new org.enyo.lumen.client.pack.NativeShaderPack.Materials(java.util.Map.of(),true,java.util.Map.of(),null,true,true,"labpbr");
        String source=PbrShader.decorate("#version 450\nin vec2 LumenGeometryUV;layout(location=0) out vec4 scene;void main(){scene=LumenSampleNormal(LumenGeometryUV)+LumenSampleSpecular(LumenGeometryUV);}",materials);
        assertEquals(java.util.Set.of("LumenGeometryUV"),com.mojang.blaze3d.vulkan.glsl.LumenTerrainReflection.inputs(source,1,GeometryProgram.INPUTS));
    }
    @Test void categoricalMetalIdsNeverBecomeAnUnrelatedMetal(){
        int result=PbrMipmaps.blend(0xff10e600,0xff20e600,0x4030e700,0x8040e800,true);
        assertEquals(230,(result>>>8)&255);assertEquals(40,(result>>>16)&255);assertEquals(255,result>>>24);
    }
    @Test void categoricalPorosityAndEmissionChooseAndAverageOnlyTheirOwnCategory(){
        int result=PbrMipmaps.blend(0x00100010,0x40100020,0xff100080,0xff100090,true);
        assertEquals(24,result&255);assertEquals(32,result>>>24);
    }
    @Test void rawNormalChannelsPreserveAuxiliaryDataRatherThanRenormalizingRgb(){
        assertEquals(0x40404040,PbrMipmaps.blend(0,0x80808080,0x40404040,0x40404040,false));
    }
    @Test void narrowMipChainsClampEdgesAndReachOnePixel(){
        try(var image=new NativeImage(1,4,false)){
            for(int y=0;y<4;y++)image.setPixel(0,y,0xff000000|(y*16));
            try(var half=PbrMipmaps.downsample(image,false);var last=PbrMipmaps.downsample(half,false)){
                assertEquals(1,half.getWidth());assertEquals(2,half.getHeight());assertEquals(0xff000018,last.getPixel(0,0));
            }
        }
    }
}
