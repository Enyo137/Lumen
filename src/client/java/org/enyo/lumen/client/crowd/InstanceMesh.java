package org.enyo.lumen.client.crowd;

import com.mojang.blaze3d.buffers.GpuBuffer;
import net.minecraft.resources.Identifier;

interface InstanceMesh {
    GpuBuffer vertices();

    int indexCount();

    int stride();

    Identifier vertexShader();

    default boolean usesPoses() { return false; }

    default boolean separateVScale() { return false; }

    default boolean keepsEntityVertexFormat() { return false; }
}
