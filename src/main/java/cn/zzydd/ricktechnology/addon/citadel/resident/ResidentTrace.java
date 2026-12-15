package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.ricktechnology.addon.weapon.WeaponDamage;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class ResidentTrace {
    private ResidentTrace() {}

    static boolean visible(CitadelResident shooter, LivingEntity target) {
        return clear(shooter, shooter.getEyePosition(), target.getBoundingBox().getCenter());
    }

    static boolean clear(CitadelResident shooter, Vec3 from, Vec3 to) {
        return block((ServerLevel) shooter.level(), shooter, from, to).getType() == HitResult.Type.MISS;
    }

    static HitResult first(ServerLevel level, CitadelResident shooter, Vec3 from, Vec3 to, double radius) {
        HitResult closest = block(level, shooter, from, to);
        double distance = from.distanceToSqr(closest.getLocation());
        for (Entity candidate : level.getEntities(shooter, new AABB(from, to).inflate(radius + .25),
            entity -> WeaponDamage.living(entity) != null)) {
            AABB bounds = candidate.getBoundingBox().inflate(radius);
            Vec3 collision = bounds.contains(from) ? from : bounds.clip(from, to).orElse(null);
            if (collision == null || from.distanceToSqr(collision) >= distance || !WeaponDamage.citadelCanHit(shooter, candidate)) continue;
            closest = new EntityHitResult(candidate, collision);
            distance = from.distanceToSqr(collision);
        }
        return closest;
    }

    private static BlockHitResult block(ServerLevel level, Entity shooter, Vec3 from, Vec3 to) {
        return new LoadedBlocks(level).clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, shooter));
    }

    private static final class LoadedBlocks implements BlockGetter {
        private final ServerLevel level;
        private int chunkX = Integer.MIN_VALUE;
        private int chunkZ = Integer.MIN_VALUE;
        private LevelChunk last;

        LoadedBlocks(ServerLevel level) { this.level = level; }

        @Override public BlockState getBlockState(BlockPos pos) {
            if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)) return Blocks.BARRIER.defaultBlockState();
            int nextX = pos.getX() >> 4;
            int nextZ = pos.getZ() >> 4;
            if (chunkX != nextX || chunkZ != nextZ) {
                chunkX = nextX;
                chunkZ = nextZ;
                last = level.getChunkSource().getChunkNow(chunkX, chunkZ);
            }
            return last == null ? Blocks.BARRIER.defaultBlockState() : last.getBlockState(pos);
        }

        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    }
}
