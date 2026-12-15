package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.research.TransitBonus;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 【主附属 → 原版 LivingEntity】Only the two resistance reads in getDamageAfterMagicAbsorb.
 * Let vanilla check damage tags and compute stats, enchantments and absorption normally.
 * No effect is installed on the player, and nothing is removed when the 60-tick window ends.
 */
@Mixin(value=LivingEntity.class,remap=false)
public abstract class TransitResistanceMixin {
    @ModifyExpressionValue(method="m_6515_",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/LivingEntity;m_21023_(Lnet/minecraft/world/effect/MobEffect;)Z"),
            require=1,allow=1)
    private boolean rtaddon$hasTransitResistance(boolean original){
        return original || ((Object)this instanceof ServerPlayer p && TransitBonus.buffered(p));
    }

    @ModifyExpressionValue(method="m_6515_",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/LivingEntity;m_21124_(Lnet/minecraft/world/effect/MobEffect;)Lnet/minecraft/world/effect/MobEffectInstance;"),
            require=1,allow=1)
    private MobEffectInstance rtaddon$transitResistance(MobEffectInstance original){
        if(original!=null || !((Object)this instanceof ServerPlayer p) || !TransitBonus.buffered(p))return original;
        // Read-only, local to this one damage calculation. Vanilla reads only getAmplifier().
        return new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,1,0,false,false,false);
    }
}
