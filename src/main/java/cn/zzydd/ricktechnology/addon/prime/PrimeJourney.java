package cn.zzydd.ricktechnology.addon.prime;

import cn.zzydd.ricktechnology.addon.citadel.resident.ResidentDoor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Short, straight stage crossings. PrimeActor replicates the pose and enforces the native ResidentDoor opening time. */
final class PrimeJourney {
    static final int WALK_TICKS = 12;
    static final int SINK_TICKS = 20;
    static final int HOLD_OPEN_TICKS = 4;
    private static final int[] HEIGHTS = {0, 1, -1};
    private static final double EDGE = .45;
    private static final double APPROACH = 1.55;

    record Passage(Vec3 start, Vec3 end, Vec3 plane, Direction direction) {
        float yaw() { return direction.toYRot(); }
        AABB corridor() { return body(start).minmax(body(end)); }

        ResidentDoor open(ServerLevel level) {
            return ResidentDoor.open(level, plane.add(0, 1.03, 0), yaw(), false);
        }
    }

    private PrimeJourney() {}

    static Passage arrival(ServerPlayer owner) {
        ServerLevel level = owner.serverLevel();
        double base = Math.toRadians(owner.getYRot());
        for (int radius = 3; radius <= 5; radius++) {
            for (int i = 0; i < 8; i++) {
                double angle = base + i * Math.PI / 4;
                int x = Mth.floor(owner.getX() - Math.sin(angle) * radius);
                int z = Mth.floor(owner.getZ() + Math.cos(angle) * radius);
                Direction direction = horizontal(owner.getX() - (x + .5), owner.getZ() - (z + .5));
                Vec3 travel = Vec3.atLowerCornerOf(direction.getNormal());
                for (int dy : HEIGHTS) {
                    Vec3 plane = new Vec3(x + .5, owner.blockPosition().getY() + dy, z + .5);
                    var candidate = new Passage(plane.subtract(travel.scale(EDGE)), plane.add(travel.scale(APPROACH)), plane, direction);
                    if (clear(level, candidate, owner) && visible(owner, plane) && available(level, candidate)) return candidate;
                }
            }
        }
        return null;
    }

    private static boolean available(ServerLevel level, Passage passage) {
        // Prime has no collision. Check the other actor's full reserved walk, including its eventual standing place.
        AABB corridor = passage.corridor().inflate(.2, 0, .2);
        return level.isPositionEntityTicking(BlockPos.containing(passage.start))
            && level.isPositionEntityTicking(BlockPos.containing(passage.end))
            && level.getEntitiesOfClass(PrimeActor.class, corridor.inflate(2.1, 0, 2.1),
                actor -> actor.occupies(corridor)).isEmpty()
            && level.getEntitiesOfClass(ResidentDoor.class, corridor).isEmpty();
    }

    private static boolean visible(ServerPlayer owner, Vec3 plane) {
        Vec3 eyes = owner.getEyePosition();
        Vec3 center = plane.add(0, 1.03, 0);
        ServerLevel level = owner.serverLevel();
        return loaded(level, new AABB(eyes, center)) && level.clip(new ClipContext(eyes, center,
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner)).getType() == HitResult.Type.MISS;
    }

    static Passage departure(PrimeActor actor, ServerPlayer owner) {
        ServerLevel level = owner.serverLevel();
        Direction ahead = Direction.fromYRot(actor.getYRot());
        for (int i = 0; i < 4; i++) {
            Direction direction = switch (i) {
                case 1 -> ahead.getClockWise();
                case 2 -> ahead.getCounterClockWise();
                case 3 -> ahead.getOpposite();
                default -> ahead;
            };
            Vec3 travel = Vec3.atLowerCornerOf(direction.getNormal());
            Vec3 start = actor.position();
            Vec3 plane = start.add(travel.scale(APPROACH));
            var candidate = new Passage(start, plane.add(travel.scale(EDGE)), plane, direction);
            if (clear(level, candidate, owner)) return candidate;
        }
        return null;
    }

    private static Direction horizontal(double x, double z) {
        return Math.abs(x) > Math.abs(z) ? (x > 0 ? Direction.EAST : Direction.WEST)
            : (z > 0 ? Direction.SOUTH : Direction.NORTH);
    }

    private static boolean clear(ServerLevel level, Passage passage, ServerPlayer owner) {
        AABB corridor = passage.corridor();
        boolean alongX = passage.direction.getAxis() == Direction.Axis.X;
        AABB doorway = new AABB(passage.plane.add(alongX ? -.12 : -1.05, .02, alongX ? -1.05 : -.12),
            passage.plane.add(alongX ? .12 : 1.05, 2.06, alongX ? 1.05 : .12));
        if (owner.getBoundingBox().intersects(corridor) || !empty(level, corridor) || !empty(level, doorway)) return false;
        for (int i = 0; i <= 8; i++) {
            // At most two blocks of travel. Sample support across every crossed column before opening the door.
            if (!supported(level, passage.start.lerp(passage.end, i / 8.0))) return false;
        }
        return true;
    }

    static Vec3 nearby(ServerPlayer owner) {
        double base = Math.toRadians(owner.getYRot());
        for (int radius = 2; radius <= 4; radius++) {
            for (int i = 0; i < 8; i++) {
                double angle = base + i * Math.PI / 4;
                int x = Mth.floor(owner.getX() - Math.sin(angle) * radius);
                int z = Mth.floor(owner.getZ() + Math.cos(angle) * radius);
                for (int dy : HEIGHTS) {
                    Vec3 feet = new Vec3(x + .5, owner.blockPosition().getY() + dy, z + .5);
                    if (stands(owner.serverLevel(), feet)) return feet;
                }
            }
        }
        return null;
    }

    static boolean stands(ServerLevel level, Vec3 feet) {
        return empty(level, body(feet)) && supported(level, feet);
    }

    private static boolean supported(ServerLevel level, Vec3 feet) {
        BlockPos pos = BlockPos.containing(feet);
        return !level.isOutsideBuildHeight(pos.below())
            && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
            && level.getFluidState(pos).isEmpty() && level.getFluidState(pos.above()).isEmpty();
    }

    private static AABB body(Vec3 feet) {
        return new AABB(feet.x - .3, feet.y, feet.z - .3, feet.x + .3, feet.y + 1.8, feet.z + .3);
    }

    private static boolean empty(ServerLevel level, AABB box) {
        return box.minY >= level.getMinBuildHeight() && box.maxY <= level.getMaxBuildHeight()
            && level.getWorldBorder().isWithinBounds(box) && loaded(level, box) && level.noCollision(box);
    }

    private static boolean loaded(ServerLevel level, AABB box) {
        // Block collision walks the neighboring columns too, including shapes extending outside their block.
        for (int x = Mth.floor(box.minX - 1) >> 4; x <= Mth.floor(box.maxX + 1) >> 4; x++) {
            for (int z = Mth.floor(box.minZ - 1) >> 4; z <= Mth.floor(box.maxZ + 1) >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
            }
        }
        return true;
    }
}
