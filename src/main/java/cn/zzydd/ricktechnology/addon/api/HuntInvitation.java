package cn.zzydd.ricktechnology.addon.api;

import cn.zzydd.ricktechnology.addon.prime.PrimeInvitation;
import cn.zzydd.ricktechnology.addon.prime.PrimeRetaliation;
import cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/** Server-thread access to the completed invitation. Historical refusals may have no recorded doors. */
public final class HuntInvitation {
    private HuntInvitation() {}

    public record Trace(ResourceKey<Level> dimension, BlockPos center) {}

    public static boolean qualified(ServerPlayer player) {
        return player.getServer() != null && player.getServer().isSameThread()
            && !AddonAdvancement.PRIME_REFUSAL.pending(player);
    }

    /** Both final outcomes belong to the invitation owner. Missing older door traces do not erase an outcome. */
    public static boolean hasNoOutcome(ServerPlayer player) {
        return player.getServer() != null && player.getServer().isSameThread()
            && AddonAdvancement.PRIME_ACCEPTANCE.pending(player) && AddonAdvancement.PRIME_REFUSAL.pending(player);
    }

    public static List<Trace> traces(ServerPlayer player) {
        return PrimeInvitation.refusalTraces(player);
    }

    /** True means this incident has been admitted. Retry a false result when the original queue frees up. */
    public static boolean retaliate(ServerPlayer player, UUID incident) {
        return PrimeRetaliation.start(player, incident);
    }
}
