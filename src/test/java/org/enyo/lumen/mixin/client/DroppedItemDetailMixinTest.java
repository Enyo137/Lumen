package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.enyo.lumen.client.render.DroppedItemDetail;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DroppedItemDetailMixinTest {
    @Test void restoresReusableStateEvenWhenSubmissionFails() throws Exception {
        var method = DroppedItemDetailMixin.class.getDeclaredMethod("lumen$detail", ItemEntityRenderState.class,
                PoseStack.class, SubmitNodeCollector.class, CameraRenderState.class, Operation.class);
        method.setAccessible(true);
        var mixin = new DroppedItemDetailMixin() {};
        var state = new ItemEntityRenderState();
        state.count = 5;
        state.distanceToCameraSq = 1600;
        boolean previous = DroppedItemDetail.enabled;
        try {
            DroppedItemDetail.enabled = true;
            Operation<Void> success = args -> { assertEquals(1, state.count); return null; };
            method.invoke(mixin, state, null, null, null, success);
            assertEquals(5, state.count);
            Operation<Void> failure = args -> { assertEquals(1, state.count); throw new IllegalStateException("test"); };
            var exception = assertThrows(java.lang.reflect.InvocationTargetException.class,
                    () -> method.invoke(mixin, state, null, null, null, failure));
            assertInstanceOf(IllegalStateException.class, exception.getCause());
            assertEquals(5, state.count);
        } finally { DroppedItemDetail.enabled = previous; }
    }
}
