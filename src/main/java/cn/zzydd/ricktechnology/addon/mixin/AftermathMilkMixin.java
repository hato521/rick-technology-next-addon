/**
 * 联动维护索引：AftermathMilkProtection 负责范围和期限；AftermathEffects 负责保存保护来源。
 * 【主附属】仅局部接入 Forge LivingEntity 的牛奶解毒判定，原生指令、死亡、过期与其他解药不受影响。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.emergency.AftermathMilkProtection;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Forge 47.4.0 adds this named method; it is not a remapped vanilla method. */
@Mixin(value=LivingEntity.class,remap=false)
public abstract class AftermathMilkMixin {
    @WrapOperation(method="curePotionEffects",at=@At(value="INVOKE",
        target="Lnet/minecraft/world/effect/MobEffectInstance;isCurativeItem(Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean rtaddon$milkProtection(MobEffectInstance effect,ItemStack cure,Operation<Boolean> original) {
        return original.call(effect,cure)&&!AftermathMilkProtection.blocks((LivingEntity)(Object)this,effect,cure);
    }
}
