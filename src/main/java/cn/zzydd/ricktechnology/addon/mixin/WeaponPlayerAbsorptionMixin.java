/** 【主附属】仅 WeaponDamage 斩杀域绕过玩家吸收；普通攻击原生消耗吸收。
 * 联动：weapon/WeaponDamage、WeaponAbsorptionMixin；玩家有独立 actuallyHurt 实现。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.weapon.WeaponDamage;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value=Player.class,remap=false)
public abstract class WeaponPlayerAbsorptionMixin {
    @WrapOperation(method="m_6475_",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/player/Player;m_6103_()F"))
    private float rtaddon$ignoreAbsorption(Player target,Operation<Float> original,DamageSource source,float incoming){
        return WeaponDamage.bypassAbsorption(target,source)?0:original.call(target);
    }
    @WrapOperation(method="m_6475_",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/player/Player;m_7911_(F)V"))
    private void rtaddon$preserveAbsorption(Player target,float amount,Operation<Void> original,DamageSource source,float incoming){
        if(!WeaponDamage.bypassAbsorption(target,source))original.call(target,amount);
    }
}
