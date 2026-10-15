package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.buffers.GpuBuffer;

/** One uploaded Distant Horizons LOD buffer and its camera-relative origin. The buffers belong to DH. */
public record DistantHorizonsDraw(GpuBuffer vertices,GpuBuffer indices,int indexCount,float x,float y,float z) { }
