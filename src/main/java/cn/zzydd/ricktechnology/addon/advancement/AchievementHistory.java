package cn.zzydd.ricktechnology.addon.advancement;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.UUID;

/** Overworld storage follows a player's UUID through death, dimension changes and server restarts. */
final class AchievementHistory extends SavedData {
    private final CompoundTag players;

    private AchievementHistory(CompoundTag players) {
        this.players = players;
    }

    static AchievementHistory get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
            data -> new AchievementHistory(data.getCompound("players")),
            () -> new AchievementHistory(new CompoundTag()), "rick_technology_addon_chat_achievements");
    }

    boolean has(UUID player, String achievement) {
        return players.getCompound(player.toString()).getBoolean(achievement);
    }

    boolean complete(UUID player, String achievement) {
        String owner = player.toString();
        CompoundTag earned = players.getCompound(owner);
        if (earned.getBoolean(achievement)) return false;
        earned.putBoolean(achievement, true);
        players.put(owner, earned);
        setDirty();
        return true;
    }

    @Override public CompoundTag save(CompoundTag data) {
        data.put("players", players.copy());
        return data;
    }
}
