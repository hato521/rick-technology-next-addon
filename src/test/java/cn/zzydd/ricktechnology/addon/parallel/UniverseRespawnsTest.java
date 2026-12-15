package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;

/** Persistence examples use exact literals, not the implementation's fallback calculations. */
public final class UniverseRespawnsTest {
    public static void main(String[] args) {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        UUID a = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID b = UUID.fromString("22222222-2222-2222-2222-222222222222");
        CompoundTag alice = new CompoundTag(), bob = new CompoundTag();
        var first = new UniverseRespawns.Point(UniverseDimension.NETHER.key(a).location(), -1.75, 65.125, 8.5, 137, -24);
        var later = new UniverseRespawns.Point(UniverseDimension.END.key(a).location(), 100.5, 49, 0.5, 90, 0);
        require(UniverseRespawns.firstArrival(alice, a, first), "First actual arrival");
        require(!UniverseRespawns.firstArrival(alice, a, later), "A later dimension cannot replace the fallback");
        require(UniverseRespawns.fallback(alice, a).orElseThrow().equals(first), "Exact XYZ and both angles");
        require(UniverseRespawns.fallback(bob, a).isEmpty(), "Player isolation");
        require(UniverseRespawns.fallback(alice, b).isEmpty(), "Universe isolation");
        require(!UniverseRespawns.firstArrival(alice, b, first), "Never record another universe's point");

        var nativeBed = new UniverseRespawns.Spawn(new ResourceLocation("minecraft", "overworld"), new BlockPos(5, 80, 7), 12, false);
        var anchor = new UniverseRespawns.Spawn(UniverseDimension.NETHER.key(a).location(), new BlockPos(-20, 67, 4), 42, false);
        UniverseRespawns.saveSpawn(alice, null, nativeBed);
        UniverseRespawns.saveSpawn(alice, a, anchor);
        UniverseRespawns.saveSpawn(alice, b, null);
        require(UniverseRespawns.retainedUniverses(alice).equals(java.util.Set.of(a)), "Only real per-universe bindings retain worlds");
        require(UniverseRespawns.spawn(alice, null).orElseThrow().equals(nativeBed), "Parallel binding preserves native bed");
        require(UniverseRespawns.spawn(alice, a).orElseThrow().equals(anchor), "Same-universe Nether anchor");
        require(UniverseRespawns.spawn(alice, b).isEmpty(), "Other-universe empty spawn");
        require(UniverseRespawns.spawn(bob, a).isEmpty(), "Another player cannot inherit the anchor");

        CompoundTag restored = alice.copy(), clone = new CompoundTag();
        UniverseRespawns.copyTo(restored, clone);
        UniverseRespawns.saveSpawn(restored, a, null);
        require(UniverseRespawns.retainedUniverses(restored).isEmpty(), "Fallback alone must not retain every visited universe");
        require(UniverseRespawns.spawn(clone, a).orElseThrow().equals(anchor), "Death clone is independent NBT");
        require(UniverseRespawns.fallback(restored, a).orElseThrow().equals(first), "Invalidating a bed keeps the fallback");
        require(UniverseRespawns.spawn(restored, null).orElseThrow().equals(nativeBed), "Invalidation cannot erase native bed");
        require(UniverseRespawns.fallback(clone, a).orElseThrow().equals(first), "Restart/clone preserves first arrival");
        try {
            new UniverseRespawns.Point(first.dimension(), Double.NaN, 0, 0, 0, 0);
            throw new AssertionError("Non-finite point accepted");
        } catch (IllegalArgumentException expected) { }
        System.out.println("PASS universe respawns: first arrival, exact coordinates, per-player/universe isolation, native bed, NBT clone/reload");
    }
    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
