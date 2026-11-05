package org.enyo.lumen.client.render;

import com.mojang.blaze3d.platform.Transparency;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import static org.enyo.lumen.client.render.PlayerSkinRenderType.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class PlayerSkinRenderTypeTest {
    @Test void onlyFullyKnownAlphaLeavesTranslucent() {
        assertEquals(SOLID, PlayerSkinRenderType.classify(Transparency.NONE));
        assertEquals(CUTOUT, PlayerSkinRenderType.classify(Transparency.TRANSPARENT));
        assertEquals(TRANSLUCENT, PlayerSkinRenderType.classify(Transparency.TRANSLUCENT));
        assertEquals(TRANSLUCENT, PlayerSkinRenderType.classify(Transparency.TRANSPARENT_AND_TRANSLUCENT));
        assertEquals(TRANSLUCENT, PlayerSkinRenderType.classify(null));
    }

    @Test void classifiesOnlyPlayerSkinUploads() {
        assertTrue(PlayerSkinRenderType.isSkin(Identifier.withDefaultNamespace("textures/entity/player/wide/steve.png")));
        assertTrue(PlayerSkinRenderType.isSkin(Identifier.withDefaultNamespace("textures/entity/player/slim/alex.png")));
        assertFalse(PlayerSkinRenderType.isSkin(Identifier.withDefaultNamespace("textures/entity/zombie/zombie.png")));
    }
}
