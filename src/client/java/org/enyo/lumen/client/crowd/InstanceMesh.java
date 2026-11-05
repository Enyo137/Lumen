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
}
