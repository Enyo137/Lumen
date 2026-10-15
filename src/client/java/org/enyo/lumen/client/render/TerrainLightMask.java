package org.enyo.lumen.client.render;

/**
 * Lumen stamps material state into the upper bits of terrain light coordinates. Every vertex shader
 * that reads {@code UV2}, vanilla or Lumen, masks them off so lighting is identical with shaders off.
 */
public final class TerrainLightMask {
    private TerrainLightMask(){}
    public static String apply(String source){
        return source.replaceFirst("\\bin\\s+ivec2\\s+UV2\\s*;","$0\n#define UV2 (UV2 & ivec2(255))\n");
    }
}
