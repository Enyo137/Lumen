# Iris shadow comparison

Reference: the supplied Iris 1.11.4 Minecraft 26.2 distribution, inspected through
PackShadowDirectives, ShadowRenderer and ShadowRenderTargets class APIs. This is
an implementation comparison, not a claim that Iris packs are binary compatible.

| Capability | Lumen Vulkan status |
| --- | --- |
| Two depth images, with/without translucent casters | Implemented |
| Colored shadow attachments, formats, clears, retained contents, mipmaps | Implemented; up to eight native float/normalized attachments |
| Raw and hardware comparison sampling; nearest/linear | Implemented |
| Independent terrain shadow frustum and face selection | Implemented for resident vanilla and Sodium geometry |
| Independent entity, player and block-entity casters | Implemented for native entity/item/block vertex layouts |
| Separate custom terrain/entity/block-entity caster programs | Implemented native fragment and vertex deformation hook |
| Orthographic distance, perspective FOV, near/far, interval and sun-path rotation | Implemented |
| Sun and optional moon | Implemented in Overworld |
| Ordered shadow composite/compute, storage image writes and ping-pong targets | Implemented |
| Per-attachment caster blending and custom depth-write rules | Not yet exposed; caster attachments replace nearest surface |
| Specialized text, beam, particle and portal caster layouts | Not yet adapted; unsupported draws are skipped |
| Separate light-block-entity selection override | Not yet exposed |
| Original Iris shadow GLSL and extra graphics stages | Original vertex/fragment runtime adapters exist; geometry and paired tessellation stages use shared Vulkan bindings and final-stage depth conversion. Broad shadow-stage visual parity remains unverified |
| Distant Horizons/Voxy shadow integration | Not implemented |
| Iris culling heuristics and performance settings | Independent native frustum exists; full optimization parity not implemented |

The requested colored/translucent, entity/block-entity and custom-program paths
are implemented. Full Iris shadow parity still requires the explicitly listed
controls and specialized layouts. The Solas port should not be described as ready
until its specific dependencies and visual behavior are validated.

