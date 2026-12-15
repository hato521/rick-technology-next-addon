package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndService;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 【主附属】仅绑定的平行末地竞技场检查使用非阻塞已发布区块读取。
 * Linked: ParallelEndService.ManagedFight. ArenaComplete is durable initialization, NOT residency.
 * Vanilla still requests/releases DRAGON tickets and checks BLOCK_TICKING; missing chunks defer
 * naturally until a later tick. Native End/unrelated managers and combat/XP/persistence stay intact.
 */
@Mixin(value = EndDragonFight.class, remap = false)
public abstract class ParallelEndArenaReadMixin {
    @WrapOperation(method = "m_64106_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;m_6522_(IILnet/minecraft/world/level/chunk/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/ChunkAccess;"),
        remap = false, require = 1)
    private ChunkAccess rtaddon$publishedArenaChunk(ServerLevel level, int x, int z, ChunkStatus status,
                                                   boolean create, Operation<ChunkAccess> original) {
        return ParallelEndService.bound(level) ? level.getChunkSource().getChunkNow(x, z)
            : original.call(level, x, z, status, create);
    }
}
