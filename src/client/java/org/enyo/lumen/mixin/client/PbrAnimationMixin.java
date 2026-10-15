package org.enyo.lumen.mixin.client;
import java.util.List;
import net.minecraft.client.renderer.texture.SpriteContents;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(SpriteContents.AnimationState.class)
public abstract class PbrAnimationMixin {
    @Shadow private int frame;
    @Shadow private int subFrame;
    @Unique private int lumen$current,lumen$next,lumen$time=1;
    @Unique private boolean lumen$interpolate;
    @Inject(method="drawToAtlas",at=@At("HEAD")) private void lumen$start(CallbackInfo ci){lumen$interpolate=false;}
    @WrapOperation(method="drawToAtlas",at=@At(value="INVOKE",target="Ljava/util/List;get(I)Ljava/lang/Object;"))
    private Object lumen$clock(List<?> list,int index,Operation<Object> original) {
        Object value=original.call(list,index);
        if(value instanceof PbrFrameInfoAccessor info) {
            if(index==frame){lumen$current=info.lumen$index();lumen$next=lumen$current;lumen$time=info.lumen$time();}
            else {lumen$next=info.lumen$index();lumen$interpolate=true;}
        }return value;
    }
    @Inject(method="drawToAtlas",at=@At("RETURN")) private void lumen$done(CallbackInfo ci) {
        org.enyo.lumen.client.render.PbrAnimationClock.set((SpriteContents.AnimationState)(Object)this,lumen$current,lumen$next,lumen$interpolate?(float)subFrame/lumen$time:0);
    }
}
