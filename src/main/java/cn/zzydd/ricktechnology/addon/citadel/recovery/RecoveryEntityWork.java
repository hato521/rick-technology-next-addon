package cn.zzydd.ricktechnology.addon.citadel.recovery;

import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeHooks;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

final class RecoveryEntityWork implements AutoCloseable {
    private final ServerLevel city;
    private final RecoveryData data;
    private final RecoveryOwners owners;
    private final long chunk;
    private final boolean reset;
    private final ArrayDeque<UUID> queue = new ArrayDeque<>();
    private final Set<UUID> visited = new HashSet<>();
    private Return returning;
    private boolean changed;
    private CompletableFuture<Void> stored;

    RecoveryEntityWork(ServerLevel city, RecoveryData data, RecoveryOwners owners, long chunk, boolean reset) {
        this.city = city;
        this.data = data;
        this.owners = owners;
        this.chunk = chunk;
        this.reset = reset;
        enqueue();
    }

    boolean tick(RecoveryWork.Budget budget) {
        while (budget.available() && !queue.isEmpty()) {
            UUID id = queue.peekFirst();
            Entity entity = city.getEntity(id);
            var location = data.entities.get(id);
            budget.spend(32);
            if (entity != null && location != null && location.chunk() == chunk && (reset || entity instanceof ItemEntity)) {
                UUID owner = entity instanceof OwnableEntity pet ? pet.getOwnerUUID() : null;
                if (owner != null && entity.isAlive()) {
                    if (returning == null) returning = new Return(entity, owner);
                    if (!returning.tick()) return false;
                } else {
                    entity.discard();
                }
                changed = true;
                stored = null;
            } else if (location != null && location.chunk() == chunk && entity == null) {
                data.forget(id);
            }
            if (returning != null) {
                returning.close();
                returning = null;
            }
            visited.add(queue.removeFirst());
        }
        if (!queue.isEmpty()) return false;
        if (hasMore()) {
            enqueue();
            return false;
        }
        if (!changed) return true;
        if (stored == null) stored = persist(city, chunk);
        if (stored == null || !stored.isDone()) return false;
        stored.join();
        return true;
    }

    boolean hasMore() {
        var indexed = data.entitiesByChunk.get(chunk);
        if (indexed == null) return false;
        for (UUID id : indexed) if (!visited.contains(id)) return true;
        return false;
    }

    private void enqueue() {
        var indexed = data.entitiesByChunk.get(chunk);
        if (indexed != null) for (UUID id : indexed) if (!visited.contains(id)) queue.addLast(id);
    }

    @Override public void close() {
        if (returning != null) returning.close();
    }

    private static CompletableFuture<Void> persist(ServerLevel level, long chunk) {
        var manager = (ParallelEndAccess.Entities) ((ParallelEndAccess.Level) level).rtaddon$endEntities();
        var storage = (ParallelEndAccess.Storage) manager.rtaddon$endStorage();
        return manager.rtaddon$storeEntitySections(chunk, entity -> {}) ? storage.rtaddon$endWorker().synchronize(true) : null;
    }

    private final class Return implements AutoCloseable {
        private final Entity original;
        private final UUID ownerId;
        private final CompletableFuture<RecoveryOwners.Anchor> desired;
        private ServerLevel destination;
        private RecoveryOwners.Anchor anchor;
        private RecoveryIo.Lease lease;
        private long destChunk;
        private long deadline;
        private boolean fallback;
        private CompletableFuture<Void> saved;
        private Entity replacement;

        Return(Entity original, UUID ownerId) {
            this.original = original;
            this.ownerId = ownerId;
            desired = owners.preferred(ownerId);
        }

        boolean tick() {
            if (lease == null) {
                if (!desired.isDone()) return false;
                prepare(owners.destination(ownerId, desired.join()));
            }
            if (replacement == null) {
                if (lease.loaded() == null || !lease.entitiesLoaded()) {
                    if (city.getGameTime() >= deadline) useFallback();
                    return false;
                }
                replacement = existing();
                if (replacement == null) {
                    Vec3 landing = landing();
                    if (landing == null) {
                        useFallback();
                        return false;
                    }
                    replacement = move(landing);
                }
            }
            if (saved == null) saved = persist(destination, replacement.chunkPosition().toLong());
            if (saved == null || !saved.isDone()) return false;
            saved.join();
            original.unRide();
            original.setRemoved(Entity.RemovalReason.CHANGED_DIMENSION);
            return true;
        }

        private Entity existing() {
            Entity found = destination.getEntity(original.getUUID());
            if (found != null && (!(found instanceof OwnableEntity pet) || !ownerId.equals(pet.getOwnerUUID())
                || found.getType() != original.getType())) throw new IllegalStateException("Conflicting recovery entity " + original.getUUID());
            return found;
        }

        private Entity move(Vec3 landing) {
            if (!ForgeHooks.onTravelToDimension(original, destination.dimension())) {
                throw new IllegalStateException("Owner return denied by dimension hook: " + original.getUUID());
            }
            Entity copy = original.getType().create(destination);
            if (copy == null) throw new IllegalStateException("Cannot reconstruct owned entity " + original.getUUID());
            copy.restoreFrom(original);
            copy.moveTo(landing.x, landing.y, landing.z, original.getYRot(), original.getXRot());
            copy.setDeltaMovement(Vec3.ZERO);
            EntityIdentity.mark(copy);
            if (!destination.addFreshEntity(copy)) throw new IllegalStateException("Destination cannot accept owned entity " + original.getUUID());
            return copy;
        }

        private Vec3 landing() {
            Vec3 exact = new Vec3(anchor.x(), anchor.y(), anchor.z());
            if (safe(exact)) return exact;
            for (BlockPos choice : BlockPos.withinManhattan(anchor.position(), 3, 3, 3)) {
                if (ChunkPos.asLong(choice) != destChunk) continue;
                Vec3 point = Vec3.atBottomCenterOf(choice);
                if (safe(point)) return point;
            }
            return null;
        }

        private boolean safe(Vec3 point) {
            BlockPos pos = BlockPos.containing(point);
            if (destination.isOutsideBuildHeight(pos) || !destination.getWorldBorder().isWithinBounds(pos)
                || (pos.getX() & 15) == 0 || (pos.getX() & 15) == 15 || (pos.getZ() & 15) == 0 || (pos.getZ() & 15) == 15) return false;
            return destination.getBlockState(pos.below()).isFaceSturdy(destination, pos.below(), net.minecraft.core.Direction.UP)
                && !destination.getBlockState(pos.below()).is(Blocks.MAGMA_BLOCK) && destination.getFluidState(pos).isEmpty()
                && destination.noCollision(null, original.getBoundingBox().move(point.subtract(original.position())));
        }

        private void useFallback() {
            var fallbackAnchor = owners.destination(ownerId, null);
            if (fallback || fallbackAnchor.equals(anchor)) fallbackAnchor = owners.spawn();
            if (fallbackAnchor.equals(anchor)) throw new IllegalStateException("Owner return has no safe standable location: " + ownerId);
            fallback = true;
            close();
            prepare(fallbackAnchor);
        }

        private void prepare(RecoveryOwners.Anchor target) {
            anchor = target;
            destination = city.getServer().getLevel(anchor.dimension());
            destChunk = ChunkPos.asLong(anchor.position());
            lease = new RecoveryIo.Lease(destination, new ChunkPos(destChunk), 1);
            deadline = city.getGameTime() + 80;
        }

        @Override public void close() {
            if (lease != null) lease.close();
        }
    }
}
