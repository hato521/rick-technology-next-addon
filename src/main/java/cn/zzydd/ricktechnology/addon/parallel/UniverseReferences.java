package cn.zzydd.ricktechnology.addon.parallel;

import java.util.*;

/** Event-maintained retention index. Module ownership is deliberately absent.
 * UniverseRuntime rebuilds from playerdata at startup, then applies live player mutations. */
public final class UniverseReferences {
    private record Player(UUID residence, UUID respawn, Set<UUID> favorites, Set<UUID> history, boolean online) {}
    private final Map<UUID, Player> players = new HashMap<>();
    private final Map<UUID, Set<UUID>> retained = new HashMap<>();
    private final Map<UUID, Long> eligibleSince = new HashMap<>();
    private boolean ready;
    public void ready() { ready = true; }
    public boolean isReady() { return ready; }
    public void update(UUID player, UUID residence, UUID respawn, Set<UUID> favorites, Set<UUID> history, boolean online) {
        Player before = players.put(player, new Player(residence, respawn, Set.copyOf(favorites), Set.copyOf(history), online));
        if (before != null) for (UUID world : references(before)) {
            Set<UUID> owners = retained.get(world);
            if (owners != null && owners.remove(player) && owners.isEmpty()) retained.remove(world);
        }
        for (UUID world : references(players.get(player))) {
            retained.computeIfAbsent(world, ignored -> new HashSet<>()).add(player);
            eligibleSince.remove(world);
        }
    }
    public void offline(UUID player) {
        Player p = players.get(player);
        if (p != null) update(player, p.residence(), p.respawn(), p.favorites(), p.history(), false);
    }
    public int retainingPlayers(UUID world) { return retained.getOrDefault(world, Set.of()).size(); }
    public boolean collectible(UUID world, boolean protectedFromCollection, boolean running, long now, long grace) {
        if (!ready || protectedFromCollection || running || retained.containsKey(world)) { eligibleSince.remove(world); return false; }
        long since = eligibleSince.computeIfAbsent(world, ignored -> now);
        return now - since >= grace;
    }
    public long remaining(UUID world, long now, long grace) {
        Long since = eligibleSince.get(world); return since == null ? grace : Math.max(0, grace - (now - since));
    }
    private static Set<UUID> references(Player p) {
        Set<UUID> result = new HashSet<>(p.favorites());
        if (p.residence() != null) result.add(p.residence());
        if (p.respawn() != null) result.add(p.respawn());
        if (p.online()) result.addAll(p.history());
        return result;
    }
}
