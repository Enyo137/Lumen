package org.enyo.lumen.client.render;

import com.mojang.blaze3d.systems.RenderSystem;

/** Resource reloads invalidate adapted native shaders; a compile is reusable only within that epoch. */
final class NativeCompilation {
    private Object device;
    private long generation=Long.MIN_VALUE;
    boolean valid(){
        var current=RenderSystem.tryGetDevice();
        return current!=null&&current==device&&NativePipelines.generation()==generation;
    }
    void compiled(){device=RenderSystem.getDevice();generation=NativePipelines.generation();}
}
