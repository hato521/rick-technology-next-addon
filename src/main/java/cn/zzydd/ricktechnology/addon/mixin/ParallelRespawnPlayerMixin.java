package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.parallel.UniverseRespawns;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

@Mixin(value = ServerPlayer.class, remap = false)
public abstract class ParallelRespawnPlayerMixin {
    @Inject(method = "m_9158_", at = @At("RETURN"), remap = false)
    private void rtaddon$rememberSpawn(ResourceKey<Level> level, BlockPos pos, float yaw, boolean forced, boolean notify, CallbackInfo ci) {
        UniverseRespawns.bound((ServerPlayer) (Object) this);
    }
    @WrapOperation(method = "m_7720_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/dimension/DimensionType;f_63858_()Z"), remap = false)
    private boolean rtaddon$permitCitadelBedBinding(DimensionType type, Operation<Boolean> original) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        return original.call(type) || CitadelAccess.isCitadel(player.level().dimension());
    }
    @WrapOperation(method = "m_7720_", at = @At(value = "INVOKE",
        target = "Lnet/minecraftforge/event/ForgeEventFactory;fireSleepingTimeCheck(Lnet/minecraft/world/entity/player/Player;Ljava/util/Optional;)Z"), remap = false)
    private boolean rtaddon$keepCitadelDaylight(Player player, Optional<BlockPos> pos, Operation<Boolean> original) {
        return original.call(player, pos) && !CitadelAccess.isCitadel(player.level().dimension());
    }
    /** The replacement constructor must not synchronously search random world-spawn chunks. */
    @Inject(method = "m_9201_", at = @At("HEAD"), cancellable = true, remap = false)
    private void rtaddon$preparedConstructor(ServerLevel level, CallbackInfo ci) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        if (!UniverseRespawns.constructing(player)) return;
        var point = UniverseRespawns.respawning().point();
        player.moveTo(point.x(), point.y(), point.z(), point.yaw(), point.pitch());
        ci.cancel();
    }
}
