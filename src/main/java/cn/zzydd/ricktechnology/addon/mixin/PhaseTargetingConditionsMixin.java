package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.phase.PhaseTargeting;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vanilla combat goals and Brain sensors share this acquisition test. */
@Mixin(value=TargetingConditions.class,remap=false)
public abstract class PhaseTargetingConditionsMixin {
    @Shadow @Final private boolean f_148348_; // isCombat

    @Inject(method="m_26885_(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/LivingEntity;)Z",
        at=@At("HEAD"),cancellable=true)
    private void rtaddon$testPhaseVisibility(LivingEntity observer, LivingEntity candidate,
                                             CallbackInfoReturnable<Boolean> result) {
        if (f_148348_ && (observer == null || observer instanceof Mob) && PhaseTargeting.hidden(candidate))
            result.setReturnValue(false);
    }
}
