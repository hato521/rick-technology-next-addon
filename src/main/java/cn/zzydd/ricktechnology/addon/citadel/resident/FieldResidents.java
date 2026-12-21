package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.citadel.trade.RescueTrade;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.network.UniverseNetwork;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Online game ticks for numbered universes. CitadelResidents registers the events and creates each actor;
 * RescueTrade checks the carried inventory only on a successful association. */
public final class FieldResidents extends SavedData {
    private static final int FIRST = 72_000;
    private static final int[] RETRY = {18_000, 13_200, 8_400, 3_600, 1_200, 1_200, 1_200, 1_200};
    private static final double SHARE_DISTANCE = 16 * 16;
    private final Map<UUID, Visit> visits = new HashMap<>();

    static final class Visit {
        int remaining = FIRST;
        int nextDelay;
        Group group;
        boolean justReleased;
        int releasedAt;

        boolean failed() {
            boolean exhausted = nextDelay == RETRY.length;
            if (exhausted) nextDelay = 0;
            remaining = RETRY[nextDelay++];
            return exhausted;
        }

        void renew() {
            remaining = RETRY[0];
            nextDelay = 1;
            group = null;
        }
    }

    /** Residents are noSave. A loaded save resumes an attached player's ordinary 15-minute replacement delay. */
    static final class Group {
        CitadelResident resident;
        private final Map<UUID, Visit> members = new LinkedHashMap<>();
        private int checkedTick;
        private boolean checked;

        Group(CitadelResident resident) { this.resident = resident; }

        void attach(ServerPlayer player, Visit visit) {
            visit.renew();
            visit.group = this;
            members.put(player.getUUID(), visit);
            RescueTrade.qualify(resident, player);
        }

        private void release(Visit visit, int tick) {
            visit.renew();
            visit.justReleased = true;
            visit.releasedAt = tick;
        }

        void release(int tick) {
            for (Visit visit : members.values()) release(visit, tick);
            members.clear();
        }

        void separate(MinecraftServer server, int tick) {
            if (!resident.isAlive() || resident.level() instanceof ServerLevel level
                && level.isPositionEntityTicking(resident.blockPosition()) && level.getEntity(resident.getUUID()) != resident) {
                release(tick);
                return;
            }
            if (members.size() < 2 || checked && checkedTick == tick) return;
            checkedTick = tick;
            checked = true;
            ServerPlayer anchor = null;
            double best = Double.POSITIVE_INFINITY;
            for (UUID member : members.keySet()) {
                ServerPlayer player = server.getPlayerList().getPlayer(member);
                if (player == null) continue;
                double distance = player.level() == resident.level() ? player.distanceToSqr(resident) : Double.MAX_VALUE;
                if (distance < best) {
                    anchor = player;
                    best = distance;
                }
            }
            if (anchor == null) return;
            var entries = members.entrySet().iterator();
            while (entries.hasNext()) {
                var entry = entries.next();
                ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
                if (player != null && (anchor.level() != player.level() || anchor.distanceToSqr(player) > SHARE_DISTANCE)) {
                    entries.remove();
                    release(entry.getValue(), tick);
                }
            }
        }
    }

    static FieldResidents get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FieldResidents::load, FieldResidents::new,
            "rick_technology_addon_field_residents");
    }

    static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getPlayerList().getPlayerCount() == 0) return;
        FieldResidents state = get(event.getServer());
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) state.advance(player, event.getServer().getTickCount());
    }

    static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && WorldMountAdapter.mountedId(player.serverLevel()) == null)
            get(player.server).leave(player.getUUID());
    }

    private void advance(ServerPlayer player, int tick) {
        UUID id = player.getUUID();
        UUID universe = WorldMountAdapter.mountedId(player.serverLevel());
        if (universe == null) {
            leave(id);
            return;
        }
        Visit visit = visits.computeIfAbsent(id, ignored -> new Visit());
        if (visit.group != null) {
            visit.group.separate(player.server, tick);
            return;
        }
        if (visit.justReleased && visit.releasedAt == tick) return;
        visit.justReleased = false;
        setDirty();
        if (--visit.remaining > 0) return;
        Group group = shared(player);
        if (group == null) {
            CitadelResident rick = CitadelResidents.spawnNear(player.serverLevel(), player, -1, universe);
            if (rick != null) {
                group = new Group(rick);
                rick.fieldGroup = group;
            }
        }
        if (group != null) {
            group.attach(player, visit);
            Diagnostics.debug("FIELD_RESIDENT_ASSOCIATED", "resident", group.resident.getUUID(), "player", id, "universe", universe);
        } else if (visit.failed()) {
            Diagnostics.debug("FIELD_RESIDENT_RETRIES_EXHAUSTED", "player", id, "universe", universe);
            if (AddonConfig.settings().moreDebugInfo()) UniverseNetwork.toast(player, Component.translatable("message.rick_technology_addon.field_retry"), false);
        }
    }

    private Group shared(ServerPlayer player) {
        for (ServerPlayer neighbor : player.serverLevel().players()) {
            if (neighbor == player || player.distanceToSqr(neighbor) > SHARE_DISTANCE) continue;
            Visit visit = visits.get(neighbor.getUUID());
            if (visit != null && visit.group != null) {
                CitadelResident resident = visit.group.resident;
                if (resident.isAlive() && resident.level() == player.level() && resident.atHome(player.serverLevel()))
                    return visit.group;
            }
        }
        return null;
    }

    static void removed(CitadelResident resident) {
        if (resident.fieldGroup != null && resident.fieldGroup.resident == resident) resident.fieldGroup.release(resident.level().getServer().getTickCount());
    }

    private void leave(UUID player) {
        Visit visit = visits.remove(player);
        if (visit == null) return;
        if (visit.group != null) visit.group.members.remove(player);
        setDirty();
    }

    @Override public CompoundTag save(CompoundTag tag) {
        ListTag rows = new ListTag();
        visits.forEach((player, visit) -> {
            CompoundTag row = new CompoundTag();
            row.putUUID("Player", player);
            row.putInt("Remaining", visit.remaining);
            row.putInt("NextDelay", visit.nextDelay);
            rows.add(row);
        });
        tag.put("Visits", rows);
        return tag;
    }

    static FieldResidents load(CompoundTag tag) {
        FieldResidents state = new FieldResidents();
        for (Tag item : tag.getList("Visits", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag)item;
            if (!row.hasUUID("Player")) continue;
            Visit visit = new Visit();
            int delay = row.getInt("NextDelay");
            int remaining = row.getInt("Remaining");
            if (delay >= 0 && delay <= RETRY.length && remaining > 0
                && remaining <= (delay == 0 ? FIRST : RETRY[delay - 1])) {
                visit.nextDelay = delay;
                visit.remaining = remaining;
            }
            state.visits.put(row.getUUID("Player"), visit);
        }
        return state;
    }
}
