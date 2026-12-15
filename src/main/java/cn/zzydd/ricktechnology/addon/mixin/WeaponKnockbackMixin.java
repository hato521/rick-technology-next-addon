/** 【主附属】仅激光精确目标/伤害源作用域跳过原生受伤击退。
 * 联动：weapon/WeaponDamage 建立并 finally 清理作用域；WeaponService.laser 选择激光入口。
 * 单发、爆破、其他来源和目标保留原生击退；不清零已有速度，不改全局抗击退属性。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.weapon.WeaponDamage;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value=LivingEntity.class,remap=false)
public abstract class WeaponKnockbackMixin {
    @WrapOperation(method="m_6469_",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;m_147240_(DDD)V"))
    private void rtaddon$laserNoKnockback(LivingEntity target,double strength,double x,double z,Operation<Void> original,DamageSource source,float amount){
        if(!WeaponDamage.suppressKnockback(target,source))original.call(target,strength,x,z);
    }
}
