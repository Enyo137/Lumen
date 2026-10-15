package org.enyo.lumen.client.pack;
import java.util.Set;
/** Missing required features are rejected, never simulated with blank inputs. */
public final class PackCapabilities {
    public static final Set<String> SUPPORTED = Set.of(
            "postprocessing", "multipass", "mrt", "hdr", "history", "mipmaps", "custom_textures", "includes", "options",
            "camera_uniforms", "world_uniforms", "depth_snapshots", "temporal_jitter", "terrain_materials",
            "shadow_maps", "colored_shadows", "entity_shadows", "custom_shadow_programs", "shadow_composites", "shadow_mipmaps", "shadow_samplers",
            "entity_stages", "block_entity_stages", "hand_stages", "material_ids", "pbr_textures", "tangent_frames",
            "compute_shaders", "storage_images", "textures_3d", "voxel_lighting", "translucent_materials", "water_inputs", "weighted_transparency", "translucent_surface",
            "canonical_blocks", "blockstate_material_ids", "baked_model_tangents", "animated_pbr_textures", "environment_inputs",
            "particle_stages", "cloud_stages", "weather_stages", "vertex_displacement", "layered_refraction",
            "distant_geometry", "retained_blocks", "pbr_mipmaps", "specialized_geometry");

    private PackCapabilities() { }
}

