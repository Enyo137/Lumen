package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import java.util.Optional;

public final class TranslucentShader {
    private static final ThreadLocal<Boolean> building=ThreadLocal.withInitial(()->false);
    private TranslucentShader() { }
    public static boolean independentBlendBuild() { return building.get()&&VulkanPackRenderer.isVulkan(); }
    public static com.mojang.renderpearl.api.pipeline.RenderPipeline build(com.mojang.renderpearl.api.pipeline.RenderPipeline.Builder builder) {
        if(building.get())throw new IllegalStateException("Nested independent blend build.");
        building.set(true);try{return builder.build();}finally{building.remove();}
    }
    public static Optional<BlendFunction> blend(String mode) {
        return switch(mode) {
            case "replace"->Optional.empty();
            case "add"->Optional.of(BlendFunction.ADDITIVE);
            case "alpha"->Optional.of(BlendFunction.TRANSLUCENT);
            case "premultiplied"->Optional.of(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA);
            case "revealage"->Optional.of(new BlendFunction(BlendFactor.ZERO,BlendFactor.ONE_MINUS_SRC_COLOR));
            default->throw new IllegalArgumentException("Unknown translucent blend: "+mode);
        };
    }
    public static String decorate(String source,boolean surface) {
        var version=java.util.regex.Pattern.compile("(?m)^\\h*#version\\h+\\d+[^\\r\\n]*").matcher(source);
        if(!version.find())throw new IllegalArgumentException("Translucent fragments need a version line.");
        return source.substring(0,version.end())+"\n#define LUMEN_TRANSLUCENT_SURFACE "+(surface?1:0)+"\n"+"""
                uniform sampler2D LumenOpaqueColor;
                uniform sampler2D LumenOpaqueDepth;
                vec3 LumenUnproject(vec2 uv,float depth,mat4 inverseProjection) {
                    vec4 p=inverseProjection*vec4(uv*2.0-1.0,depth,1.0);
                    return p.xyz / (abs(p.w)>1e-8 ? p.w : 1e-8);
                }
                vec3 LumenBeerLambert(vec3 absorption,float distance) { return exp(-max(absorption,vec3(0.0))*max(distance,0.0)); }
                float LumenWaterFresnel(float cosTheta,float f0) { return f0+(1.0-f0)*pow(1.0-clamp(cosTheta,0.0,1.0),5.0); }
                float LumenOitWeight(float alpha,float reverseDepth) { return clamp(0.1+alpha*8.0,0.1,8.0)*clamp(0.1+reverseDepth*8.0,0.1,8.0); }
                vec4 LumenOitAccumulate(vec3 color,float alpha,float reverseDepth) { float a=clamp(alpha,0.0,1.0); return vec4(color*a,a)*LumenOitWeight(a,reverseDepth); }
                """+source.substring(version.end());
    }
}
