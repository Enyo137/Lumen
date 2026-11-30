package com.mojang.blaze3d.vulkan.glsl;

import java.util.ArrayList;
import java.util.List;

public final class LumenVertexInputs {
    private LumenVertexInputs() {}

    public static List<String> byFormatIndex(IntermediaryShaderModule vertex, List<String> attributes) {
        var data = vertex.spirv().asIntBuffer();
        var moved = new ArrayList<String>();
        for (var input : vertex.inputs()) {
            int index = attributes.indexOf(input.name());
            if (index < 0 || data.get(input.locationOffset()) == index) continue;
            data.put(input.locationOffset(), index);
            moved.add(input.name());
        }
        return moved;
    }

    public static boolean provides(IntermediaryShaderModule vertex, IntermediaryShaderModule fragment) {
        var outputs = vertex.outputs().stream().map(SpvVariable::name).toList();
        return fragment.inputs().stream().allMatch(input -> outputs.contains(input.name()));
    }

    public static boolean alreadyLinked(IntermediaryShaderModule vertex, IntermediaryShaderModule fragment) {
        var vertexData = vertex.spirv().asIntBuffer();
        var fragmentData = fragment.spirv().asIntBuffer();
        for (var input : fragment.inputs()) {
            var output = vertex.outputs().stream().filter(o -> o.name().equals(input.name())).findFirst().orElse(null);
            if (output == null || vertexData.get(output.locationOffset()) != fragmentData.get(input.locationOffset())) return false;
        }
        return true;
    }
}
