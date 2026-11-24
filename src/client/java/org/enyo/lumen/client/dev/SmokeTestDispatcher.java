package org.enyo.lumen.client.dev;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** One Fabric test phase per launch avoids racing through unrelated empty test entrypoints. */
public final class SmokeTestDispatcher implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context){
        if(Boolean.getBoolean("lumen.droppedItemSmokeTest"))new DroppedItemSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.vegetationSmokeTest"))new VegetationSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.shaderLoadingSmokeTest"))new ShaderLoadingSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.keyBindingsSmokeTest"))new KeyBindingsSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.framerateCeilingSmokeTest"))new FramerateCeilingSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.packMatrixSmokeTest"))new PackMatrixSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.distantHorizonsSmokeTest"))new DistantHorizonsSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.solasSmokeTest")||IrisReference.ACTIVE)new SolasWorldSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.engineSmokeTest"))new EngineWorldSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.immediateRenderingSmokeTest"))new ImmediateRenderingSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.waterSmokeTest"))new WaterWorldSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.computeSmokeTest"))new ComputeWorldSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.pbrSmokeTest"))new PbrWorldSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.geometrySmokeTest"))new GeometryWorldSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.shadowSmokeTest")){new ShadowWorldSmokeTest().runTest(context);new AdvancedShadowSmokeTest().runTest(context);}
        else if(Boolean.getBoolean("lumen.guiSmokeTest"))new GuiSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.terrainSmokeTest"))new TerrainWorldSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.crowdSmokeTest"))new CrowdSmokeTest().runTest(context);
        else if(Boolean.getBoolean("lumen.realWorldBench"))new RealWorldPackBench().runTest(context);
    }
}
