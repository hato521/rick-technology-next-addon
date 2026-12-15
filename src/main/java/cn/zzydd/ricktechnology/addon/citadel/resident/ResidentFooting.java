package cn.zzydd.ricktechnology.addon.citadel.resident;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class ResidentFooting {
    private ResidentFooting() {}

    static boolean standable(ServerLevel level, BlockPos feet) {
        return standable(level, Vec3.atBottomCenterOf(feet), null);
    }

    static boolean standable(ServerLevel level, Vec3 location, Entity excluded) {
        BlockPos feet = BlockPos.containing(location);
        var chunk = level.getChunkSource().getChunkNow(feet.getX() >> 4, feet.getZ() >> 4);
        if (chunk == null || level.isOutsideBuildHeight(feet.below()) || level.isOutsideBuildHeight(feet.above())
            || !level.isPositionEntityTicking(feet) || !level.getWorldBorder().isWithinBounds(feet)) return false;
        BlockPos support = feet.below();
        if (!chunk.getBlockState(support).isFaceSturdy(level, support, Direction.UP)
            || !chunk.getFluidState(feet).isEmpty() || !chunk.getFluidState(feet.above()).isEmpty()) return false;
        AABB body = new AABB(location.x - .3, location.y, location.z - .3,
            location.x + .3, location.y + 1.8, location.z + .3);
        return loaded(level, body) && level.noCollision(excluded, body);
    }

    static Path path(ServerLevel level, CitadelResident resident, BlockPos goal, int accuracy) {
        double follow = resident.getAttributeValue(Attributes.FOLLOW_RANGE);
        if (!Double.isFinite(follow) || follow < 0 || follow > 64) return null;
        BlockPos start = resident.blockPosition();
        if (Math.abs((long)goal.getX() - start.getX()) > follow || Math.abs((long)goal.getZ() - start.getZ()) > follow) return null;
        if (!pathAreaLoaded(level, start, follow)) return null;
        return resident.getNavigation().createPath(goal, accuracy);
    }

    static boolean pathAreaLoaded(ServerLevel level, BlockPos start, double follow) {
        if (!Double.isFinite(follow) || follow < 0 || follow > 64) return false;
        int radius = (int)follow + 8;
        for (int chunkX = (start.getX() - radius) >> 4; chunkX <= (start.getX() + radius) >> 4; chunkX++) {
            for (int chunkZ = (start.getZ() - radius) >> 4; chunkZ <= (start.getZ() + radius) >> 4; chunkZ++) {
                if (level.getChunkSource().getChunkNow(chunkX, chunkZ) == null) return false;
            }
        }
        return true;
    }

    static boolean legalPath(ServerLevel level, Path path, int district) {
        if (path == null || !path.canReach() || path.getNodeCount() > 32) return false;
        for (int node = 0; node < path.getNodeCount(); node++) {
            BlockPos position = path.getNodePos(node);
            if (level.getChunkSource().getChunkNow(position.getX() >> 4, position.getZ() >> 4) == null
                || (district >= 0 && CitadelResidents.district(level, position) != district)) return false;
        }
        return true;
    }

    static boolean loaded(ServerLevel level, AABB body) {
        int fromX = BlockPos.containing(body.minX, 0, 0).getX() >> 4;
        int toX = BlockPos.containing(body.maxX, 0, 0).getX() >> 4;
        int fromZ = BlockPos.containing(0, 0, body.minZ).getZ() >> 4;
        int toZ = BlockPos.containing(0, 0, body.maxZ).getZ() >> 4;
        for (int chunkX = fromX; chunkX <= toX; chunkX++) {
            for (int chunkZ = fromZ; chunkZ <= toZ; chunkZ++) {
                if (level.getChunkSource().getChunkNow(chunkX, chunkZ) == null) return false;
            }
        }
        return true;
    }
}
