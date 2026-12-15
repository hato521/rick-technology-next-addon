package cn.zzydd.ricktechnology.addon.network;

import cn.zzydd.ricktechnology.addon.client.UniverseNames;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import net.minecraft.nbt.CompoundTag;
import java.util.UUID;

/** Real catalog visitation + wire-display policy. No ServerLevel, preparation, player or fake world. */
public final class UniverseSelectionTest {
    public static void main(String[] args) {
        UUID owner = new UUID(1, 1), visitor = new UUID(1, 2);
        UniverseCatalog catalog = new UniverseCatalog();
        var entry = catalog.create(owner, UniverseCatalog.Kind.MIRROR, 12, UniverseCatalog.Theme.WAR, 5);
        catalog.learn(visitor, entry.address()); catalog.delegate(visitor, true);
        assert catalog.manager(visitor);
        assert UniverseNetwork.visitedMask(catalog, visitor, entry.id()) == 0;
        assert UniverseSelectionPolicy.error(entry, 1, 0).equals("unvisited") : "Known address/manager is not a visit";
        assert UniverseSelectionPolicy.error(entry, 2, 0).equals("unvisited");
        assert UniverseSelectionPolicy.error(entry, 0, 0) == null;
        catalog.visited(visitor, entry.id(), UniverseDimension.NETHER);
        int mask = UniverseNetwork.visitedMask(catalog, visitor, entry.id());
        assert mask == 2 && UniverseSelectionPolicy.error(entry, 1, mask) == null;
        assert UniverseSelectionPolicy.error(entry, 2, mask).equals("unvisited");
        assert UniverseNetwork.visitedMask(catalog, owner, entry.id()) == 0 : "Visits are per player";
        catalog = UniverseCatalog.load(catalog.save(new CompoundTag()));
        assert UniverseNetwork.visitedMask(catalog, visitor, entry.id()) == 2;
        CompoundTag data = new CompoundTag(), names = new CompoundTag(), visits = new CompoundTag();
        names.putString(entry.id().toString(), entry.address()); visits.putInt(entry.id().toString(), mask);
        data.put("names", names); data.put("visits", visits); UniverseNames.accept(data);
        for (UniverseDimension child : UniverseDimension.values()) {
            assert UniverseNames.label(entry.dimension(child)).startsWith(entry.address() + " · ");
            assert UniverseNames.selectable(entry.dimension(child)) == (child != UniverseDimension.END);
        }
        UniverseNames.clear();
        assert !UniverseNames.selectable(entry.dimension(UniverseDimension.NETHER));
        catalog.state(entry.id(), UniverseCatalog.State.DRAINING);
        assert UniverseSelectionPolicy.error(catalog.get(entry.id()), 1, mask).equals("stale_or_locked");
        catalog.state(entry.id(), UniverseCatalog.State.DELETED);
        assert UniverseSelectionPolicy.error(catalog.get(entry.id()), 1, mask).equals("missing");
        System.out.println("PASS universe selection: real per-player persisted visits, manager/search no grant, three child labels, no world preparation");
    }
}
