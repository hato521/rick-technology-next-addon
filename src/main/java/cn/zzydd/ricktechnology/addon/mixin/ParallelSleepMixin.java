package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniverseEnvironment;
import com.mojang.datafixers.util.Either;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Linked: UniverseEnvironment. After vanilla validates/binds the bed, before sleeping resets TIME_SINCE_REST. */
@Mixin(value = ServerPlayer.class, remap = false)
public abstract class ParallelSleepMixin {
    @Inject(method = "m_7720_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerPlayer;m_9158_(Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/core/BlockPos;FZZ)V",
        shift = At.Shift.AFTER), cancellable = true, remap = false)
    private void rtaddon$nightCannotSleep(BlockPos bed, CallbackInfoReturnable<Either<Player.BedSleepingProblem, Unit>> cir) {
        if (UniverseEnvironment.blocksSleep(((ServerPlayer)(Object)this).level()))
            cir.setReturnValue(Either.left(Player.BedSleepingProblem.NOT_POSSIBLE_NOW));
    }
}
