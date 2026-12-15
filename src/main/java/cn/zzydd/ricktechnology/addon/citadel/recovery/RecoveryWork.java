package cn.zzydd.ricktechnology.addon.citadel.recovery;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

final class RecoveryWork implements AutoCloseable {
    private enum Queue { FULL, INITIAL_BLOCKS, INITIAL_ENTITIES, TAIL_BLOCKS, TAIL_ENTITIES }

    private final CitadelRecovery owner;
    private final ServerLevel city;
    private final RecoveryData data;
    private final RecoveryOwners owners;
    private final CitadelRecovery.Baseline source;
    private final LinkedHashMap<Long, Job> jobs = new LinkedHashMap<>();
    private CompletableFuture<LinkedHashSet<Long>> inventory;
    private long settleUntil = -1;
    private long slowestNanos;
    private int steppedTicks;
    private long chargedUnits;
    private String stage = "prepare";

    RecoveryWork(CitadelRecovery owner, ServerLevel city, RecoveryData data, RecoveryOwners owners,
                 CitadelRecovery.Baseline source) {
        this.owner = owner;
        this.city = city;
        this.data = data;
        this.owners = owners;
        this.source = source;
    }

    String stage() { return stage; }
    String progress() { return "completed=" + data.completed + ", pending=" + data.remainingWork(); }

    void mutated(BlockPos position) {
        Job current = jobs.get(ChunkPos.asLong(position));
        if (current != null) current.late.set(CitadelRecovery.cell(city, position));
    }

    boolean tick() {
        long start = System.nanoTime();
        var budget = new Budget(start, data.cycle.fast(), data.remainingWork());
        try {
            if (data.planning && !plan()) return false;
            var queue = activeQueue();
            if (queue == null) {
                if (settleUntil < 0) settleUntil = city.getGameTime() + (data.changed ? 20 : 0);
                return city.getGameTime() >= settleUntil;
            }
            settleUntil = -1;
            if (queue.ordinal() >= Queue.TAIL_BLOCKS.ordinal() && data.adminTail && !data.cycle.initialFinished()) {
                data.cycle.finishInitial();
                data.setDirty();
            }
            schedule(queue, budget);
            for (long packed : new ArrayList<>(jobs.keySet())) {
                if (!budget.available()) break;
                var job = jobs.remove(packed);
                jobs.put(packed, job);
                if (job.tick(budget)) {
                    done(job);
                    jobs.remove(packed);
                    job.close();
                }
            }
            return false;
        } finally {
            steppedTicks++;
            chargedUnits += budget.used;
            slowestNanos = Math.max(slowestNanos, System.nanoTime() - start);
        }
    }

    private boolean plan() {
        stage = "prepare";
        if (inventory == null) {
            var root = city.getServer().getWorldPath(LevelResource.ROOT);
            inventory = RecoveryIo.inventory(DimensionType.getStorageFolder(city.dimension(), root));
            return false;
        }
        if (!inventory.isDone()) return false;
        data.full.addAll(data.initial.keySet());
        data.full.addAll(inventory.join());
        data.full.addAll(data.cleanup);
        data.full.addAll(data.graves.keySet());
        data.initial.clear();
        data.cleanup.clear();
        data.planning = false;
        data.setDirty();
        return true;
    }

    private Queue activeQueue() {
        if (!jobs.isEmpty()) return jobs.values().iterator().next().queue;
        if (!data.full.isEmpty()) return Queue.FULL;
        if (!data.initial.isEmpty()) return Queue.INITIAL_BLOCKS;
        if (!data.cleanup.isEmpty()) return Queue.INITIAL_ENTITIES;
        if (!data.dirty.isEmpty()) return Queue.TAIL_BLOCKS;
        if (!data.extraEntities.isEmpty()) return Queue.TAIL_ENTITIES;
        return null;
    }

    private Set<Long> entries(Queue queue) {
        return switch (queue) {
            case FULL -> data.full;
            case INITIAL_BLOCKS -> data.initial.keySet();
            case INITIAL_ENTITIES -> data.cleanup;
            case TAIL_BLOCKS -> data.dirty.keySet();
            case TAIL_ENTITIES -> data.extraEntities;
        };
    }

    private void schedule(Queue queue, Budget budget) {
        stage = "prepare";
        int limit = Math.min(data.cycle.fast() ? 24 : 4, entries(queue).size());
        for (long packed : entries(queue)) {
            if (jobs.size() >= limit || !budget.available()) break;
            if (!jobs.containsKey(packed)) {
                BitSet recorded = switch (queue) {
                    case INITIAL_BLOCKS -> data.initial.get(packed);
                    case TAIL_BLOCKS -> data.dirty.get(packed);
                    default -> null;
                };
                jobs.put(packed, new Job(packed, queue, recorded == null ? null : (BitSet) recorded.clone()));
                budget.spend(128);
            }
        }
    }

    private void done(Job job) {
        switch (job.queue) {
            case FULL -> data.full.remove(job.packed);
            case INITIAL_BLOCKS -> data.initial.remove(job.packed);
            case INITIAL_ENTITIES -> data.cleanup.remove(job.packed);
            case TAIL_BLOCKS -> {
                BitSet unserved = data.dirty.remove(job.packed);
                if (unserved != null) {
                    job.cells.andNot(job.late);
                    unserved.andNot(job.cells);
                    if (!unserved.isEmpty()) data.dirty.put(job.packed, unserved);
                }
            }
            case TAIL_ENTITIES -> {
                data.extraEntities.remove(job.packed);
                if (job.entities.hasMore()) data.extraEntities.add(job.packed);
            }
        }
        if (data.completed < Integer.MAX_VALUE) data.completed++;
        data.setDirty();
    }

    void report() {
        Diagnostics.info("CITADEL_REPAIR_COMPLETE", "mode", data.cycle.mode(), "mapChanged", data.changed,
            "completed", data.completed, "initialTicks", data.cycle.elapsed(), "workerTicks", steppedTicks,
            "workerMaxMicros", slowestNanos / 1000, "workUnits", chargedUnits);
    }

    @Override public void close() {
        jobs.values().forEach(Job::close);
        jobs.clear();
    }

    private final class Job implements AutoCloseable {
        private final long packed;
        private final Queue queue;
        private final BitSet cells;
        private final BitSet late = new BitSet();
        private final RecoveryIo.Lease lease;
        private final CompletableFuture<CitadelRecovery.Template> template;
        private RecoveryBlocks blocks;
        private boolean blockDone;
        private RecoveryEntityWork entities;

        Job(long packed, Queue queue, BitSet cells) {
            this.packed = packed;
            this.queue = queue;
            this.cells = cells;
            var chunk = new ChunkPos(packed);
            blockDone = queue == Queue.INITIAL_ENTITIES || queue == Queue.TAIL_ENTITIES;
            template = blockDone ? null : CompletableFuture.supplyAsync(() -> source.chunk(chunk), Util.ioPool());
            lease = new RecoveryIo.Lease(city, chunk, 1);
        }

        boolean tick(Budget budget) {
            stage = "prepare";
            var loaded = lease.loaded();
            if (loaded == null) return false;
            if (!blockDone) {
                if (!template.isDone()) return false;
                if (blocks == null) blocks = new RecoveryBlocks(owner, city, data, loaded, template.join(), cells, late);
                stage = blocks.stage();
                blockDone = blocks.tick(budget);
                if (!blockDone) return false;
            }
            if (queue == Queue.INITIAL_BLOCKS || queue == Queue.TAIL_BLOCKS) return true;
            stage = "entities";
            if (!lease.entitiesLoaded()) return false;
            if (entities == null) entities = new RecoveryEntityWork(city, data, owners, packed, data.changed || data.cycle.full());
            return entities.tick(budget);
        }

        @Override public void close() {
            if (entities != null) entities.close();
            lease.close();
        }
    }

    static final class Budget {
        private final long until;
        private final int units;
        private int used;
        private int nextClockCheck;

        Budget(long start, boolean fast, int pending) {
            until = start + (fast ? 18_000_000 : 3_000_000);
            units = fast ? (int) Math.min(196_608, 16_384L + pending * 1024L)
                : (int) Math.min(49_152, 8192L + pending * 256L);
        }

        boolean available() {
            if (used >= units) return false;
            if (used < nextClockCheck) return true;
            if (System.nanoTime() >= until) return false;
            nextClockCheck = used + 16;
            return true;
        }
        void spend(int amount) { used += amount; }
    }
}
