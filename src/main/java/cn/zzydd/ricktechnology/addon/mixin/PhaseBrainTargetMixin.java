package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.phase.PhaseTargeting;
import java.util.Optional;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.ExpirableValue;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Direct Brain writes can bypass the Forge StartAttacking target event. */
@Mixin(value=Brain.class,remap=false)
public abstract class PhaseBrainTargetMixin {
    @Inject(method="m_21941_(Lnet/minecraft/world/entity/ai/memory/MemoryModuleType;Ljava/util/Optional;)V",
        at=@At("HEAD"),cancellable=true)
    private void rtaddon$blockHiddenAttackTarget(MemoryModuleType<?> type,
                                                Optional<? extends ExpirableValue<?>> value, CallbackInfo callback) {
        if (type == MemoryModuleType.ATTACK_TARGET && value.isPresent()
            && value.get().getValue() instanceof LivingEntity entity && PhaseTargeting.hidden(entity)) callback.cancel();
    }
}
