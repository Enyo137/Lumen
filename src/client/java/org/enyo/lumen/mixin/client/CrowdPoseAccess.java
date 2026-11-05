package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PoseStack.Pose.class)
public interface CrowdPoseAccess {
    @Accessor("trustedNormals") boolean lumenCrowd$trustedNormals();
}
