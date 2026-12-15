package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.wheel.WheelInput;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=MouseHandler.class,remap=false)
public abstract class WheelMouseMixin {
    @Shadow private double f_91516_, f_91517_;
    @Inject(method="m_91523_",at=@At("HEAD"),cancellable=true)
    private void rtaddon$wheelMotion(CallbackInfo ci){
        if(WheelInput.active()){
            WheelInput.motion(f_91516_,f_91517_);f_91516_=0;f_91517_=0;ci.cancel();
        }
    }
    @Inject(method="m_91530_",at=@At("HEAD"),cancellable=true)
    private void rtaddon$wheelButton(long window,int button,int action,int mods,CallbackInfo ci){
        if(WheelInput.mouse(window,button,action))ci.cancel();
    }
}
