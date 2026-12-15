package cn.zzydd.ricktechnology.addon.parallel;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** Host-owned unique chunk admission ledger. Existing reservations survive saves and restarts.
 * Linked: UniverseRuntime admits complete dependency batches before ChunkMap starts work. */
public final class UniverseQuota extends SavedData {
    private record Child(UUID universe,UniverseDimension dimension) {}
    private final Map<Child, LongOpenHashSet> chunks = new HashMap<>();
    private final Map<Child, LongOpenHashSet> completed = new HashMap<>();
    public static UniverseQuota get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(UniverseQuota::load,
            UniverseQuota::new, "rick_technology_addon_universe_quota");
    }
    public boolean reserve(UUID universe, Collection<Long> batch, long limit) { return reserve(universe,UniverseDimension.OVERWORLD,batch,limit); }
    public boolean reserve(UUID universe,UniverseDimension dimension,Collection<Long> batch,long limit) {
        Child key=new Child(universe,dimension);
        LongOpenHashSet existing = chunks.computeIfAbsent(key, ignored -> new LongOpenHashSet());
        LongOpenHashSet additional = new LongOpenHashSet();
        for (long pos : batch) if (!existing.contains(pos)) additional.add(pos);
        if ((long)existing.size() + additional.size() > limit) return false;
        if (!additional.isEmpty()) { existing.addAll(additional); setDirty(); }
        return true;
    }
    public long count(UUID universe) { return chunks.entrySet().stream().filter(e->e.getKey().universe().equals(universe)).mapToLong(e->e.getValue().size()).sum(); }
    public boolean contains(UUID universe,long pos) { return contains(universe,UniverseDimension.OVERWORLD,pos); }
    public boolean contains(UUID universe,UniverseDimension dimension,long pos) {
        LongOpenHashSet set = chunks.get(new Child(universe,dimension)); return set != null && set.contains(pos);
    }
    public boolean completed(UUID universe,long pos) { return completed(universe,UniverseDimension.OVERWORLD,pos); }
    public boolean completed(UUID universe,UniverseDimension dimension,long pos) { var set=completed.get(new Child(universe,dimension));return set!=null&&set.contains(pos); }
    public void saved(UUID universe,long pos) { saved(universe,UniverseDimension.OVERWORLD,pos); }
    public void saved(UUID universe,UniverseDimension dimension,long pos) {
        if(completed.computeIfAbsent(new Child(universe,dimension),ignored->new LongOpenHashSet()).add(pos))setDirty();
    }
    public void removed(UUID universe) {
        boolean changed=completed.keySet().removeIf(k->k.universe().equals(universe));
        changed|=chunks.keySet().removeIf(k->k.universe().equals(universe));
        if(changed)setDirty();
    }
    /** Reservations and growth since the last disk sample are separate to avoid spending stale free space. */
    public static boolean diskAllows(long usable, long used, long reserved, long growth,
                                     long peak, long maximum, long minimumFree) {
        if (usable < 0 || used < 0 || reserved < 0 || growth < 0 || peak < 0) return false;
        if (reserved > usable || growth > usable - reserved || peak > usable - reserved - growth) return false;
        if (usable - reserved - growth - peak < minimumFree) return false;
        return used <= maximum && reserved <= maximum - used && growth <= maximum - used - reserved
            && peak <= maximum - used - reserved - growth;
    }
    @Override public CompoundTag save(CompoundTag root) {
        ListTag rows = new ListTag();
        chunks.forEach((id, positions) -> {
            CompoundTag row = new CompoundTag(); row.putUUID("id", id.universe()); row.putString("dimension",id.dimension().suffix());
            row.putLongArray("positions", positions.toLongArray()); rows.add(row);
            var saved=completed.get(id);if(saved!=null)row.putLongArray("completed",saved.toLongArray());
        });
        root.putInt("schema",2); root.put("universes", rows); return root;
    }
    public static UniverseQuota load(CompoundTag root) {
        UniverseQuota quota = new UniverseQuota();
        for (Tag tag : root.getList("universes", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag)tag;
            UniverseDimension child=row.contains("dimension",Tag.TAG_STRING)?UniverseDimension.fromSuffix(row.getString("dimension")):UniverseDimension.OVERWORLD;
            if(child==null)throw new IllegalArgumentException("Unknown quota dimension");
            Child key=new Child(row.getUUID("id"),child);
            quota.chunks.put(key, new LongOpenHashSet(row.getLongArray("positions")));
            quota.completed.put(key,new LongOpenHashSet(row.getLongArray("completed")));
        }
        return quota;
    }
}
