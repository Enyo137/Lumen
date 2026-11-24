package com.mojang.blaze3d.vulkan.glsl;

import java.util.ArrayList;
import java.util.List;

/**
 * Minecraft 26.2's Vulkan pipelines put vertex attribute N of the format (across all bindings) at
 * location N, but IntermediaryShaderModule.rebind numbers a vertex shader's inputs by counting only
 * the attributes it declares. A shader that skips one (a resource pack's, or a generated wrapper)
 * reads every later attribute from the wrong place; OpenGL binds by name and never shows it. This
 * puts each declared input at its attribute's format position.
 */
public final class LumenVertexInputs {
    private LumenVertexInputs() {}

    /** Call after rebind; returns the inputs that had to move (empty when the shader declares a format prefix). */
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

    /** True when every fragment input has a vertex output of the same name (so they can be linked by name). */
    public static boolean provides(IntermediaryShaderModule vertex, IntermediaryShaderModule fragment) {
        var outputs = vertex.outputs().stream().map(SpvVariable::name).toList();
        return fragment.inputs().stream().allMatch(input -> outputs.contains(input.name()));
    }

    /** True when glslang's vertex output locations already equal the fragment's compacted input locations. */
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
