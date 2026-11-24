package org.enyo.lumen.client.crowd;

import com.mojang.blaze3d.buffers.GpuBuffer;
import net.minecraft.resources.Identifier;

/**
 * An armour piece's geometry drawn again as a layer over it: an armour trim (its own texture,
 * reached through a sprite UV mapping, so instances carry a separate V scale in one extra texel)
 * or the enchantment glint vanilla draws over trimmed armour (vanilla's glint vertex stage).
 * Same vertices and pose record as the piece, so the layer lands exactly on it.
 */
final class LayerMesh implements InstanceMesh {
    /** The input layout a resource pack's glint.vsh is wrapped with (CrowdShaderInputs); no longer a shader of its own. */
    static final Identifier GLINT_SHADER = Identifier.fromNamespaceAndPath("lumen", "core/crowd_instanced_glint");

    /** TRIM: entity stage with a sprite mapping (trims, shields, banner patterns). GLINT: glint stage. MAPPED_GLINT: glint stage with a sprite mapping (over patterned shields). */
    enum Type { TRIM, GLINT, MAPPED_GLINT }

    final PlayerMesh piece;
    final Type type;

    LayerMesh(PlayerMesh piece, Type type) { this.piece = piece; this.type = type; }

    @Override public GpuBuffer vertices() { return piece.vertices(); }
    @Override public int indexCount() { return piece.indexCount(); }
    /** A trim adds one texel: its V scale (texel 0 .z is the U scale). */
    @Override public int stride() { return type == Type.GLINT ? PlayerMesh.HEADER : PlayerMesh.HEADER + 1; }
    /** Glint layers use the piece's own vertex shader (with LUMEN_GLINT_PASS), so their depth EQUAL test matches it exactly. */
    @Override public Identifier vertexShader() { return piece.vertexShader(); }
    @Override public boolean usesPoses() { return true; }
    @Override public boolean separateVScale() { return type != Type.GLINT; }
    /** The glint stage reads the piece's vertex layout, not vanilla glint's POSITION_TEX. */
    @Override public boolean keepsEntityVertexFormat() { return type != Type.TRIM; }
}
