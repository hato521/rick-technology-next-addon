package cn.zzydd.ricktechnology.addon.parallel.end;

import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.phys.AABB;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** Source reads only. Per request <= 4096 entities and 16 MiB; no tickets, getChunk or entity deserialization. */
public final class ParallelEndSource {
    public static final int MAX_ENTITIES = 4096;
    private ParallelEndSource() {}

    public static PersistentEntitySectionManager<Entity> entities(ServerLevel level) {
        if (!((Object)level instanceof ParallelEndAccess.Level bridge))
            throw new IllegalStateException("ParallelEndLevelMixin is not installed");
        return bridge.rtaddon$endEntities();
    }

    public static CompletableFuture<Optional<CompoundTag>> terrain(ServerLevel source, ChunkPos pos) {
        WorldMountAdapter.requireServerThread(source.getServer());
        LevelChunk live = source.getChunkSource().getChunkNow(pos.x, pos.z);
        // The serialization itself happens now, not in an executor continuation.
        if (live != null) return CompletableFuture.completedFuture(Optional.of(ChunkSerializer.write(source, live).copy()));
        return source.getChunkSource().chunkMap.read(pos).thenApply(value -> value.map(CompoundTag::copy));
    }

    public static CompletableFuture<ListTag> specialEntities(ServerLevel source, ChunkPos pos) {
        WorldMountAdapter.requireServerThread(source.getServer());
        var manager = entities(source);
        if (manager.areEntitiesLoaded(pos.toLong())) {
            // EntityLookup's visible view can omit already-loaded HIDDEN sections while unloading.
            // Read exactly this chunk's actual sections instead, with an aborting total-entity budget.
            if (!((Object)manager instanceof ParallelEndAccess.Entities bridge))
                return CompletableFuture.failedFuture(new IOException("Missing loaded End section bridge"));
            ListTag tags = new ListTag();
            int count = 0;
            try (var sections = bridge.rtaddon$endSections().getExistingSectionsInChunk(pos.toLong())) {
                var iterator = sections.iterator();
                while (iterator.hasNext()) {
                    try (var section = iterator.next().getEntities()) {
                        var values = section.iterator();
                        while (values.hasNext()) {
                            Entity entity = values.next();
                            if (++count > MAX_ENTITIES) throw new IllegalStateException("Loaded End entity budget exceeded");
                            if (!(entity instanceof EndCrystal || entity instanceof ItemFrame || entity instanceof EnderDragon)) continue;
                            if (!entity.chunkPosition().equals(pos)) throw new IllegalStateException("Source End entity section mismatch");
                            CompoundTag saved = new CompoundTag();
                            if (entity.save(saved)) tags.add(saved);
                        }
                    }
                }
            }
            return CompletableFuture.completedFuture(filter(tags));
        }
        if (!((Object)manager instanceof ParallelEndAccess.Entities storageAccess)
                || !((Object)storageAccess.rtaddon$endStorage() instanceof ParallelEndAccess.Storage storage))
            return CompletableFuture.failedFuture(new IOException("Missing ordered End entity storage bridge"));
        // This is the SAME IOWorker used by vanilla saves: pending writes and this read are ordered.
        var fixer = source.getServer().getFixerUpper();
        return storage.rtaddon$endWorker().loadAsync(pos).thenApply(optional -> {
            if (optional.isEmpty()) return new ListTag();
            CompoundTag raw = optional.get();
            int[] position = raw.getIntArray("Position");
            if (position.length != 2 || position[0] != pos.x || position[1] != pos.z)
                throw new IllegalStateException("End entity region coordinate mismatch " + pos);
            if (raw.sizeInBytes() > ParallelEndFiles.MAX_RECORD_BYTES)
                throw new IllegalStateException("End entity NBT budget exceeded");
            CompoundTag fixed = DataFixTypes.ENTITY_CHUNK.updateToCurrentVersion(fixer, raw, raw.getInt("DataVersion"));
            return filter(fixed.getList("Entities", Tag.TAG_COMPOUND));
        });
    }

    /** Typed allow-list, not a generic entity loader. Passengers, inventories and source identities are never spawned. */
    public static ListTag filter(ListTag entities) {
        if (entities.size() > MAX_ENTITIES) throw new IllegalArgumentException("End entity count budget exceeded");
        ListTag result = new ListTag();
        long bytes = 0;
        for (Tag entry : entities) {
            if (!(entry instanceof CompoundTag tag)) throw new IllegalArgumentException("Invalid End entity record");
            String id = tag.getString("id");
            if (!id.equals("minecraft:end_crystal") && !id.equals("minecraft:ender_dragon")
                    && !(id.equals("minecraft:item_frame") && tag.getCompound("Item").getString("id").equals("minecraft:elytra")))
                continue;
            CompoundTag copy = tag.copy();
            copy.remove("Passengers");
            bytes += copy.sizeInBytes();
            if (bytes > ParallelEndFiles.MAX_RECORD_BYTES) throw new IllegalArgumentException("End entity byte budget exceeded");
            result.add(copy);
        }
        return result;
    }

    static CompoundTag record(ChunkPos pos, long tick, Optional<CompoundTag> terrain, ListTag entities) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Schema", 1); tag.putLong("Chunk", pos.toLong()); tag.putLong("Tick", tick);
        Optional<CompoundTag> complete = terrain.filter(value -> {
            if (value.getInt("xPos") != pos.x || value.getInt("zPos") != pos.z)
                throw new IllegalArgumentException("End terrain coordinate mismatch");
            return ChunkStatus.byName(value.getString("Status")) == ChunkStatus.FULL;
        });
        tag.putBoolean("Present", complete.isPresent());
        complete.ifPresent(value -> tag.put("Data", value));
        tag.put("SpecialEntities", entities);
        return tag;
    }

    static Optional<CompoundTag> terrainFromRecord(CompoundTag tag, ChunkPos pos) {
        if (tag.getInt("Schema") != 1 || !tag.contains("Chunk", Tag.TAG_LONG)
                || tag.getLong("Chunk") != pos.toLong() || !tag.contains("Present", Tag.TAG_BYTE))
            throw new IllegalArgumentException("Invalid End frozen chunk " + pos);
        if (!tag.getBoolean("Present")) return Optional.empty();
        CompoundTag data = tag.getCompound("Data");
        if (data.getInt("xPos") != pos.x || data.getInt("zPos") != pos.z
                || ChunkStatus.byName(data.getString("Status")) != ChunkStatus.FULL)
            throw new IllegalArgumentException("Invalid End frozen terrain " + pos);
        return Optional.of(data.copy());
    }

    public static BlockPos hangingPosition(CompoundTag tag) {
        return new BlockPos(tag.getInt("TileX"), tag.getInt("TileY"), tag.getInt("TileZ"));
    }
}
