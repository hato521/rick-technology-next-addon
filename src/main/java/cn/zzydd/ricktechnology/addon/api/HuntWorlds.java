package cn.zzydd.ricktechnology.addon.api;

import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkSurvey;
import cn.zzydd.ricktechnology.addon.parallel.SmithResidence;
import cn.zzydd.ricktechnology.addon.parallel.UniverseBorders;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import cn.zzydd.ricktechnology.addon.parallel.UniverseRuntime;
import cn.zzydd.ricktechnology.addon.parallel.structure.ParallelStructures;
import java.util.Collection;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;

/** Parallel world queries and admissions on the logical server thread. The UUID is the durable identity. */
public final class HuntWorlds {
    private HuntWorlds() {}

    public record World(UUID id, String address, int radius, boolean locked, boolean retiring, boolean blocked) {}
    public record Residence(UUID id, int templateVersion, BlockPos origin, Rotation rotation, BlockPos garage) {}
    public record ResidenceSearch(boolean pending, Optional<Residence> placed) {}

    public static ResidenceSearch locateResidence(MinecraftServer server, UUID universe) {
        return SmithResidence.locate(server, universe);
    }

    public record Ruin(String kind, BlockPos anchor, UUID key) {}
    public enum Availability { UNTOUCHED, OCCUPIED, UNKNOWN }

    public static Optional<World> byAddress(MinecraftServer server, String address) {
        var runtime = UniverseRuntime.get(server);
        return runtime.catalog().resolve(address).filter(UniverseCatalog.Entry::exists).map(row -> view(runtime, row));
    }

    public static Optional<World> byId(MinecraftServer server, UUID id) {
        var runtime = UniverseRuntime.get(server);
        return Optional.ofNullable(runtime.catalog().get(id)).filter(UniverseCatalog.Entry::exists).map(row -> view(runtime, row));
    }

    public static Optional<World> at(ServerLevel level) {
        var runtime = UniverseRuntime.get(level.getServer());
        return Optional.ofNullable(UniverseRuntime.entry(level)).filter(UniverseCatalog.Entry::exists).map(row -> view(runtime, row));
    }

    public static Optional<ServerLevel> loaded(MinecraftServer server, UUID id) {
        var runtime = UniverseRuntime.get(server);
        return byId(server, id).filter(world -> !world.retiring() && !world.blocked()).map(world -> runtime.level(id));
    }

    public static String randomAddress() {
        return UniverseCatalog.randomAddress(ThreadLocalRandom.current());
    }

    public static Optional<World> discover(ServerPlayer player, ResourceLocation intent, String address, ChunkPos center) {
        var runtime = UniverseRuntime.get(player.serverLevel().getServer());
        String canonical = address.strip().toUpperCase(Locale.ROOT);
        if (!canonical.matches("[A-Z]-[0-9]{1,18}")) return Optional.empty();
        try {
            var row = runtime.discoverExact(player, intent, canonical, center);
            return row.exists() && row.address().equals(canonical) ? Optional.of(view(runtime, row)) : Optional.empty();
        } catch (IllegalStateException | IllegalArgumentException unavailable) {
            return Optional.empty();
        }
    }

    /** Mounts or wakes the original instance. A successful result does not imply any specific loaded chunk. */
    public static CompletableFuture<ServerLevel> prepare(MinecraftServer server, UUID id, ChunkPos center) {
        return UniverseRuntime.get(server).prepare(id, center);
    }

    /** Stable positive observations include cold native region entries and committed materialization. */
    public static Availability inspect(MinecraftServer server, UUID id, ChunkPos chunk) {
        return ParallelChunkSurvey.inspect(server, id, chunk);
    }

    public static boolean reserve(ServerLevel level, Collection<ChunkPos> chunks) {
        return at(level).filter(world -> !world.retiring() && !world.blocked()).isPresent()
            && UniverseRuntime.reserveChunks(level, chunks);
    }

    public static boolean reserved(ServerLevel level, ChunkPos chunk) {
        return SmithResidence.reserved(level, chunk);
    }

    public static Optional<Residence> residence(ServerLevel level) {
        return SmithResidence.residence(level);
    }

    // The original public query promises these three equipped ruins to existing callers.
    private static final Set<String> EQUIPPED_RUINS = Set.of("war_outpost", "derelict_laboratory", "derelict_archive");

    public static Optional<Ruin> ruinAt(ServerLevel level, BlockPos pos, int maxDistance) {
        return ruinAt(level, pos, maxDistance, EQUIPPED_RUINS);
    }

    /** Search published, loaded starts only. Apply the caller's selection before choosing the nearest. */
    public static Optional<Ruin> ruinAt(ServerLevel level, BlockPos pos, int maxDistance, Set<String> kinds) {
        return ParallelStructures.findRuin(level, pos, maxDistance, kinds);
    }

    private static World view(UniverseRuntime runtime, UniverseCatalog.Entry row) {
        ServerLevel mounted = runtime.level(row.id());
        double radius = mounted == null ? UniverseBorders.radius(UniverseRuntime.options()) : mounted.getWorldBorder().getSize() / 2;
        return new World(row.id(), row.address(), (int)Math.floor(radius), row.locked(),
            row.state() == UniverseCatalog.State.DRAINING, row.blocked());
    }
}
