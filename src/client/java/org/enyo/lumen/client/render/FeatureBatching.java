package org.enyo.lumen.client.render;

import com.mojang.blaze3d.systems.ScissorState;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import java.util.Objects;

/** Compares prepared draws without changing equality for other renderer callers. */
public final class FeatureBatching {
    public static final boolean ENABLED = !Boolean.getBoolean("lumen.features.disableBatching");

    private FeatureBatching() { }

    public static boolean compatible(PreparedRenderType first, PreparedRenderType next) {
        return first.pipeline() == next.pipeline()
                && first.outputTarget() == next.outputTarget()
                && material(first) == material(next)
                && Objects.equals(first.dynamicTransforms(), next.dynamicTransforms())
                && first.textures().equals(next.textures())
                && sameScissor(first.scissorState(), next.scissorState());
    }

    /** -1 when GeometryRenderPassMixin isn't applied (e.g. -Dlumen.debug.skipMixins): no material, like vanilla. */
    private static int material(PreparedRenderType prepared) {
        return (Object) prepared instanceof PreparedMaterialAccess access ? access.lumen$material() : -1;
    }

    static boolean sameScissor(ScissorState first, ScissorState next) {
        if (first.enabled() != next.enabled()) return false;
        return !first.enabled() || first.x() == next.x() && first.y() == next.y()
                && first.width() == next.width() && first.height() == next.height();
    }
}
