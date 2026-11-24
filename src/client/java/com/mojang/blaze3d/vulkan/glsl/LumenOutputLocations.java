package com.mojang.blaze3d.vulkan.glsl;

import java.util.*;
import java.util.regex.Pattern;

/** Minecraft compacts outputs during reflection; native pack MRT locations are an explicit ABI. */
public final class LumenOutputLocations {
    private LumenOutputLocations() {}
    public static void restore(IntermediaryShaderModule module, String source) {
        var locations = new HashMap<String,Integer>();
        var matcher = Pattern.compile("layout\\s*\\([^)]*\\blocation\\s*=\\s*(\\d+)[^)]*\\)\\s*(?:flat\\s+|smooth\\s+|noperspective\\s+)?out\\s+\\w+\\s+(\\w+)").matcher(source);
        while(matcher.find()) locations.put(matcher.group(2),Integer.parseInt(matcher.group(1)));
        var data = module.spirv().asIntBuffer();
        var used = new HashSet<Integer>();
        for (var output : module.outputs()) {
            Integer location = locations.get(output.name());
            if (location != null) {
                if (location < 0 || location >= module.outputs().size() || !used.add(location)) throw new IllegalArgumentException("Native fragment outputs must fill consecutive locations from zero: "+module.name()+" declared "+locations+", reflected "+module.outputs().stream().map(o->o.name()).toList());
                data.put(output.locationOffset(),location);
            }
            else if (module.outputs().size() > 1) throw new IllegalArgumentException("Native MRT outputs need explicit layout(location=...): " + output.name());
        }
    }
}
