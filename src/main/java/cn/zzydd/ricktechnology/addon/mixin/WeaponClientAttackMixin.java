package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.WeaponInput;
import net.minecraftforge.client.event.InputEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 【本体】只阻止杀伤枪的本体左键传送包；WeaponInput 单独发送开始/停止。
 * 本体 ClientGameEvents.onInteractionKey -> FirePortalPayload；不改变原件或紧急按键。
 */
@Mixin(targets="cn.zzydd.mcmod.rick_technology.client.ClientGameEvents",remap=false)
public abstract class WeaponClientAttackMixin {
    @Inject(method="onInteractionKey",at=@At("HEAD"),cancellable=true,remap=false)
    private static void rtaddon$weaponAttack(InputEvent.InteractionKeyMappingTriggered event,CallbackInfo ci){
        if(event.isAttack()&&WeaponInput.weaponHand()!=null){WeaponInput.attack(event);ci.cancel();}
    }
}
