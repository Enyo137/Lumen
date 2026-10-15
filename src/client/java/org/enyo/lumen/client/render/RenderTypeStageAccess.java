package org.enyo.lumen.client.render;

import net.minecraft.client.renderer.rendertype.RenderSetup;
import org.enyo.lumen.client.render.GeometryStage;

public interface RenderTypeStageAccess {
    RenderSetup lumen$state();
    GeometryStage lumen$stage();
    void lumen$stage(GeometryStage stage);
    int lumen$materialId();
    void lumen$materialId(int id);
}
