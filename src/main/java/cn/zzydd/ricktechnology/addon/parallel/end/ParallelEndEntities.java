package cn.zzydd.ricktechnology.addon.parallel.end;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Per-chunk/per-object durable at-most-once admission, never a population replenisher. */
final class ParallelEndEntities {
    private static final int MAX_PENDING = 1024;
    private static final Map<ServerLevel, LinkedHashMap<Long, CompoundTag>> PENDING = new IdentityHashMap<>();
    private ParallelEndEntities() {}

    static void enqueue(ServerLevel level, LevelChunk chunk) throws IOException {
        var prepared = ParallelEndService.prepared(level);
        if (prepared.kind() != Kind.MIRROR || ParallelEndService.inFrozenArena(chunk.getPos())) return;
        // Even empty/no-city source chunks have a frozen record. Missing records never authorize a live reread.
        Path frozenFile = ParallelEndCity.file(prepared, chunk.getPos());
        CompoundTag frozen = ParallelEndFiles.read(frozenFile);
        ParallelEndCity.validate(frozen, prepared, chunk.getPos());
        if (frozen.getBoolean("Empty")) return;
        Path journalFile = journal(prepared, chunk.getPos());
        CompoundTag state;
        if (Files.exists(journalFile)) {
            state = ParallelEndFiles.read(journalFile);
            ParallelEndCity.validate(state, prepared, chunk.getPos());
            if (state.getBoolean("Complete")) return;
        } else {
            state = frozen.copy();
            state.putBoolean("Complete", false);
            ParallelEndFiles.write(journalFile, state);
        }
        var queue = PENDING.computeIfAbsent(level, ignored -> new LinkedHashMap<>());
        if (!queue.containsKey(chunk.getPos().toLong()) && queue.size() >= MAX_PENDING)
            throw new IOException("End-city pending materialization budget exceeded");
        queue.putIfAbsent(chunk.getPos().toLong(), state);
    }

    static void tick(ServerLevel level) throws IOException {
        var queue = PENDING.get(level);
        if (queue == null || queue.isEmpty()) return;
        int budget = Math.min(4, queue.size());
        for (int i = 0; i < budget; i++) {
            var entry = queue.entrySet().iterator().next();
            long key = entry.getKey();
            CompoundTag state = entry.getValue();
            queue.remove(key);
            ChunkPos pos = new ChunkPos(key);
            if (level.getChunkSource().getChunkNow(pos.x, pos.z) == null) continue;
            if (!neighborsLoaded(level, pos) || !ParallelEndSource.entities(level).areEntitiesLoaded(key)) {
                queue.put(key, state);
                continue;
            }
            Path path = journal(ParallelEndService.prepared(level), pos);
            int spawned = 0;
            for (Tag element : state.getList("Objects", Tag.TAG_COMPOUND)) {
                CompoundTag object = (CompoundTag)element;
                if (object.getBoolean("Claimed")) continue;
                if (!object.hasUUID("LocalUUID") || !object.contains("Position", Tag.TAG_LONG))
                    throw new IOException("Invalid city object identity");
                BlockPos position = BlockPos.of(object.getLong("Position"));
                if (!new ChunkPos(position).equals(pos)) throw new IOException("City object escaped its chunk");
                Entity entity = create(level, object, position);
                // Invalid attachment is a final skip, not permission to repair a building later.
                // Commit before exposing the entity to Forge/player code. A power loss in this small window
                // can lose an unflushed new entity, but can NEVER respawn a player-killed frame/sentry.
                object.putBoolean("Claimed", true);
                object.putBoolean("Skipped", entity == null);
                ParallelEndFiles.write(path, state);
                if (entity != null && !ParallelEndSource.entities(level).isLoaded(object.getUUID("LocalUUID"))) {
                    entity.setUUID(object.getUUID("LocalUUID"));
                    if (level.addFreshEntity(entity)) spawned++;
                }
            }
            state.putBoolean("Complete", true);
            ParallelEndFiles.write(path, state);
            if (spawned > 0) Diagnostics.debug("PARALLEL_END_CITY_MATERIALIZED", "chunk", pos, "entities", spawned);
        }
    }

    private static Entity create(ServerLevel level, CompoundTag object, BlockPos pos) throws IOException {
        if (level.isOutsideBuildHeight(pos)) return null;
        if (object.getString("Type").equals("sentry")) {
            Shulker sentry = EntityType.SHULKER.create(level);
            if (sentry == null) throw new IOException("Unable to create native sentry");
            sentry.setPos(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
            if (!((Object)sentry instanceof ParallelEndAccess.Sentry bridge))
                throw new IOException("ParallelEndShulkerMixin is not installed");
            for (Direction direction : Direction.values()) {
                if (bridge.rtaddon$endCanStay(pos, direction)) {
                    bridge.rtaddon$endAttach(direction);
                    return sentry;
                }
            }
            return null;
        }
        if (object.getString("Type").equals("frame")) {
            if (!object.getCompound("Item").getString("id").equals("minecraft:elytra"))
                throw new IOException("Non-elytra in certified ship frame");
            Direction facing = Direction.from3DDataValue(object.getByte("Facing"));
            if (facing.getAxis().isVertical()) throw new IOException("Invalid End-ship frame facing");
            ItemFrame frame = new ItemFrame(level, pos, facing);
            CompoundTag safe = object.copy();
            safe.putInt("TileX", pos.getX()); safe.putInt("TileY", pos.getY()); safe.putInt("TileZ", pos.getZ());
            frame.readAdditionalSaveData(safe);
            // Fixed source frames still require a real surviving wall in this target.
            if (!level.getBlockState(pos.relative(facing.getOpposite())).isSolid()
                    || !frame.survives()) return null;
            return frame;
        }
        throw new IOException("Unsupported parallel End entity type");
    }

    private static boolean neighborsLoaded(ServerLevel level, ChunkPos pos) {
        for (int x = pos.x - 1; x <= pos.x + 1; x++)
            for (int z = pos.z - 1; z <= pos.z + 1; z++)
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
        return true;
    }
    private static Path journal(ParallelEndService.Prepared prepared, ChunkPos pos) {
        return ParallelEndFiles.directory(prepared.endRoot()).resolve("city-materialized").resolve(pos.x + "." + pos.z + ".dat");
    }
    // Queued work is fully persisted and may safely resume after unload; do not pin an empty universe forever.
    static boolean busy(ServerLevel level) { return false; }
    static void detach(ServerLevel level) { PENDING.remove(level); }
}
