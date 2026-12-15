package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniverseRespawns;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.util.Optional;

/**
 * 【主附属】原生重生保留库存、事件和充能消费；仅精确备用点跳过安全位置提升。
 * All substitutions are restricted to the UniverseRespawns scope, never native/other-universe respawns.
 */
@Mixin(value = PlayerList.class, remap = false)
public abstract class ParallelRespawnListMixin {
    @WrapMethod(method = "m_11236_", remap = false)
    private ServerPlayer rtaddon$personalRespawn(ServerPlayer old, boolean alive, Operation<ServerPlayer> original) {
        return UniverseRespawns.respawn(old, alive, () -> original.call(old, alive));
    }
    @WrapOperation(method = "m_11236_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/player/Player;m_36130_(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;FZZ)Ljava/util/Optional;"), remap = false)
    private Optional<Vec3> rtaddon$exactFallback(ServerLevel level, BlockPos pos, float angle, boolean forced, boolean alive, Operation<Optional<Vec3>> original) {
        var destination = UniverseRespawns.respawning();
        return destination != null && destination.fallback() ? Optional.of(destination.point().position())
            : original.call(level, pos, angle, forced, alive);
    }
    @WrapOperation(method = "m_11236_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;m_8055_(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"), remap = false)
    private BlockState rtaddon$notASpawnBlock(ServerLevel level, BlockPos pos, Operation<BlockState> original) {
        var destination = UniverseRespawns.respawning();
        return destination != null && destination.fallback() ? Blocks.AIR.defaultBlockState() : original.call(level, pos);
    }
    @WrapOperation(method = "m_11236_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;m_45786_(Lnet/minecraft/world/entity/Entity;)Z"), remap = false)
    private boolean rtaddon$noFallbackRelocation(ServerLevel level, Entity entity, Operation<Boolean> original) {
        var destination = UniverseRespawns.respawning();
        return destination != null && destination.fallback() || original.call(level, entity);
    }
    @WrapOperation(method = "m_11236_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerPlayer;m_7678_(DDDFF)V"), remap = false)
    private void rtaddon$exactAngles(ServerPlayer player, double x, double y, double z, float yaw, float pitch, Operation<Void> original) {
        var destination = UniverseRespawns.respawning();
        if (destination != null && destination.fallback()) {
            var point = destination.point();
            original.call(player, point.x(), point.y(), point.z(), point.yaw(), point.pitch());
        } else original.call(player, x, y, z, yaw, pitch);
    }
    @WrapOperation(method = "m_11236_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerPlayer;m_9158_(Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/core/BlockPos;FZZ)V"), remap = false)
    private void rtaddon$doNotBindFallback(ServerPlayer player, ResourceKey<Level> level, BlockPos pos, float yaw, boolean forced, boolean notify, Operation<Void> original) {
        var destination = UniverseRespawns.respawning();
        if (destination == null || !destination.fallback()) original.call(player, level, pos, yaw, forced, notify);
    }
}
