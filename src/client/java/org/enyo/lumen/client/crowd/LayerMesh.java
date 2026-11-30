package org.enyo.lumen.client.crowd;

import com.mojang.blaze3d.buffers.GpuBuffer;
import net.minecraft.resources.Identifier;

final class LayerMesh implements InstanceMesh {

    static final Identifier GLINT_SHADER = Identifier.fromNamespaceAndPath("lumen", "core/crowd_instanced_glint");

    enum Type { TRIM, GLINT, MAPPED_GLINT }

    final PlayerMesh piece;
    final Type type;

    LayerMesh(PlayerMesh piece, Type type) { this.piece = piece; this.type = type; }

    @Override public GpuBuffer vertices() { return piece.vertices(); }
    @Override public int indexCount() { return piece.indexCount(); }

    @Override public int stride() { return type == Type.GLINT ? PlayerMesh.HEADER : PlayerMesh.HEADER + 1; }

    @Override public Identifier vertexShader() { return piece.vertexShader(); }
    @Override public boolean usesPoses() { return true; }
    @Override public boolean separateVScale() { return type != Type.GLINT; }

    @Override public boolean keepsEntityVertexFormat() { return type != Type.TRIM; }
}
