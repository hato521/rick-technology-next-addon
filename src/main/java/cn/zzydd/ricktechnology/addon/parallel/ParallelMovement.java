package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

/** Packet movement only reads ready chunks. Native movement still owns speed and collision checks.
 * Linked: ParallelMovementMixin; MirrorChunkPipeline may reject new terrain at a capacity limit. */
public final class ParallelMovement {
    private ParallelMovement() {}

    public static boolean ready(Entity entity, double x, double y, double z) {
        if (!(entity.level() instanceof ServerLevel level) || !WorldMountAdapter.owns(level)) return true;
        var bounds = entity.getBoundingBox().move(x - entity.getX(), y - entity.getY(), z - entity.getZ());
        int minX = Mth.floor(bounds.minX) >> 4;
        int maxX = Mth.floor(bounds.maxX - 1.0E-7) >> 4;
        int minZ = Mth.floor(bounds.minZ) >> 4;
        int maxZ = Mth.floor(bounds.maxZ - 1.0E-7) >> 4;
        for (int chunkX = minX; chunkX <= maxX; chunkX++) {
            for (int chunkZ = minZ; chunkZ <= maxZ; chunkZ++) {
                if (level.getChunkSource().getChunkNow(chunkX, chunkZ) == null) return false;
            }
        }
        return true;
    }
}
