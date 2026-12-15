package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.citadel.CitadelRespawns;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.mixin.ParallelRespawnAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Per-player, per-universe spawn records; never stored in NativeReturnPoints. The vanilla single
 * spawn fields are an installed view of the player's current universe, not the durable authority.
 * Linked: UniverseTransitions and ParallelRespawn* Mixins. All callbacks run on the server thread.
 */
public final class UniverseRespawns {
    private static final String KEY = "rick_technology_addon_universe_respawns";
    private static final Map<ServerPlayer, CompletableFuture<Destination>> PENDING = new IdentityHashMap<>();
    private static final ThreadLocal<Destination> READY = new ThreadLocal<>();
    private static final ThreadLocal<Destination> RESPAWNING = new ThreadLocal<>();
    private static final Set<ServerPlayer> INSTALLING = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<ServerPlayer> CREDITS = Collections.newSetFromMap(new IdentityHashMap<>());
    private UniverseRespawns() { }

    public record Point(ResourceLocation dimension, double x, double y, double z, float yaw, float pitch) {
        public Point {
            if (dimension == null || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !Float.isFinite(yaw) || !Float.isFinite(pitch)) throw new IllegalArgumentException("Invalid universe fallback");
        }
        public Vec3 position() { return new Vec3(x, y, z); }
        public BlockPos block() { return BlockPos.containing(x, y, z); }
    }
    public record Spawn(ResourceLocation dimension, BlockPos pos, float angle, boolean forced) {
        public Spawn {
            Objects.requireNonNull(dimension); Objects.requireNonNull(pos);
            if (!Float.isFinite(angle)) throw new IllegalArgumentException("Invalid spawn angle");
            pos = pos.immutable();
        }
    }
    public record Destination(ServerPlayer player, UUID universe, Point point, Spawn spawn, UniversePortals.Area area)
            implements AutoCloseable {
        public boolean fallback() { return spawn == null && !sharedSpawn(); }
        public boolean sharedSpawn() { return point == null; }
        public ServerLevel level() { return area == null ? player.server.overworld() : area.level(); }
        @Override public void close() { if (area != null) area.close(); }
    }
    private static String domain(UUID universe) { return universe == null ? "Native" : universe.toString(); }
    private static boolean belongs(UUID universe, ResourceLocation dimension) {
        return !CitadelAccess.isCitadel(dimension) && Objects.equals(universe, WorldMountAdapter.id(dimension));
    }
    private static CompoundTag scope(CompoundTag persistent, UUID universe) {
        return persistent.getCompound(KEY).getCompound(domain(universe));
    }
    private static void write(CompoundTag persistent, UUID universe, CompoundTag scope) {
        CompoundTag root = persistent.getCompound(KEY);
        root.putInt("Schema", 1);
        root.put(domain(universe), scope);
        persistent.put(KEY, root);
    }
    public static boolean firstArrival(CompoundTag persistent, UUID universe, Point point) {
        if (universe == null || !belongs(universe, point.dimension())) return false;
        CompoundTag scope = scope(persistent, universe);
        // An unreadable old value is not evidence of never having arrived; do not silently replace it.
        if (scope.contains("Fallback")) return false;
        CompoundTag value = new CompoundTag();
        value.putString("Dimension", point.dimension().toString());
        value.putDouble("X", point.x()); value.putDouble("Y", point.y()); value.putDouble("Z", point.z());
        value.putFloat("Yaw", point.yaw()); value.putFloat("Pitch", point.pitch());
        scope.put("Fallback", value); write(persistent, universe, scope);
        return true;
    }
    public static Optional<Point> fallback(CompoundTag persistent, UUID universe) {
        CompoundTag value = scope(persistent, universe).getCompound("Fallback");
        ResourceLocation dimension = ResourceLocation.tryParse(value.getString("Dimension"));
        if (dimension == null || universe == null || !belongs(universe, dimension)
                || !value.contains("X", Tag.TAG_DOUBLE) || !value.contains("Y", Tag.TAG_DOUBLE) || !value.contains("Z", Tag.TAG_DOUBLE)
                || !value.contains("Yaw", Tag.TAG_FLOAT) || !value.contains("Pitch", Tag.TAG_FLOAT)) return Optional.empty();
        try { return Optional.of(new Point(dimension, value.getDouble("X"), value.getDouble("Y"), value.getDouble("Z"),
            value.getFloat("Yaw"), value.getFloat("Pitch"))); }
        catch (IllegalArgumentException invalid) { return Optional.empty(); }
    }
    public static void saveSpawn(CompoundTag persistent, UUID universe, Spawn spawn) {
        if (spawn != null && !belongs(universe, spawn.dimension())) throw new IllegalArgumentException("Spawn belongs to another universe");
        CompoundTag scope = scope(persistent, universe);
        if (spawn == null) scope.remove("Spawn");
        else {
            CompoundTag value = new CompoundTag();
            value.putString("Dimension", spawn.dimension().toString()); value.putLong("Pos", spawn.pos().asLong());
            value.putFloat("Angle", spawn.angle()); value.putBoolean("Forced", spawn.forced());
            scope.put("Spawn", value);
        }
        write(persistent, universe, scope);
    }
    public static Optional<Spawn> spawn(CompoundTag persistent, UUID universe) {
        CompoundTag value = scope(persistent, universe).getCompound("Spawn");
        ResourceLocation dimension = ResourceLocation.tryParse(value.getString("Dimension"));
        if (dimension == null || !belongs(universe, dimension) || !value.contains("Pos", Tag.TAG_LONG)
                || !value.contains("Angle", Tag.TAG_FLOAT)) return Optional.empty();
        try { return Optional.of(new Spawn(dimension, BlockPos.of(value.getLong("Pos")), value.getFloat("Angle"), value.getBoolean("Forced"))); }
        catch (IllegalArgumentException invalid) { return Optional.empty(); }
    }
    public static void copyTo(CompoundTag from, CompoundTag to) {
        if (from.contains(KEY, Tag.TAG_COMPOUND)) to.put(KEY, from.getCompound(KEY).copy());
        CitadelRespawns.copyTo(from, to);
    }
    /** UniversePlayerIndex reads this from ForgeData, online and on disk. Fallbacks do NOT retain worlds. */
    public static Set<UUID> retainedUniverses(CompoundTag persistent) {
        Set<UUID> result = new HashSet<>();
        for (String key : persistent.getCompound(KEY).getAllKeys()) {
            if (key.equals("Schema") || key.equals("Native")) continue;
            try {
                UUID id = UUID.fromString(key);
                if (spawn(persistent, id).isPresent()) result.add(id);
            } catch (IllegalArgumentException invalid) { /* Unrecognized record is not a GC grant. */ }
        }
        return Set.copyOf(result);
    }
    private static Spawn current(ServerPlayer player) {
        return player.getRespawnPosition() == null ? null : new Spawn(player.getRespawnDimension().location(),
            player.getRespawnPosition(), player.getRespawnAngle(), player.isRespawnForced());
    }
    /** Capture before migration, not afterwards when level() already refers to the destination. */
    public static void capture(ServerPlayer player) {
        if (atCitadel(player)) return;
        UUID universe = WorldMountAdapter.id(player.level());
        Spawn current = current(player);
        if (current == null || belongs(universe, current.dimension())) saveSpawn(EntityIdentity.data(player), universe, current);
    }
    public static void arrived(ServerPlayer player) {
        if (atCitadel(player)) {
            install(player, CitadelRespawns.bed(EntityIdentity.data(player)), null);
            return;
        }
        UUID universe = WorldMountAdapter.id(player.level());
        if (universe != null && WorldMountAdapter.owns(player.serverLevel())
                && UniverseCatalog.get(player.server).get(universe) != null) {
            if (firstArrival(EntityIdentity.data(player), universe, new Point(player.level().dimension().location(),
                    player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot())))
                Diagnostics.info("UNIVERSE_RESPAWN_FALLBACK", "player", player.getUUID(), "universe", universe,
                    "dimension", UniverseDimension.of(player.level()));
        }
        install(player, spawn(EntityIdentity.data(player), universe).orElse(null), universe);
    }
    public static void loggedIn(ServerPlayer player) {
        CompoundTag data = EntityIdentity.data(player);
        Spawn existing = current(player);
        if (!data.contains(KEY, Tag.TAG_COMPOUND)) {
            if (existing != null && !CitadelAccess.isCitadel(existing.dimension()))
                saveSpawn(data, WorldMountAdapter.id(existing.dimension()), existing);
        }
        seedCitadelFallback(player);
        arrived(player);
    }
    public static void seedCitadelFallback(ServerPlayer player) {
        CompoundTag data = EntityIdentity.data(player);
        CitadelRespawns.seedOverworld(data, current(player), spawn(data, null).orElse(null));
    }
    /** Only called after the real native setter accepted a bed/anchor/command. Loading is excluded. */
    public static void bound(ServerPlayer player) {
        if (INSTALLING.contains(player) || RESPAWNING.get() != null
                || player.server.getPlayerList().getPlayer(player.getUUID()) != player) return;
        UUID residence = WorldMountAdapter.id(player.level());
        Spawn accepted = current(player);
        CompoundTag data = EntityIdentity.data(player);
        boolean inCitadel = atCitadel(player);
        if (accepted == null ? inCitadel : CitadelAccess.isCitadel(accepted.dimension())) {
            CitadelRespawns.bindCitadel(player, accepted);
            install(player, inCitadel ? CitadelRespawns.bed(data) : spawn(data, residence).orElse(null), residence);
            return;
        }
        if (accepted != null) CitadelRespawns.rememberOverworld(player, accepted);
        UUID universe = accepted == null ? residence : WorldMountAdapter.id(accepted.dimension());
        saveSpawn(data, universe, accepted);
        // /spawnpoint may bind a different universe; it must not replace this residence's installed view.
        if (inCitadel || !Objects.equals(universe, residence))
            install(player, inCitadel ? CitadelRespawns.bed(data) : spawn(data, residence).orElse(null), residence);
        UniverseRuntime.get(player.server).playerChanged(player, true);
    }
    private static void install(ServerPlayer player, Spawn spawn, UUID universe) {
        INSTALLING.add(player);
        try {
            ParallelRespawnAccess access = (ParallelRespawnAccess) player;
            access.rtaddon$respawnDimension(spawn == null ? (universe == null ? Level.OVERWORLD : UniverseDimension.OVERWORLD.key(universe))
                : ResourceKey.create(Registries.DIMENSION, spawn.dimension()));
            access.rtaddon$respawnPosition(spawn == null ? null : spawn.pos());
            access.rtaddon$respawnAngle(spawn == null ? 0 : spawn.angle());
            access.rtaddon$respawnForced(spawn != null && spawn.forced());
        } finally { INSTALLING.remove(player); }
    }
    /** No hand-made XP or inventory restore. Vanilla's global seenCredits flag is reused. */
    public static void endExit(ServerPlayer player) {
        if (player.wonGame || PENDING.containsKey(player)) return;
        if (!WorldMountAdapter.owns(player.serverLevel()) || UniverseDimension.of(player.level()) != UniverseDimension.END) return;
        // Resolve first so blocked/deleted targets cannot strand a removed player behind credits.
        CompletableFuture<Destination> future = prepare(player);
        PENDING.put(player, future);
        future.whenCompleteAsync((destination, failure) -> {
            if (!PENDING.remove(player, future)) { if (destination != null) destination.close(); return; }
            if (failure != null) { failed(player, failure); return; }
            try (destination) {
                if (!validDestination(destination) || UniverseDimension.of(player.level()) != UniverseDimension.END) return;
                if (!net.minecraftforge.common.ForgeHooks.onTravelToDimension(player, destination.level().dimension())) return;
                ParallelRespawnAccess access = (ParallelRespawnAccess) player;
                access.rtaddon$changingDimension(true);
                player.unRide();
                player.serverLevel().removePlayerImmediately(player, Entity.RemovalReason.CHANGED_DIMENSION);
                player.wonGame = true;
                CREDITS.add(player);
                player.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.WIN_GAME, access.rtaddon$seenCredits() ? 0F : 1F));
                access.rtaddon$seenCredits(true);
            }
        }, player.server);
    }
    /** Packet bridge runs after PacketUtils' thread handoff, before wonGame is reset by vanilla. */
    public static boolean deferCommand(ServerPlayer player, ServerboundClientCommandPacket packet) {
        if (packet.getAction() != ServerboundClientCommandPacket.Action.PERFORM_RESPAWN
                || (!atCitadel(player) && WorldMountAdapter.id(player.level()) == null) || !player.wonGame && player.getHealth() > 0
                || READY.get() != null) return false;
        if (PENDING.containsKey(player)) return true;
        CompletableFuture<Destination> future = prepare(player);
        PENDING.put(player, future);
        future.whenCompleteAsync((destination, failure) -> {
            if (!PENDING.remove(player, future)) { if (destination != null) destination.close(); return; }
            if (failure != null) { failed(player, failure); return; }
            try (destination) {
                if (!validDestination(destination)) return;
                READY.set(destination);
                try { player.connection.handleClientCommand(packet); }
                finally { READY.remove(); }
            }
        }, player.server);
        return true;
    }
    private static boolean online(ServerPlayer player) {
        return player.server.getPlayerList().getPlayer(player.getUUID()) == player
            && player.connection != null && player.connection.isAcceptingMessages();
    }
    private static boolean atCitadel(ServerPlayer player) {
        return CitadelAccess.isCitadel(player.level().dimension());
    }
    private static boolean validDestination(Destination destination) {
        ServerPlayer player = destination.player();
        if (!online(player)) return false;
        if (destination.universe() == null) return atCitadel(player);
        if (!destination.universe().equals(WorldMountAdapter.id(player.level()))) return false;
        var entry = UniverseCatalog.get(player.server).get(destination.universe());
        return entry != null && entry.exists() && !entry.blocked() && entry.state() != UniverseCatalog.State.DRAINING;
    }
    public static CompletableFuture<Destination> prepare(ServerPlayer player) {
        if (atCitadel(player)) {
            seedCitadelFallback(player);
            return CitadelRespawns.prepare(player, true, () -> online(player) && atCitadel(player));
        }
        UUID universe = WorldMountAdapter.id(player.level());
        if (universe == null) return CompletableFuture.failedFuture(new IllegalStateException("NOT_PARALLEL"));
        CompoundTag data = EntityIdentity.data(player);
        Spawn bed = spawn(data, universe).orElse(null);
        Point backup = fallback(data, universe).orElse(null);
        if (backup == null) return CompletableFuture.failedFuture(new IllegalStateException("MISSING_PERSONAL_FALLBACK"));
        ResourceLocation residence = player.level().dimension().location();
        java.util.function.BooleanSupplier valid = () -> online(player) && residence.equals(player.level().dimension().location());
        if (bed == null) return preparePoint(player, universe, backup, null, valid);
        Point target = new Point(bed.dimension(), bed.pos().getX() + .5, bed.pos().getY(), bed.pos().getZ() + .5, bed.angle(), 0);
        return preparePoint(player, universe, target, bed, valid).thenComposeAsync(candidate -> {
            // true means alive/keepEverything: validation must not consume anchor charges.
            var position = Player.findRespawnPositionAndUseSpawnBlock(candidate.level(), bed.pos(), bed.angle(), bed.forced(), true);
            if (position.isPresent()) return CompletableFuture.completedFuture(candidate);
            candidate.close();
            saveSpawn(data, universe, null);
            return preparePoint(player, universe, backup, null, valid);
        }, player.server);
    }
    private static CompletableFuture<Destination> preparePoint(ServerPlayer player, UUID universe, Point point, Spawn spawn,
            java.util.function.BooleanSupplier valid) {
        return UniverseRuntime.get(player.server).prepare(universe, UniverseDimension.of(point.dimension()), new net.minecraft.world.level.ChunkPos(point.block()))
            .thenComposeAsync(level -> UniversePortals.load(level, point.block(), 32, valid)
                .thenApply(area -> new Destination(player, universe, point, spawn, area)), player.server);
    }
    /** Runs native death/credits respawn with a ready destination, preserving its inventory/Forge hooks. */
    public static ServerPlayer respawn(ServerPlayer player, boolean keepEverything, Supplier<ServerPlayer> original) {
        boolean citadel = atCitadel(player);
        if (!citadel && WorldMountAdapter.id(player.level()) == null) return original.get();
        Destination destination = READY.get();
        if (destination == null || destination.player() != player) {
            // Mod callers should use requestRespawn below. Never silently respawn in the native overworld.
            requestRespawn(player, keepEverything);
            return player;
        }
        // Recheck in the same server turn as native respawn; preparation may have awaited other tasks.
        if (citadel && !CitadelRespawns.stillUsable(destination)) {
            requestRespawn(player, keepEverything);
            return player;
        }
        if (!citadel && !destination.fallback() && Player.findRespawnPositionAndUseSpawnBlock(destination.level(),
                destination.spawn().pos(), destination.spawn().angle(), destination.spawn().forced(), true).isEmpty()) {
            saveSpawn(EntityIdentity.data(player), destination.universe(), null);
            requestRespawn(player, keepEverything);
            return player;
        }
        Spawn previous = current(player);
        Spawn target = destination.spawn();
        if (destination.fallback()) target = new Spawn(destination.point().dimension(), destination.point().block(), destination.point().yaw(), true);
        install(player, target, destination.universe());
        Destination outer = RESPAWNING.get();
        RESPAWNING.set(destination);
        try {
            ServerPlayer replacement = original.get();
            if (citadel) {
                arrived(replacement);
                Diagnostics.info("CITADEL_RESPAWN", "player", player.getUUID(), "dimension", replacement.level().dimension().location(),
                    "fallback", CitadelRespawns.kind(destination));
            } else install(replacement, spawn(EntityIdentity.data(replacement), destination.universe()).orElse(null), destination.universe());
            CREDITS.remove(player);
            return replacement;
        } finally {
            install(player, previous, destination.universe());
            if (outer == null) RESPAWNING.remove(); else RESPAWNING.set(outer);
        }
    }
    /** Explicit asynchronous entry for runtime probes and mod-driven respawn, without a client packet. */
    public static CompletableFuture<ServerPlayer> requestRespawn(ServerPlayer player, boolean keepEverything) {
        if (PENDING.containsKey(player)) return CompletableFuture.failedFuture(new IllegalStateException("RESPAWN_PENDING"));
        CompletableFuture<Destination> future = prepare(player);
        PENDING.put(player, future);
        return future.thenComposeAsync(destination -> {
            PENDING.remove(player, future);
            try (destination) {
                if (!validDestination(destination)) throw new IllegalStateException("PLAYER_LEFT");
                if (destination.universe() == null && !CitadelRespawns.stillUsable(destination)) {
                    destination.close();
                    return requestRespawn(player, keepEverything);
                }
                READY.set(destination);
                try {
                    ServerPlayer replacement = player.server.getPlayerList().respawn(player, keepEverything);
                    player.connection.player = replacement;
                    player.connection.resetPosition();
                    return CompletableFuture.completedFuture(replacement);
                } finally { READY.remove(); }
            }
        }, player.server).whenCompleteAsync((result, failure) -> {
            PENDING.remove(player, future);
            if (failure != null) failed(player, failure);
        }, player.server);
    }
    /** Scoped data for the narrow PlayerList substitutions; null outside this one respawn call. */
    public static Destination respawning() { return RESPAWNING.get(); }
    public static boolean constructing(ServerPlayer player) {
        Destination destination = RESPAWNING.get();
        return destination != null && !destination.sharedSpawn() && destination.player().getUUID().equals(player.getUUID());
    }
    /** Credits remove the player from ServerLevel.players, but their old level must survive until respawn. */
    public static boolean busy(ServerLevel level) {
        return PENDING.keySet().stream().anyMatch(player -> player.serverLevel() == level)
            || CREDITS.stream().anyMatch(player -> player.serverLevel() == level);
    }
    public static void forget(ServerPlayer player) { PENDING.remove(player); INSTALLING.remove(player); CREDITS.remove(player); }
    public static void clear(MinecraftServer server) {
        PENDING.keySet().removeIf(player -> player.server == server);
        INSTALLING.removeIf(player -> player.server == server);
        CREDITS.removeIf(player -> player.server == server);
    }
    private static void failed(ServerPlayer player, Throwable failure) {
        if (atCitadel(player)) Diagnostics.error("CITADEL_RESPAWN_FAILED", failure, "player", player.getUUID());
        else Diagnostics.error("UNIVERSE_RESPAWN_FAILED", failure, "player", player.getUUID(), "universe", WorldMountAdapter.id(player.level()));
        if (online(player)) player.displayClientMessage(Component.translatable("message.rick_technology_addon.universe.preparation_failed"), false);
    }
}
