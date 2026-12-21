package cn.zzydd.ricktechnology.addon.citadel.recovery;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.citadel.map.ReturnSites;
import cn.zzydd.ricktechnology.addon.citadel.map.ReturnSites.Site;
import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * A move keeps at most the directory, the source and one candidate loaded. The source journal
 * is durable before delivery, the destination receipt before directory publication. A restart
 * after delivery must accept the receipt even if players have since emptied or broken the barrel.
 */
final class ReturnMove implements AutoCloseable {
    private static final TicketType<ChunkPos> TICKET = TicketType.create("rtaddon_citadel_fare",
        Comparator.comparingLong(ChunkPos::toLong));

    private enum Step { READ, CHOOSE, DELIVER, PUBLISH, FINISH }

    private final ServerLevel city;
    private final Set<ChunkPos> tickets = new LinkedHashSet<>();
    private final ArrayDeque<Site> choices = new ArrayDeque<>();
    private Step step = Step.READ;
    private CompletableFuture<Void> save;
    private LevelChunk directory, source, target;
    private ReturnLedger record, result;
    private Site candidate;
    private boolean retry, resumed;
    private int waiting;

    ReturnMove(ServerLevel city) {
        this.city = city;
    }

    boolean retry() { return retry; }
    ReturnLedger result() { return result; }

    private LevelChunk load(ChunkPos pos) {
        var chunks = city.getChunkSource();
        if (tickets.add(pos)) chunks.addRegionTicket(TICKET, pos, 1, pos);
        var chunk = chunks.getChunkNow(pos.x, pos.z);
        return chunk != null && city.areEntitiesLoaded(pos.toLong()) ? chunk : null;
    }

    boolean tick(CitadelRecovery owner, RecoveryData data) {
        if (++waiting > 600) {
            result = null;
            return skipped("timeout", true);
        }
        if (save != null) {
            if (!save.isDone()) return false;
            save.join();
            save = null;
        }
        return switch (step) {
            case READ -> read(owner, data);
            case CHOOSE -> choose(owner, data);
            case DELIVER -> deliver(owner, data);
            case PUBLISH -> publish();
            case FINISH -> finish();
        };
    }

    private boolean read(CitadelRecovery owner, RecoveryData data) {
        directory = load(ReturnLedger.DIRECTORY);
        if (directory == null) return false;
        source = load(ReturnLedger.source(directory));
        if (source == null) return false;
        record = ReturnLedger.read(source);
        if (record != null && record.moving()) {
            candidate = record.site();
            resumed = true;
            // A pending journal may already have been delivered. Always check it first.
            step = Step.DELIVER;
            return false;
        }
        if (record != null && !record.legacy() && record.placed() >= data.barrelReset) {
            result = record;
            if (!ReturnPlacement.complete(source, record)) {
                if (!ReturnPlacement.safe(city, data, record.site(), record)) return skipped("occupied", false);
                ReturnPlacement.install(owner, city, source, record);
            }
            return true;
        }
        if (record != null && ReturnPlacement.busy(city, source, record)) return skipped("in-use", true);
        if (record != null && record.legacy() && record.placed() > data.barrelReset) return skipped("old-epoch", false);
        prepare(record == null ? null : record.site().barrel());
        return false;
    }

    private void prepare(BlockPos exclude) {
        var sites = new ArrayList<>(ReturnSites.all());
        sites.removeIf(site -> site.barrel().equals(exclude));
        Collections.shuffle(sites);
        choices.addAll(sites);
        step = Step.CHOOSE;
    }

    private boolean choose(CitadelRecovery owner, RecoveryData data) {
        if (candidate == null) {
            candidate = choices.poll();
            if (candidate == null) return skipped("no-safe-site", true);
            waiting = 0;
        }
        target = load(new ChunkPos(candidate.barrel()));
        if (target == null) return false;
        // Discover a conflict before touching the source inventory.
        if (target != source && ParallelChunkState.state(target).contains(ReturnLedger.KEY)
            && !ReturnLedger.read(target).moving()) throw new IllegalStateException("Conflicting live return barrel");
        if (!ReturnPlacement.safe(city, data, candidate, null)) {
            releaseCandidate();
            return false;
        }
        boolean transit = record != null && record.moving();
        if (!transit && record != null && ReturnPlacement.busy(city, source, record)) return skipped("in-use", true);
        var cargo = transit ? record.cargo() : ReturnPlacement.take(owner, city, data, source, record);
        long epoch = record == null ? data.barrelReset : Math.max(data.barrelReset, record.placed());
        record = ReturnLedger.transfer(record, candidate, epoch, cargo);
        result = null;
        resumed = false;
        record.write(source);
        if (source == directory) ReturnLedger.point(directory, source);
        save = RecoveryIo.save(city, source);
        step = Step.DELIVER;
        return false;
    }

    private boolean deliver(CitadelRecovery owner, RecoveryData data) {
        target = load(new ChunkPos(candidate.barrel()));
        if (target == null) return false;
        var state = ParallelChunkState.state(target);
        if (state.contains(ReturnLedger.KEY) && target != source) {
            var receipt = ReturnLedger.read(target);
            if (receipt.id().equals(record.id()) && !receipt.moving()) {
                result = receipt;
                save = RecoveryIo.save(city, target);
                step = Step.PUBLISH;
                return false;
            }
            if (!receipt.moving()) throw new IllegalStateException("Conflicting live return barrel");
        }
        if (!ReturnPlacement.safe(city, data, candidate, null)) {
            if (resumed) {
                prepare(record.previous());
                choices.remove(candidate);
                resumed = false;
            }
            releaseCandidate();
            step = Step.CHOOSE;
            return false;
        }
        ReturnPlacement.install(owner, city, target, record);
        result = record.delivered();
        result.write(target);
        save = RecoveryIo.save(city, target);
        step = Step.PUBLISH;
        return false;
    }

    private boolean publish() {
        ReturnLedger.point(directory, target);
        if (source == directory && source != target) ParallelChunkState.state(source).remove(ReturnLedger.KEY);
        save = RecoveryIo.save(city, directory);
        step = Step.FINISH;
        return false;
    }

    private boolean finish() {
        if (source != directory && source != target) {
            ParallelChunkState.state(source).remove(ReturnLedger.KEY);
            source.setUnsaved(true);
        }
        Diagnostics.info("CITADEL_RETURN_BARREL_MOVED", "site", result.site().barrel(), "dome", result.site().dome(),
            "epoch", result.placed(), "funded", result.funded());
        return true;
    }

    private boolean skipped(String reason, boolean later) {
        retry = later || record != null && record.moving();
        Diagnostics.warn("CITADEL_RETURN_BARREL_SKIPPED", "reason", reason, "site", candidate);
        return true;
    }

    private void releaseCandidate() {
        if (target != source && target != directory) {
            var pos = target.getPos();
            if (tickets.remove(pos)) city.getChunkSource().removeRegionTicket(TICKET, pos, 1, pos);
        }
        target = null;
        candidate = null;
    }

    @Override public void close() {
        for (var pos : tickets) city.getChunkSource().removeRegionTicket(TICKET, pos, 1, pos);
        tickets.clear();
    }
}
