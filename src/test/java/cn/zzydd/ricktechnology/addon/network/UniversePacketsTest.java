package cn.zzydd.ricktechnology.addon.network;

import io.netty.buffer.Unpooled;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

public final class UniversePacketsTest {
    public static void main(String[] args) {
        ResourceLocation dim = new ResourceLocation("rick_technology_addon",
            "universe/00000000-0000-0000-0000-000000000001/end");
        CompoundTag traits = new CompoundTag(); traits.putString("time", "NIGHT");
        UniversePackets.Enter input = new UniversePackets.Enter(dim, true, Component.literal("C-1"),
            Component.literal("persisted"), 0x75A7AD, true, traits);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            UniversePackets.writeEnter(input, buffer);
            var output = UniversePackets.readEnter(buffer);
            assert output.dimension().equals(dim) && output.active() && output.visualTrait();
            assert output.title().equals(input.title()) && output.description().equals(input.description());
            assert output.rgb() == 0x75A7AD && output.traits().getString("time").equals("NIGHT");
            assert !buffer.isReadable();
            var border = new UniversePackets.Border(dim, Component.literal("warning"), -4096, -4096, 4096, 4096);
            UniversePackets.writeBorder(border, buffer);
            assert UniversePackets.readBorder(buffer).equals(border) && !buffer.isReadable();
            var wait = new UniversePackets.PortalWait(41L, true);
            UniversePackets.writePortalWait(wait, buffer);
            assert UniversePackets.readPortalWait(buffer).equals(wait) && !buffer.isReadable();
            var state = new cn.zzydd.ricktechnology.addon.client.PortalWaitState();
            assert state.accept(41, true) && state.waiting();
            assert !state.accept(40, false) && !state.accept(41, true);
            assert state.accept(42, true) && !state.accept(41, false) && state.waiting();
            assert state.accept(42, false) && !state.waiting() && !state.accept(42, true);
            state.clear();
            assert state.accept(1, true);
            for (int child = 0; child < 3; child++) {
                var request = new UniverseNetwork.Request(4, 1, "SELECT", "uuid", 1, 71, false, 17, child, "favorites", 123456L);
                UniversePackets.writeRequest(request, buffer);
                assert UniversePackets.readRequest(buffer).equals(request);
            }
            boolean invalid = false;
            try { new UniverseNetwork.Request(4, 1, "SELECT", "", 0, 0, true, 6, 3); }
            catch (IllegalArgumentException expected) { invalid = true; }
            assert invalid : "Invalid child never silently targets overworld";
            assert UniverseSelectionPolicy.selectable(0, 0);
            assert !UniverseSelectionPolicy.selectable(1, 1);
            assert !UniverseSelectionPolicy.selectable(2, 1);
            assert UniverseSelectionPolicy.selectable(1, 2) && UniverseSelectionPolicy.selectable(2, 4);
            assert !UniverseSelectionPolicy.selectable(-1, 7) && !UniverseSelectionPolicy.selectable(3, 7);
        } finally { buffer.release(); }
        directorySnapshot();
        System.out.println("PASS universe packets: child field, persisted metadata, geometry roundtrip, malformed/untouched child restrictions");
    }
    private static void directorySnapshot() {
        var catalog = new cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog();
        var player = java.util.UUID.randomUUID();
        var entry = catalog.create(player, cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog.Kind.MIRROR, 5,
            cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog.Theme.WAR, 1);
        var row = catalog.list(player, false).get(0);
        var publicRow = UniverseNetwork.directoryRow(catalog, player, row, true, false);
        assert publicRow.getAllKeys().equals(java.util.Set.of("id", "address", "revision", "starred", "canShare"));
        assert publicRow.getBoolean("canShare") && !publicRow.getBoolean("starred");
        assert catalog.setFavorite(player, entry.id(), entry.revision(), true);
        assert UniverseNetwork.directoryRow(catalog, player, row, true, false).getBoolean("starred");
        var managerRow = UniverseNetwork.directoryRow(catalog, player, row, true, true);
        assert managerRow.contains("state") && !managerRow.getBoolean("starred");
        var ordinaryKnown = UniverseNetwork.directoryRow(catalog, player, row, false, false);
        assert ordinaryKnown.getBoolean("selectable") && !ordinaryKnown.contains("state") && !ordinaryKnown.contains("locked");
        var values = java.util.stream.IntStream.range(0, 129).boxed().toList();
        var snapshot = new CompoundTag();
        assert UniverseNetwork.window(values, Integer.MAX_VALUE, 255, snapshot).equals(values.subList(65,129));
        assert snapshot.getInt("offset") == 65 && snapshot.getInt("total") == 129;
        assert UniverseNetwork.window(java.util.List.of(), Integer.MAX_VALUE, 255, snapshot).isEmpty() && snapshot.getInt("offset") == 0;
    }
}
