package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import net.minecraft.nbt.CompoundTag;
import java.util.UUID;

/** Fixed contract examples, independent of the implementation's square-root calculation. */
public final class UniverseBordersTest {
    public static void main(String[] args) {
        var defaults = UniverseOptions.DEFAULTS;
        assert UniverseBorders.radius(defaults) == 1448D : "32768 chunks gives a 2896-block square";
        assert UniverseBorders.inside(-1448, -1448, defaults);
        assert UniverseBorders.inside(1447, 1447, defaults);
        assert !UniverseBorders.inside(1448, 0, defaults);
        assert !UniverseBorders.inside(0, -1449, defaults);
        assert UniverseBorders.radius(options(16, 1000)) == 32D;
        assert UniverseBorders.radius(options(17, 1000)) == 32D : "Only complete chunk-width squares count";
        assert UniverseBorders.radius(options(100, 30)) == 30D : "Explicit radius can be the smaller limit";
        assert UniverseBorders.radius(options(Long.MAX_VALUE, 4096)) == 4096D;
        assert UniverseBorders.radius(options(16, Long.MAX_VALUE)) == 32D;
        assert UniverseBorders.radius(options(Long.MAX_VALUE, Long.MAX_VALUE)) == 29_999_984D;
        assert UniverseBorders.radius(options(Long.MAX_VALUE - 1, Long.MAX_VALUE)) == 29_999_984D;
        var portal = new UniverseBorders.Center(1231, 54513);
        var wall = portal.bounds(UniverseDimension.OVERWORLD, 1448);
        assert wall.contains(-217, 53065) && wall.contains(2678, 55960);
        assert !wall.contains(2679, 54513) && !wall.contains(1231, 55961) && !wall.contains(0, 0);
        var nether = portal.bounds(UniverseDimension.NETHER, 1448);
        assert nether.contains(153, 6814) && nether.contains(153, 5366) && !nether.contains(153, 5365);
        assert portal.bounds(UniverseDimension.END, 4096).contains(0, 0);
        assert !portal.bounds(UniverseDimension.END, 4096).contains(1231, 54513);
        var edge = new UniverseBorders.Center(29_999_983, -29_999_984).bounds(UniverseDimension.OVERWORLD, 1448);
        assert edge.contains(29_999_983, -29_999_984) && !edge.contains(29_999_984, -29_999_985);

        UUID alice = UUID.randomUUID(), bob = UUID.randomUUID();
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        var passes = new UniverseBorders();
        assert !passes.has(alice, first) && !passes.isDirty();
        assert passes.grant(alice, first) && passes.isDirty();
        passes.setDirty(false);
        assert !passes.grant(alice, first) && !passes.isDirty() : "Repeat crossing is idempotent";
        assert !passes.has(bob, first) && !passes.has(alice, second) : "Permission is player times universe";
        passes.grant(bob, first); passes.grant(alice, second);
        var restored = UniverseBorders.load(passes.save(new CompoundTag()));
        assert restored.has(alice, first) && restored.has(bob, first) && restored.has(alice, second);
        assert !restored.has(bob, second);
        restored.removed(first);
        assert restored.isDirty() && !restored.has(alice, first) && !restored.has(bob, first);
        assert restored.has(alice, second) : "Deleting one universe preserves another universe's passes";
        var afterDelete = UniverseBorders.load(restored.save(new CompoundTag()));
        assert !afterDelete.has(alice, first) && afterDelete.has(alice, second);
        System.out.println("PASS universe borders: area/radius/max geometry, player-universe isolation, idempotence, NBT reload and deletion");
    }

    private static UniverseOptions options(long chunks, long radius) {
        var d = UniverseOptions.DEFAULTS;
        return new UniverseOptions(d.maxRetained(), d.maxMounted(), chunks, radius, d.maxDiskGiB(),
            d.minimumFreeGiB(), d.gcGraceMinutes(), d.mirrorChance(), d.ordinaryRetention(), d.baseRetention(),
            d.greenGunChance(), d.extraOres(), d.ordinaryRuinChance(), d.baseRuinChance(), d.decayChance(),
            d.decayLoss(), d.capture());
    }
}
