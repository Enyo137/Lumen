package org.enyo.lumen.mixin.client;

import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ShaderManager.class)
public interface ShaderManagerPrepareAccess {
    @Invoker("prepare") ShaderManager.Configs lumen$prepare(ResourceManager resources, ProfilerFiller profiler);
}
