package org.enyo.lumen.client.render;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VegetationRenderingTest {
    @Test void coverageIncludesTransparentBorderAndHandlesOnePixelMips(){
        assertEquals(0,VegetationCoverage.coverage(new float[]{0},1,1,.1));
        assertEquals(1,VegetationCoverage.coverage(new float[]{1},1,1,.5));
        assertEquals(.5,VegetationCoverage.coverage(new float[]{0,1},2,1,.5));
    }
    @Test void fittingDoesNotIncreaseCombinedCoverageError(){
        float[] base=new float[256];
        for(int y=3;y<10;y++)for(int x=4;x<12;x++)base[y*16+x]=1;
        for(int y=10;y<16;y++)base[y*16+8]=1;
        double low=VegetationCoverage.coverage(base,16,16,.1),high=VegetationCoverage.coverage(base,16,16,.5);
        float[] mean=VegetationCoverage.downsample(base,16,16),fit=VegetationCoverage.fit(mean,8,8,low,high);
        for(int i=0;i<mean.length;i++)mean[i]=Math.round(mean[i]*255)/255f;
        double before=Math.abs(VegetationCoverage.coverage(mean,8,8,.1)-low)+Math.abs(VegetationCoverage.coverage(mean,8,8,.5)-high);
        double after=Math.abs(VegetationCoverage.coverage(fit,8,8,.1)-low)+Math.abs(VegetationCoverage.coverage(fit,8,8,.5)-high);
        assertTrue(after<=before);
        assertTrue(Math.abs(VegetationCoverage.coverage(fit,8,8,.1)-low)<=Math.abs(VegetationCoverage.coverage(mean,8,8,.1)-low));
        assertTrue(Math.abs(VegetationCoverage.coverage(fit,8,8,.5)-high)<=Math.abs(VegetationCoverage.coverage(mean,8,8,.5)-high));assertEquals(0,fit[0]);assertEquals(1,base[4*16+5]);
    }
    @Test void earlyRejectionUsesExistingSampleAndPreservesLateTest(){
        String source="void lumen_original_main(){vec4 albedo=texture(u_BlockTex,uv);lumen_legacyOutput0=vec4(pow(albedo.rgb,vec3(2.2)),albedo.a);}\nvoid main(){lumen_original_main();if(!(lumen_legacyOutput0.a>0.1))discard;}";
        String result=EarlyAlphaRejection.apply(source,">",.1f);
        assertTrue(result.contains("uv);if(!(albedo.a>0.1))discard;"));
        assertEquals(1,result.split("texture\\(",-1).length-1);
        assertTrue(result.endsWith("if(!(lumen_legacyOutput0.a>0.1))discard;}"));
        for(String unsafe:new String[]{"dFdx(albedo.rgb)","texture(other,uv).rgb","lighting(albedo.rgb)","albedo.rgb++"}) {
            String changed=source.replace("pow(albedo.rgb,vec3(2.2))",unsafe);
            assertEquals(changed,EarlyAlphaRejection.apply(changed,">",.1f));
        }
        assertEquals(source,EarlyAlphaRejection.apply(source,"never",.1f));
        String macro="#define pow(a,b) hiddenSideEffect(a,b)\\n".replace("\\n","\n")+source;assertEquals(macro,EarlyAlphaRejection.apply(macro,">",.1f));
    }
    @Test void earlyRejectionWorksThroughRealLegacyTranslation(@org.junit.jupiter.api.io.TempDir java.nio.file.Path root)throws Exception{
        var shaders=java.nio.file.Files.createDirectories(root.resolve("pack/shaders"));
        String vertex="#version 130\nvarying vec2 uv;void main(){uv=gl_MultiTexCoord0.xy;gl_Position=ftransform();}";
        String fragment="#version 130\nvarying vec2 uv;uniform sampler2D texture;void main(){vec4 albedo=texture2D(texture,uv);gl_FragColor=vec4(pow(albedo.rgb,vec3(2.2)),albedo.a);}";
        for(String name:java.util.List.of("final","gbuffers_terrain")){
            java.nio.file.Files.writeString(shaders.resolve(name+".vsh"),vertex);java.nio.file.Files.writeString(shaders.resolve(name+".fsh"),fragment);
        }
        var pack=new org.enyo.lumen.client.pack.ShaderPackRepository(root).load("pack");
        String source=new LegacyDraw(pack,"gbuffers_terrain",pack.terrain().outputs(),true,false,-1,10).fragmentSource();
        assertTrue(source.contains("if(!(albedo.a>0.1))discard;"),source);
        try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var compiled=compiler.createIntermediary("early alpha",source,com.mojang.renderpearl.api.pipeline.ShaderType.FRAGMENT)){assertNotNull(compiled);}
    }
    @Test void unknownPacksUseVanillaMipsAndOptInIsExplicit(@org.junit.jupiter.api.io.TempDir java.nio.file.Path root)throws Exception{
        assertTrue(VegetationPackPolicy.supports(root,""));assertFalse(VegetationPackPolicy.supports(root,"missing"));
        java.nio.file.Files.createDirectories(root.resolve("pack/shaders"));
        java.nio.file.Files.writeString(root.resolve("pack/shaders/shaders.properties"),"alphaTest.gbuffers_terrain=GREATER 0.1\n");
        assertFalse(VegetationPackPolicy.supports(root,"pack"));
        java.nio.file.Files.writeString(root.resolve("pack/shaders/shaders.properties"),"lumen.vegetationCoverage=dual-cutoff\n");
        assertTrue(VegetationPackPolicy.supports(root,"pack"));assertFalse(VegetationPackPolicy.supports(root,"../outside"));
    }
    @Test void tangentSpecializationRemovesReconstruction(){
        String source=LegacyMeshAttributes.source(com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK,false,false);
        assertFalse(source.contains("determinant"));assertFalse(source.contains("inversesqrt(area)")&&source.contains("lengthSquared"));
        assertTrue(source.contains("vec4(0)"));assertTrue(source.contains("lumen_quadState"));
    }
    @Test void frameSheetsKeepBaseRgbIsolationAndPartialAlpha(){
        try(var base=new com.mojang.blaze3d.platform.NativeImage(16,4,false);var mip=new com.mojang.blaze3d.platform.NativeImage(8,2,false)){
            for(int y=0;y<4;y++)for(int x=0;x<16;x++)base.setPixel(x,y,x<8?0x00010203:0xff040506);
            for(int y=0;y<2;y++)for(int x=0;x<8;x++)mip.setPixel(x,y,x<4?0x99654321:0xff654321);
            var images=new com.mojang.blaze3d.platform.NativeImage[]{base,mip};
            assertEquals(2,VegetationMipmaps.correct(images,8,4));
            for(int y=0;y<2;y++)for(int x=0;x<8;x++)assertEquals(x<4?0x00654321:0xff654321,mip.getPixel(x,y));
            assertEquals(0x00010203,base.getPixel(0,0));assertEquals(0xff040506,base.getPixel(15,3));
            int[] first=mip.getPixels();VegetationMipmaps.correct(images,8,4);assertArrayEquals(first,mip.getPixels());
            mip.setPixel(4,0,0x40654321);VegetationMipmaps.correct(images,8,4);assertEquals(0x40654321,mip.getPixel(4,0));
            base.setPixel(8,0,0x80040506);mip.setPixel(4,0,0x80654321);
            VegetationMipmaps.correct(images,8,4);assertEquals(0x80654321,mip.getPixel(4,0));
        }
    }
    @Test void compiledTangentWorkIsReducedOrAlreadyEliminated()throws Exception {
        int[] words=new int[2];
        try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler()) {
            for(int i=0;i<2;i++) {
                String source="#version 450\n"+LegacyMeshAttributes.source(com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK,false,i==0)+"\nvoid main(){LumenQuadAttributes q=lumen_quadAttributes();gl_Position=vec4(q.normal+q.center,1);}";
                try(var compiled=compiler.createIntermediary("quad work "+i,source,com.mojang.renderpearl.api.pipeline.ShaderType.VERTEX)){words[i]=compiled.spirv().remaining()/4;}
            }
        }
        System.out.println("Quad reconstruction SPIR-V words: full="+words[0]+", no tangent="+words[1]);
        assertTrue(words[1]<=words[0]);
    }
    @Test void nativeCullingDefaultsOffAndPreservesOriginalMain(){
        assertTrue(VegetationCulling.compatibleStages(java.util.List.of("gbuffers_terrain.vsh","shadow.fsh")));
        assertFalse(VegetationCulling.compatibleStages(java.util.List.of("gbuffers_terrain.vsh","shadow.gsh")));
        int previous=VegetationOptions.distance;
        try {
            String source="vec3 _get_draw_translation(uint id){return vec3(0); }void main(){_vert_init();vec3 p=u_RegionOffset;}";
            VegetationOptions.distance=0;assertEquals(source,VegetationCulling.nativeVertex(source));
            VegetationOptions.distance=96;String result=VegetationCulling.nativeVertex(source);
            assertTrue(result.contains("128u"));assertTrue(result.contains("96.0"));
            assertEquals(result,VegetationCulling.nativeVertex(result));
            assertEquals(source,VegetationCulling.withoutNativeRejection(result));
            assertEquals("void main(){}",VegetationCulling.nativeVertex("void main(){}"));
        } finally {VegetationOptions.distance=previous;}
    }
}
