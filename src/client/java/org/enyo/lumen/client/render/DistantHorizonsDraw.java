package org.enyo.lumen.client.render;

import com.mojang.blaze3d.buffers.GpuBuffer;

public record DistantHorizonsDraw(GpuBuffer vertices,GpuBuffer indices,int indexCount,float x,float y,float z) { }
