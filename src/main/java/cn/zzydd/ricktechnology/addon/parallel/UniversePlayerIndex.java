package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.history.PortalHistoryStore;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.Util;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Startup reads saved players once; subsequent waypoint/history/location events update only that player.
 * Linked: UniverseRespawns.bound updates the complete inactive-universe bed/anchor reference set. */
public final class UniversePlayerIndex {
    private final MinecraftServer server;
    private final UniverseReferences references;
    private final Set<UUID> changed = new HashSet<>();
    public UniversePlayerIndex(MinecraftServer server, UniverseReferences references) {
        this.server = server; this.references = references;
    }
    public void start() {
        Path directory = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        CompletableFuture.supplyAsync(() -> {
            Map<UUID, CompoundTag> saved = new HashMap<>();
            try {
                if (!Files.isDirectory(directory)) return saved;
                try (var files = Files.newDirectoryStream(directory, "*.dat")) {
                    for (Path file : files) {
                        String name = file.getFileName().toString();
                        UUID id = UUID.fromString(name.substring(0, name.length() - 4));
                        saved.put(id, NbtIo.readCompressed(file.toFile()));
                    }
                }
                return saved;
            } catch (Exception error) { throw new java.util.concurrent.CompletionException(error); }
        }, Util.ioPool()).whenComplete((saved, error) -> server.execute(() -> {
            if (error != null) {
                // An incomplete index is not permission to delete a world referenced by an unread player.
                Diagnostics.error("UNIVERSE_REFERENCE_SCAN_FAILED", error, "path", directory); return;
            }
            saved.forEach((id, tag) -> {
                if (!changed.contains(id)) update(id, tag.getString("Dimension"), tag.contains("SpawnX") ? tag.getString("SpawnDimension") : "",
                    tag.getCompound("ForgeData"), false);
            });
            references.ready(); changed.clear();
        }));
    }
    public void live(ServerPlayer player, boolean online) {
        if (!references.isReady()) changed.add(player.getUUID());
        update(player.getUUID(), player.level().dimension().location().toString(),
            player.getRespawnPosition() == null ? "" : player.getRespawnDimension().location().toString(),
            cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(player), online);
    }
    private void update(UUID id, String residence, String respawn, CompoundTag data, boolean online) {
        Set<UUID> favorites = new HashSet<>(), history = new HashSet<>();
        PortalWaypointStore.forEachDimension(data, text -> add(favorites, text));
        PortalHistoryStore.forEachDimension(data, text -> add(history, text));
        // UniverseReferences' durable-target bucket is not the user's waypoint NBT. Beds retain
        // their own universes even while the player's installed vanilla field shows another one.
        // First-arrival fallback points deliberately do not enter this bucket.
        favorites.addAll(UniverseRespawns.retainedUniverses(data));
        references.update(id, dimension(residence), dimension(respawn), favorites, history, online);
    }
    private static void add(Set<UUID> result, String text) { UUID id = dimension(text); if (id != null) result.add(id); }
    private static UUID dimension(String text) {
        ResourceLocation location = ResourceLocation.tryParse(text);
        return location == null ? null : WorldMountAdapter.id(location);
    }
}
