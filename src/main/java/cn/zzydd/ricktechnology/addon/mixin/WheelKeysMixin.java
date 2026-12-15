package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.wheel.WheelInput;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Consume the physical page key before vanilla sets keyJump or queues a click. */
@Mixin(value=KeyboardHandler.class,remap=false)
public abstract class WheelKeysMixin {
    @Inject(method="m_90893_",at=@At("HEAD"),cancellable=true)
    private void rtaddon$wheelKey(long window,int key,int scan,int action,int mods,CallbackInfo ci){
        if(WheelInput.key(window,key,scan,action))ci.cancel();
    }
}
