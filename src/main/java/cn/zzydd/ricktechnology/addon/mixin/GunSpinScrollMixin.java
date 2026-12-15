package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.GunSpin;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=MouseHandler.class,remap=false)
public abstract class GunSpinScrollMixin {
    @Unique private int rtaddon$beforeScroll;
    @Inject(method="m_91526_",at=@At("HEAD"))
    private void rtaddon$beforeScroll(long window,double x,double y,CallbackInfo ci){rtaddon$beforeScroll=GunSpin.slot();}
    @Inject(method="m_91526_",at=@At("RETURN"))
    private void rtaddon$afterScroll(long window,double x,double y,CallbackInfo ci){GunSpin.selected(rtaddon$beforeScroll);}
}
