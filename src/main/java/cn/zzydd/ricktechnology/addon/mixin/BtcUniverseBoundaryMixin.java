package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.UniverseHud;
import net.minecraftforge.client.event.RenderGuiEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 【BTC】BoundaryHud 的普通世界边界重复文字由附属独立 HUD 显示。
 * All >=30M absolute boundary/far-land/code-limit branches survive; no BTC classes are linked.
 * Linked: UniverseHud/UniverseHudLayout. @Pseudo safely skips the optional absent BTC target. */
@Pseudo
@Mixin(targets="cn.zzydd.mcmod.rick_technology_btc.client.BoundaryHud", remap=false)
public abstract class BtcUniverseBoundaryMixin {
    @Inject(method="render", at=@At("HEAD"), cancellable=true, remap=false)
    private static void rtaddon$onlyDuplicateBoundary(RenderGuiEvent.Post event, CallbackInfo ci) {
        if (UniverseHud.suppressBtcBoundary()) ci.cancel();
    }
}
