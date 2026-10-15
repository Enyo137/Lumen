package org.enyo.lumen.mixin.client;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(LevelRenderer.class)
public interface LevelShadowAccessor {
    @Accessor("viewArea") ViewArea lumen$viewArea();
    @Accessor("visibleSections") ObjectArrayList<SectionRenderDispatcher.RenderSection> lumen$visibleSections();
}
