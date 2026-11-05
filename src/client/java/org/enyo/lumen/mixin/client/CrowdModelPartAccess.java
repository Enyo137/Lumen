package org.enyo.lumen.mixin.client;

import java.util.List;
import java.util.Map;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ModelPart.class)
public interface CrowdModelPartAccess {
    @Accessor("cubes") List<ModelPart.Cube> lumenCrowd$cubes();
    @Accessor("children") Map<String, ModelPart> lumenCrowd$children();
}
