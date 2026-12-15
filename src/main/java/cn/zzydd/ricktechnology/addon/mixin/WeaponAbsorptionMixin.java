/** 【主附属】仅 WeaponDamage 斩杀域绕过吸收；普通攻击原生消耗吸收。
 * 联动：weapon/WeaponDamage；局部原版减伤标签及附魔来源视图遵循 weaponIgnoreArmor；本体关门保持原行为。
 * Player 独立吸收实现见 WeaponPlayerAbsorptionMixin，护甲/魔法减伤继承本类。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.weapon.WeaponDamage;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.tags.TagKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value=LivingEntity.class,remap=false)
public abstract class WeaponAbsorptionMixin {
    @WrapOperation(method={"m_21161_","m_6515_"},at=@At(value="INVOKE",target="Lnet/minecraft/world/damagesource/DamageSource;m_269533_(Lnet/minecraft/tags/TagKey;)Z"))
    private boolean rtaddon$weaponMitigation(DamageSource source,TagKey<DamageType> tag,Operation<Boolean> original){
        return WeaponDamage.mitigationTag((LivingEntity)(Object)this,source,tag,original.call(source,tag));
    }
    @WrapOperation(method="m_6515_",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/enchantment/EnchantmentHelper;m_44856_(Ljava/lang/Iterable;Lnet/minecraft/world/damagesource/DamageSource;)I"))
    private int rtaddon$weaponProtection(Iterable<ItemStack> armor,DamageSource source,Operation<Integer> original){
        return original.call(armor,WeaponDamage.protectionSource((LivingEntity)(Object)this,source));
    }
    @WrapOperation(method="m_6475_",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;m_6103_()F"))
    private float rtaddon$ignoreAbsorption(LivingEntity target,Operation<Float> original,DamageSource source,float incoming){
        return WeaponDamage.bypassAbsorption(target,source)?0:original.call(target);
    }
    @WrapOperation(method="m_6475_",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;m_7911_(F)V"))
    private void rtaddon$preserveAbsorption(LivingEntity target,float amount,Operation<Void> original,DamageSource source,float incoming){
        if(!WeaponDamage.bypassAbsorption(target,source))original.call(target,amount);
    }
}
