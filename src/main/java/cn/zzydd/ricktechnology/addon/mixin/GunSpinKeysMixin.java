package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.GunSpin;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observe the actual vanilla hotbar assignment and offhand-swap request. Server corrections,
 * emergency equip and item NBT refreshes never pass through these input actions. */
@Mixin(value=Minecraft.class,remap=false)
public abstract class GunSpinKeysMixin {
    @Unique private int rtaddon$beforeHotbar;

    @Inject(method="m_91279_",at=@At("HEAD"))
    private void rtaddon$beforeKeys(CallbackInfo ci){rtaddon$beforeHotbar=GunSpin.slot();}

    @Inject(method="m_91279_",at=@At("RETURN"))
    private void rtaddon$afterKeys(CallbackInfo ci){GunSpin.selected(rtaddon$beforeHotbar);}

    @Inject(method="m_91279_",at=@At(value="FIELD",target="Lnet/minecraft/network/protocol/game/ServerboundPlayerActionPacket$Action;SWAP_ITEM_WITH_OFFHAND:Lnet/minecraft/network/protocol/game/ServerboundPlayerActionPacket$Action;"))
    private void rtaddon$swapRequest(CallbackInfo ci){GunSpin.swapped();}
}
