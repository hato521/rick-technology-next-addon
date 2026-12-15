package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.gossip.GossipContainer;
import net.minecraft.world.entity.ai.gossip.GossipType;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class ResidentSecurity {
    static final double PURSUIT_RANGE = 32;
    private static final int ANGER_TIME = 5 * 60 * 20;
    private static final int DEFEND_VILLAGE_THRESHOLD = -100;
    private static final int WITNESS_RANGE = 16;
    private static final int GOSSIP_PENALTY = 25;
    private final Map<UUID, Long> anger = new HashMap<>();
    private GossipContainer gossip = new GossipContainer();
    private boolean recordedDeath;
    private long nextPropagation;

    static long now(ServerLevel level) { return level.getServer().overworld().getGameTime(); }

    boolean hostileTo(UUID player, long now) {
        Long attackAt = anger.get(player);
        return attackAt != null && now - attackAt < ANGER_TIME;
    }

    void expire(long now) { anger.values().removeIf(attackedAt -> now - attackedAt >= ANGER_TIME); }
    boolean angry(long now) { return anger.values().stream().anyMatch(attackedAt -> now - attackedAt < ANGER_TIME); }
    int reputation(UUID player) { return gossip.getReputation(player, type -> true); }
    void traded(UUID player) { gossip.add(player, GossipType.TRADING, 2); }

    void copyFrom(ResidentSecurity previous) {
        anger.putAll(previous.anger);
        gossip = previous.gossip;
    }

    void hit(CitadelResident resident, ServerLevel level, Entity source) {
        if (!(source instanceof Player attacker)) return;
        UUID player = attacker.getUUID();
        long now = now(level);
        CitadelResidents.refreshThreats(level, player, now);
        gossip.add(player, GossipType.MINOR_NEGATIVE, GOSSIP_PENALTY);
        if (resident.isAlive()) activate(resident, level, player, now);
    }

    void killed(CitadelResident resident, ServerLevel level, Entity source) {
        if (recordedDeath) return;
        recordedDeath = true;
        if (!(source instanceof Player attacker)) return;
        UUID player = attacker.getUUID();
        long now = now(level);
        CitadelResidents.refreshThreats(level, player, now);
        for (CitadelResident witness : level.getEntitiesOfClass(CitadelResident.class, resident.getBoundingBox().inflate(WITNESS_RANGE),
            other -> other != resident && other.isAlive())) {
            witness.security.gossip.add(player, GossipType.MAJOR_NEGATIVE, GOSSIP_PENALTY);
            witness.security.activate(witness, level, player, now);
        }
    }

    private void activate(CitadelResident resident, ServerLevel level, UUID player, long now) {
        if (level.getDifficulty() == Difficulty.PEACEFUL || reputation(player) > DEFEND_VILLAGE_THRESHOLD) return;
        boolean newAlert = !hostileTo(player, now);
        alert(resident, player, now);
        if (newAlert) {
            Diagnostics.debug("CITADEL_RESIDENT_ALERT", "resident", resident.getUUID(), "player", player, "at", resident.blockPosition());
            resident.voice.alert(resident, level);
        }
    }

    private void alert(CitadelResident resident, UUID player, long actualAttack) {
        anger.merge(player, actualAttack, Math::max);
        if (resident.getTradingPlayer() != null && resident.getTradingPlayer().getUUID().equals(player)) resident.closeTrade();
    }

    void refresh(UUID player, long now) {
        if (hostileTo(player, now)) anger.put(player, now);
    }

    void propagate(CitadelResident resident, ServerLevel level, ServerPlayer target, long now) {
        UUID player = target.getUUID();
        if (now < nextPropagation || !hostileTo(player, now) || !ResidentTrace.visible(resident, target)) return;
        nextPropagation = now + 80 + resident.getRandom().nextInt(41);
        long actualAttack = anger.get(player);
        for (CitadelResident neighbor : level.getEntitiesOfClass(CitadelResident.class,
            resident.getBoundingBox().inflate(PURSUIT_RANGE, 10, PURSUIT_RANGE), other -> other != resident && other.isAlive())) {
            if (neighbor.isFieldResident() && neighbor.security.reputation(player) > DEFEND_VILLAGE_THRESHOLD) continue;
            if (!neighbor.security.hostileTo(player, now) && !resident.isAlliedTo(target)) {
                neighbor.security.alert(neighbor, player, actualAttack);
            }
        }
    }
}
