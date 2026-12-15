package cn.zzydd.ricktechnology.addon.prime;

import cn.zzydd.ricktechnology.addon.api.HuntInvitation.Trace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** World-level player records survive logout, death and dimension changes. Visual actors are transient. */
final class PrimeStoryData extends SavedData {
    static final class Record {
        PrimeScript step;
        boolean eligible;
        int elapsed;
        int retry;
        PrimeActor actor;
        Trace arrival;
        Trace exit;
        // Live menu identity only. Vanilla closes it during logout or restart.
        net.minecraft.world.inventory.CraftingMenu craftingMenu;

        Record(boolean eligible) { this.eligible = eligible; }
    }
    final Map<UUID, Record> players = new HashMap<>();
    static PrimeStoryData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(PrimeStoryData::load, PrimeStoryData::new, "rick_addon_prime_invitations");
    }
    private static PrimeStoryData load(CompoundTag tag) {
        var data = new PrimeStoryData();
        for (Tag entry : tag.getList("players", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag)entry;
            if (!row.hasUUID("owner")) continue;
            var r = new Record(row.getBoolean("eligible"));
            if (row.contains("step")) {
                String savedStep = row.getString("step");
                // Early beta5 played one extra first-round speech. Give those saves a full answer window.
                boolean skipped = "FIRST_P3".equals(savedStep);
                try { r.step = skipped ? PrimeScript.FIRST_WAIT : PrimeScript.valueOf(savedStep); }
                catch (IllegalArgumentException unknown) { r.step = PrimeScript.DONE; }
                r.elapsed = skipped ? 0 : Math.min(r.step.ticks, Math.max(0, row.getInt("elapsed")));
            }
            r.arrival = readTrace(row.getCompound("arrival"));
            r.exit = readTrace(row.getCompound("exit"));
            data.players.put(row.getUUID("owner"), r);
        }
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag) {
        var rows = new ListTag();
        players.forEach((id, r) -> {
            var row = new CompoundTag();
            row.putUUID("owner", id);
            row.putBoolean("eligible", r.eligible);
            if (r.step != null) {
                row.putString("step", r.step.name());
                row.putInt("elapsed", r.elapsed);
            }
            if (r.arrival != null) row.put("arrival", writeTrace(r.arrival));
            if (r.exit != null) row.put("exit", writeTrace(r.exit));
            rows.add(row);
        });
        tag.put("players", rows);
        return tag;
    }

    private static Trace readTrace(CompoundTag tag) {
        ResourceLocation key = ResourceLocation.tryParse(tag.getString("dimension"));
        return key == null || !tag.contains("center", Tag.TAG_LONG)
            ? null : new Trace(ResourceKey.create(Registries.DIMENSION, key), BlockPos.of(tag.getLong("center")));
    }

    private static CompoundTag writeTrace(Trace trace) {
        CompoundTag tag = new CompoundTag();
        tag.putString("dimension", trace.dimension().location().toString());
        tag.putLong("center", trace.center().asLong());
        return tag;
    }
}
