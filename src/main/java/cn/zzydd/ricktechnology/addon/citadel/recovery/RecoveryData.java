package cn.zzydd.ricktechnology.addon.citadel.recovery;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.UUID;

final class RecoveryData extends SavedData {
    static final String NAME = "rick_technology_addon_citadel_recovery";
    private static final int SCHEMA = 2;

    record EntityLocation(long chunk, boolean item) {}

    RecoveryCycle cycle = new RecoveryCycle();
    private boolean preserveUnreadable;
    String version = "";
    String targetVersion = "";
    // Only successful structural resets open a new shared fare. Schema 2 saves without this key start at zero.
    long barrelReset;
    boolean changed;
    boolean planning;
    boolean adminTail;
    int completed;
    final LinkedHashMap<Long, BitSet> dirty = new LinkedHashMap<>();
    final LinkedHashMap<Long, BitSet> initial = new LinkedHashMap<>();
    final LinkedHashSet<Long> full = new LinkedHashSet<>();
    final LinkedHashSet<Long> cleanup = new LinkedHashSet<>();
    final LinkedHashSet<Long> extraEntities = new LinkedHashSet<>();
    final LinkedHashMap<Long, LinkedHashSet<Long>> graves = new LinkedHashMap<>();
    final LinkedHashMap<UUID, EntityLocation> entities = new LinkedHashMap<>();
    final Map<Long, LinkedHashSet<UUID>> entitiesByChunk = new LinkedHashMap<>();
    final Map<Long, Integer> itemChunks = new LinkedHashMap<>();
    final Map<UUID, RecoveryOwners.Anchor> outside = new LinkedHashMap<>();

    static RecoveryData get(MinecraftServer server) {
        var path = DimensionType.getStorageFolder(server.overworld().dimension(), server.getWorldPath(LevelResource.ROOT))
            .resolve("data").resolve(NAME + ".dat");
        return server.overworld().getDataStorage().computeIfAbsent(RecoveryData::load, () -> Files.exists(path)
            ? corrupt(new IllegalStateException("Cannot read existing Citadel recovery data at " + path)) : new RecoveryData(), NAME);
    }

    static RecoveryData load(CompoundTag tag) {
        try {
            int schema = tag.getInt("schema");
            if (!tag.contains("schema", Tag.TAG_INT) || schema != SCHEMA) throw new IllegalArgumentException("Unsupported Citadel recovery schema: " + schema);
            if (!tag.contains("remaining", Tag.TAG_INT) || !tag.contains("elapsed", Tag.TAG_INT)
                || !tag.contains("failures", Tag.TAG_INT) || !tag.contains("revision", Tag.TAG_LONG)) {
                throw new IllegalArgumentException("Missing or mistyped Citadel recovery counters");
            }
            var data = new RecoveryData();
            data.version = tag.getString("version");
            data.targetVersion = tag.getString("target");
            data.barrelReset = tag.getLong("barrelReset");
            data.changed = tag.getBoolean("changed");
            data.planning = tag.getBoolean("planning");
            data.adminTail = tag.getBoolean("adminTail");
            data.completed = tag.getInt("completed");
            if (!tag.contains("completed", Tag.TAG_INT) || data.completed < 0) throw new IllegalArgumentException("Invalid Citadel completed count");
            data.cycle = new RecoveryCycle(new RecoveryCycle.Snapshot(
                RecoveryCycle.State.valueOf(tag.getString("state")), RecoveryCycle.Mode.valueOf(tag.getString("mode")),
                tag.getInt("remaining"), tag.getInt("elapsed"), tag.getInt("failures"), tag.getString("failure"),
                tag.getLong("revision"), tag.getBoolean("occupied"), tag.getBoolean("initialFinished")));
            readChunks(tag, "dirty", data.dirty);
            readChunks(tag, "initial", data.initial);
            readSet(tag, "full", data.full);
            readSet(tag, "cleanup", data.cleanup);
            readSet(tag, "extraEntities", data.extraEntities);
            for (long packed : longs(tag, "graves")) data.grave(BlockPos.of(packed), true);
            for (Tag row : rows(tag, "entities")) {
                var entry = (CompoundTag) row;
                if (!entry.contains("chunk", Tag.TAG_LONG) || !entry.contains("item", Tag.TAG_BYTE)) throw new IllegalArgumentException("Invalid Citadel entity record");
                data.entity(entry.getUUID("id"), entry.getLong("chunk"), entry.getBoolean("item"));
            }
            for (Tag row : rows(tag, "outside")) {
                var entry = (CompoundTag) row;
                data.outside.put(entry.getUUID("id"), RecoveryOwners.Anchor.load(entry));
            }
            data.setDirty(false);
            return data;
        } catch (RuntimeException failure) {
            return corrupt(failure);
        }
    }

    private static RecoveryData corrupt(RuntimeException failure) {
        Diagnostics.fatal("CITADEL_DATA_INVALID", failure);
        var data = new RecoveryData();
        data.cycle.begin(RecoveryCycle.Mode.AUTOMATIC);
        data.cycle.fail("state-data", false);
        data.preserveUnreadable = true;
        return data;
    }

    @Override public void setDirty(boolean dirty) { super.setDirty(dirty && !preserveUnreadable); }

    @Override public CompoundTag save(CompoundTag tag) {
        tag.putInt("schema", SCHEMA);
        tag.putString("version", version);
        tag.putString("target", targetVersion);
        tag.putLong("barrelReset", barrelReset);
        tag.putBoolean("changed", changed);
        tag.putBoolean("planning", planning);
        tag.putBoolean("adminTail", adminTail);
        tag.putInt("completed", completed);
        RecoveryCycle.Snapshot snapshot = cycle.snapshot();
        tag.putString("state", snapshot.state().name());
        tag.putString("mode", snapshot.mode().name());
        tag.putInt("remaining", snapshot.remaining());
        tag.putInt("elapsed", snapshot.elapsed());
        tag.putInt("failures", snapshot.failures());
        tag.putString("failure", snapshot.failure());
        tag.putLong("revision", snapshot.revision());
        tag.putBoolean("occupied", snapshot.occupied());
        tag.putBoolean("initialFinished", snapshot.initialFinished());
        writeChunks(tag, "dirty", dirty);
        writeChunks(tag, "initial", initial);
        writeSet(tag, "full", full);
        writeSet(tag, "cleanup", cleanup);
        writeSet(tag, "extraEntities", extraEntities);
        tag.putLongArray("graves", graves.values().stream().flatMapToLong(set -> set.stream().mapToLong(Long::longValue)).toArray());
        var savedEntities = new ListTag();
        entities.forEach((id, entity) -> {
            var row = new CompoundTag();
            row.putUUID("id", id);
            row.putLong("chunk", entity.chunk());
            row.putBoolean("item", entity.item());
            savedEntities.add(row);
        });
        tag.put("entities", savedEntities);
        var savedOwners = new ListTag();
        outside.forEach((id, anchor) -> {
            var row = new CompoundTag();
            row.putUUID("id", id);
            anchor.save(row);
            savedOwners.add(row);
        });
        tag.put("outside", savedOwners);
        return tag;
    }

    void beginBatch(String target, boolean all) {
        if (cycle.mode() == RecoveryCycle.Mode.MANUAL) preserveUnreadable = false;
        var combined = new LinkedHashMap<>(initial);
        dirty.forEach((chunk, cells) -> combined.merge(chunk, cells, RecoveryData::merge));
        initial.clear();
        initial.putAll(combined);
        dirty.clear();
        full.clear();
        cleanup.clear();
        cleanup.addAll(all || !initial.isEmpty() ? entitiesByChunk.keySet() : itemChunks.keySet());
        extraEntities.clear();
        planning = all;
        adminTail = false;
        targetVersion = target;
        completed = 0;
        setDirty();
    }

    int remainingWork() {
        return initial.size() + full.size() + dirty.size() + cleanup.size() + extraEntities.size();
    }

    void block(long chunk, int cell) {
        dirty.computeIfAbsent(chunk, ignored -> new BitSet()).set(cell);
        setDirty();
    }

    void grave(BlockPos pos, boolean exists) {
        long chunk = ChunkPos.asLong(pos);
        if (exists) {
            if (graves.computeIfAbsent(chunk, ignored -> new LinkedHashSet<>()).add(pos.asLong())) setDirty();
        } else {
            var positions = graves.get(chunk);
            if (positions != null && positions.remove(pos.asLong())) {
                if (positions.isEmpty()) graves.remove(chunk);
                setDirty();
            }
        }
    }

    void entity(UUID id, long chunk, boolean item) {
        var value = new EntityLocation(chunk, item);
        var old = entities.put(id, value);
        if (value.equals(old)) return;
        if (old != null) unindex(id, old);
        entitiesByChunk.computeIfAbsent(chunk, ignored -> new LinkedHashSet<>()).add(id);
        if (item) itemChunks.merge(chunk, 1, Integer::sum);
        if (cycle.repairing() && (item || cycle.full() || changed)) extraEntities.add(chunk);
        setDirty();
    }

    void forget(UUID id) {
        var removed = entities.remove(id);
        if (removed == null) return;
        unindex(id, removed);
        setDirty();
    }

    private void unindex(UUID id, EntityLocation removed) {
        var byChunk = entitiesByChunk.get(removed.chunk());
        byChunk.remove(id);
        if (byChunk.isEmpty()) entitiesByChunk.remove(removed.chunk());
        if (removed.item()) itemChunks.computeIfPresent(removed.chunk(), (chunk, count) -> count == 1 ? null : count - 1);
    }

    private static BitSet merge(BitSet first, BitSet second) {
        first.or(second);
        return first;
    }

    private static void readChunks(CompoundTag tag, String key, Map<Long, BitSet> into) {
        for (Tag row : rows(tag, key)) {
            var entry = (CompoundTag) row;
            if (!entry.contains("chunk", Tag.TAG_LONG)) throw new IllegalArgumentException("Missing Citadel chunk position in " + key);
            long chunk = entry.getLong("chunk");
            BitSet cells = BitSet.valueOf(longs(entry, "cells"));
            if (cells.isEmpty() || cells.length() > 384 * 256 || into.put(chunk, cells) != null) {
                throw new IllegalArgumentException("Invalid Citadel cell set for " + new ChunkPos(chunk));
            }
        }
    }

    private static void writeChunks(CompoundTag tag, String key, Map<Long, BitSet> entries) {
        var list = new ListTag();
        entries.forEach((chunk, cells) -> {
            var row = new CompoundTag();
            row.putLong("chunk", chunk);
            row.putLongArray("cells", cells.toLongArray());
            list.add(row);
        });
        tag.put(key, list);
    }

    private static void readSet(CompoundTag tag, String key, LinkedHashSet<Long> into) {
        for (long chunk : longs(tag, key)) into.add(chunk);
    }

    private static long[] longs(CompoundTag tag, String key) {
        if (!tag.contains(key, Tag.TAG_LONG_ARRAY)) throw new IllegalArgumentException("Invalid Citadel array " + key);
        return tag.getLongArray(key);
    }

    private static ListTag rows(CompoundTag tag, String key) {
        if (!(tag.get(key) instanceof ListTag list) || !list.isEmpty() && list.getElementType() != Tag.TAG_COMPOUND) {
            throw new IllegalArgumentException("Invalid Citadel list " + key);
        }
        return list;
    }

    private static void writeSet(CompoundTag tag, String key, LinkedHashSet<Long> entries) {
        tag.putLongArray(key, entries.stream().mapToLong(Long::longValue).toArray());
    }
}
