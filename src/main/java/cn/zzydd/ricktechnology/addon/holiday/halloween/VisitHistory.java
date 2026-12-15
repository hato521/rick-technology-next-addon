package cn.zzydd.ricktechnology.addon.holiday.halloween;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.UUID;

/** One entry per player per Halloween, independent of the window nonce (restart, clock jumps, relog). */
final class VisitHistory extends SavedData {
    static final int COOLDOWN = 10 * 60 * 20;
    private final CompoundTag entries;

    private VisitHistory(CompoundTag entries) { this.entries = entries; }

    static VisitHistory forPlayer(ServerPlayer p) {
        return p.server.overworld().getDataStorage().computeIfAbsent(
            tag -> new VisitHistory(tag.getCompound("visits")), () -> new VisitHistory(new CompoundTag()),
            "rick_technology_addon_halloween");
    }

    long last(UUID player,int year) {
        return entries.getCompound(Integer.toString(year)).getLong(player.toString()) - 1;
    }

    static boolean selected(long last,long now,int roll) {
        return last < 0 || (now-last >= COOLDOWN && roll < 15);
    }

    void shown(UUID player,int year,long now) {
        String key=Integer.toString(year);
        CompoundTag list=entries.getCompound(key);
        list.putLong(player.toString(),now+1); // game time 0 is a valid first visit
        entries.put(key,list);
        setDirty();
    }

    @Override public CompoundTag save(CompoundTag tag) {
        tag.put("visits",entries.copy());
        return tag;
    }
}
