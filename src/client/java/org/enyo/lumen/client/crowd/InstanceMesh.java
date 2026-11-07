package org.enyo.lumen.client.crowd;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import net.minecraft.resources.Identifier;

/** Static geometry drawn once per instance, with ACTORBOT_STRIDE texels of instance data each. */
interface InstanceMesh {
    GpuBuffer vertices();

    int indexCount();

    /** Texels of instance data per instance. */
    int stride();

    /** Instanced replacement for the vanilla pipeline's vertex shader. */
    Identifier vertexShader();

    /** Instances index the frame's pose table (ActorbotPoses) for their part matrices. */
    default boolean usesPoses() { return false; }

    /** Instances carry a V scale of their own in texel 3 .x (ACTORBOT_SEPARATE_V_SCALE); texel 0 .z is then the U scale. */
    default boolean separateVScale() { return false; }

    /** Bind the mesh with the entity vertex layout even when the vanilla pipeline uses another one. */
    default boolean keepsEntityVertexFormat() { return false; }
}
