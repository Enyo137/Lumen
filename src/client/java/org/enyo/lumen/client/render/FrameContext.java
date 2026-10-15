package org.enyo.lumen.client.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.GameRenderState;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector4f;
import org.joml.Vector2f;

/** Snapshot of the actual extracted world camera, taken before postprocessing. */
public record FrameContext(Matrix4f projection, Matrix4f view, Vector3d camera, String dimension,
        Object worldIdentity, long gameTicks, float rain, float thunder, float sunAngle, float moonAngle,
        float starAngle, int moonPhase, int skyColor, float starBrightness,
        Vector4f fogColor, Vector4f fogDistances, float farPlane, int fluid, Vector2f jitter,
        Vector4f nativeEffects,org.joml.Vector3f endFlashDirection,Matrix4f baseProjection) {
    public FrameContext(Matrix4f projection,Matrix4f view,Vector3d camera,String dimension,Object worldIdentity,long gameTicks,
            float rain,float thunder,float sunAngle,float moonAngle,float starAngle,int moonPhase,int skyColor,float starBrightness,
            Vector4f fogColor,Vector4f fogDistances,float farPlane,int fluid,Vector2f jitter,Vector4f nativeEffects,org.joml.Vector3f endFlashDirection){
        this(projection,view,camera,dimension,worldIdentity,gameTicks,rain,thunder,sunAngle,moonAngle,starAngle,moonPhase,skyColor,starBrightness,
            fogColor,fogDistances,farPlane,fluid,jitter,nativeEffects,endFlashDirection,new Matrix4f(projection));
    }
    /** Preserve native clip coordinates while presenting Iris's perspective/view split. */
    public Matrix4f legacyView(){return new Matrix4f(baseProjection).invert().mul(projection).mul(view);}
    public FrameContext(Matrix4f projection,Matrix4f view,Vector3d camera,String dimension,Object worldIdentity,long gameTicks,
            float rain,float thunder,float sunAngle,float moonAngle,float starAngle,int moonPhase,int skyColor,float starBrightness,
            Vector4f fogColor,Vector4f fogDistances,float farPlane,int fluid,Vector2f jitter){
        this(projection,view,camera,dimension,worldIdentity,gameTicks,rain,thunder,sunAngle,moonAngle,starAngle,moonPhase,skyColor,starBrightness,
                fogColor,fogDistances,farPlane,fluid,jitter,new Vector4f(),new org.joml.Vector3f());
    }
    /** 26.3 stores the sky color as floats; Lumen's uniforms keep the packed ARGB value. */
    private static int packColor(org.joml.Vector3fc color) {
        if (color == null) return 0xFF000000;
        return 0xFF000000 | channel(color.x()) << 16 | channel(color.y()) << 8 | channel(color.z());
    }
    private static int channel(float value) { return Math.round(Math.clamp(value, 0f, 1f) * 255f); }
    public static FrameContext capture(Minecraft client, GameRenderState state, float partialTick) {
        var camera = state.levelRenderState.cameraRenderState;
        var sky = state.levelRenderState.skyRenderState;
        String dimension = client.level == null ? "lumen:none" : client.level.dimension().identifier().toString();
        int fluid = switch (camera.fogType.name()) { case "WATER" -> 1; case "LAVA" -> 2; case "POWDER_SNOW" -> 3; default -> 0; };
        return new FrameContext(new Matrix4f(camera.projectionMatrix), new Matrix4f(camera.viewRotationMatrix),
                new Vector3d(camera.pos.x, camera.pos.y, camera.pos.z), dimension, client.level,
                state.levelRenderState.gameTime, client.level == null ? 0 : client.level.getRainLevel(partialTick),
                client.level == null ? 0 : client.level.getThunderLevel(partialTick), sky.sunAngle, sky.moonAngle,
                sky.starAngle, sky.moonPhase.ordinal(), packColor(sky.skyColor), sky.starBrightness,
                new Vector4f(camera.fogData.color), new Vector4f(camera.fogData.environmentalStart, camera.fogData.environmentalEnd,
                camera.fogData.renderDistanceStart, camera.fogData.renderDistanceEnd), camera.depthFar, fluid, new Vector2f(),
                new Vector4f(state.lightmapRenderState.nightVisionEffectIntensity,state.lightmapRenderState.darknessEffectScale,sky.endFlashIntensity,state.levelRenderState.cloudHeight),
                new org.joml.Vector3f(0,100,0).rotateX((float)Math.toRadians(-90-sky.endFlashXAngle)).rotateY((float)Math.toRadians(180-sky.endFlashYAngle)));
    }

    public static FrameContext empty() {
        return new FrameContext(new Matrix4f(), new Matrix4f(), new Vector3d(), "lumen:smoke", null,
                0, 0, 0, 0, 0, 0, 0, 0, 0, new Vector4f(), new Vector4f(), 64, 0, new Vector2f());
    }

    int dimensionId() { return switch (dimension) { case "minecraft:overworld" -> 0; case "minecraft:the_nether" -> -1; case "minecraft:the_end" -> 1; default -> 2; }; }
}
