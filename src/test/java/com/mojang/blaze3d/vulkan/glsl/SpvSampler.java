package com.mojang.blaze3d.vulkan.glsl;
/** Test shim: a sampled image and its SPIR-V dimensionality (1 = 2D, 3 = cube, 5 = buffer). */
public record SpvSampler(String name,int dimensions){}
