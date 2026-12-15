package cn.zzydd.ricktechnology.addon.citadel.recovery;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.UUID;

final class RecoveryResidue implements AutoCloseable {
    private final ServerLevel city;
    private final RecoveryData data;
    private final ArrayDeque<Long> queue;
    private RecoveryIo.Lease lease;
    private long chunk;
    private long deadline;
    private Iterator<Long> graves;
    private Iterator<UUID> items;

    RecoveryResidue(ServerLevel city, RecoveryData data) {
        this.city = city;
        this.data = data;
        var candidates = new LinkedHashSet<>(data.itemChunks.keySet());
        candidates.addAll(data.graves.keySet());
        queue = new ArrayDeque<>(candidates);
    }

    void tick() {
        if (lease == null) {
            if (queue.isEmpty()) return;
            chunk = queue.removeFirst();
            lease = new RecoveryIo.Lease(city, new ChunkPos(chunk), 1);
            deadline = city.getGameTime() + 40;
        }
        var loaded = lease.loaded();
        if (loaded == null || data.itemChunks.containsKey(chunk) && !lease.entitiesLoaded()) {
            if (city.getGameTime() >= deadline) close();
            return;
        }
        if (graves == null) {
            graves = new ArrayDeque<>(data.graves.getOrDefault(chunk, new LinkedHashSet<>())).iterator();
            items = new ArrayDeque<>(data.entitiesByChunk.getOrDefault(chunk, new LinkedHashSet<>())).iterator();
        }
        int budget = 128;
        while (budget > 0 && graves.hasNext()) {
            var position = BlockPos.of(graves.next());
            if (!CitadelRecovery.grave(loaded.getBlockState(position))) data.grave(position, false);
            budget--;
        }
        while (budget > 0 && items.hasNext()) {
            UUID id = items.next();
            var record = data.entities.get(id);
            if (record != null && record.item() && record.chunk() == chunk && !(city.getEntity(id) instanceof ItemEntity)) {
                data.forget(id);
            }
            budget--;
        }
        if (!graves.hasNext() && !items.hasNext()) close();
    }

    @Override public void close() {
        if (lease != null) lease.close();
        lease = null;
        items = null;
        graves = null;
    }
}
