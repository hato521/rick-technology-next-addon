package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.holiday.decoy.DecoyTargeting;
import java.util.Optional;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.ExpirableValue;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Some Brain tasks erase or replace ATTACK_TARGET without going through LivingChangeTargetEvent. */
@Mixin(value = Brain.class, remap = false)
public abstract class DecoyBrainMixin {
    @Inject(method = "m_21941_(Lnet/minecraft/world/entity/ai/memory/MemoryModuleType;Ljava/util/Optional;)V",
            at = @At("HEAD"), cancellable = true)
    private void rtaddon$holdDecoy(MemoryModuleType<?> key, Optional<? extends ExpirableValue<?>> value, CallbackInfo ci) {
        if (key == MemoryModuleType.ATTACK_TARGET && DecoyTargeting.refuseMemory(
                (Brain<?>)(Object)this, value.isPresent() ? value.get().getValue() : null)) ci.cancel();
    }
}
