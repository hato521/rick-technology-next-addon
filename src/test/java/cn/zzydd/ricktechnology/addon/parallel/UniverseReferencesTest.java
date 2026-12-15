package cn.zzydd.ricktechnology.addon.parallel;
import java.util.*;

public final class UniverseReferencesTest {
    public static void main(String[] args) {
        UniverseReferences refs = new UniverseReferences();
        UUID world = UUID.randomUUID(), player = UUID.randomUUID();
        assert !refs.collectible(world, false, false, 0, 10) : "Startup index not ready";
        refs.ready();
        refs.update(player, null, null, Set.of(world), Set.of(), false);
        assert !refs.collectible(world, false, false, 100, 10) : "Offline favorites retain disk";
        refs.update(player, null, null, Set.of(), Set.of(world), true);
        assert !refs.collectible(world, false, false, 100, 10);
        refs.offline(player);
        assert !refs.collectible(world, false, false, 100, 10);
        assert refs.collectible(world, false, false, 110, 10);
        assert !refs.collectible(world, true, false, 111, 10) : "Lock cancels old grace";
        assert !refs.collectible(world, false, false, 112, 10);
        assert !refs.collectible(world, false, false, 121, 10);
        assert refs.collectible(world, false, false, 122, 10);
        refs.update(player, world, null, Set.of(), Set.of(), false);
        assert !refs.collectible(world, false, false, 200, 10) : "Offline resident remains protected";
        System.out.println("PASS universe retention: startup barrier, offline favorites/residents, online-only histories, grace reset, lock");
    }
}
