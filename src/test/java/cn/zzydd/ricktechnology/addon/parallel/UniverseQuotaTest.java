package cn.zzydd.ricktechnology.addon.parallel;
import java.util.*;
import net.minecraft.nbt.CompoundTag;

public final class UniverseQuotaTest {
    public static void main(String[] args) {
        UniverseQuota quota = new UniverseQuota();
        UUID id = UUID.randomUUID();
        assert quota.reserve(id, Set.of(1L, 2L, 3L), 4);
        assert quota.reserve(id, Set.of(2L, 3L), 4) : "Materialization of a snapshot must not count twice";
        assert !quota.reserve(id, Set.of(4L, 5L), 4) : "A refused batch must reserve nothing";
        assert quota.count(id) == 3;
        assert quota.reserve(id, Set.of(4L), 4);
        quota.saved(id,2L);
        UniverseQuota restored = UniverseQuota.load(quota.save(new CompoundTag()));
        assert restored.completed(id,2L)&&!restored.completed(id,1L):"Only actual complete writes survive as materialized";
        assert restored.count(id) == 4 && !restored.reserve(id, Set.of(5L), 4);
        assert restored.reserve(id, Set.of(5L), Long.MAX_VALUE);
        assert !UniverseQuota.diskAllows(3L << 30, 0, 0, 0, 1536L << 20, 20L << 30, 2L << 30);
        assert UniverseQuota.diskAllows(4L << 30, 0, 0, 0, 1536L << 20, 20L << 30, 2L << 30);
        System.out.println("PASS universe quota: atomic whole-batch reservation, duplicate snapshot counting, restart persistence, max, disk headroom");
    }
}
