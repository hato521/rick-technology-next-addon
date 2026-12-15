package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.api.HuntWorlds.Availability;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.ChunkPos;

/** Checks a cold native region header without loading the chunk or blocking a game thread. */
public final class ParallelChunkSurvey {
    private static final int MAX_REQUESTS = 512;
    private static final int ABSENCE_TICKS = 120;
    private static final Map<MinecraftServer, Map<Key, Probe>> PROBES = new WeakHashMap<>();
    private record Key(UUID world, ChunkPos chunk) {}
    private record Probe(int tick, CompletableFuture<Availability> read) {}
    private ParallelChunkSurvey() {}

    public static Availability inspect(MinecraftServer server, UUID id, ChunkPos chunk) {
        var runtime = UniverseRuntime.get(server);
        var entry = runtime.catalog().get(id);
        if (entry == null || !entry.exists() || entry.state() == UniverseCatalog.State.DRAINING)
            return Availability.UNKNOWN;
        var level = runtime.level(id);
        if (level != null && ((ParallelChunkOwner)level.getChunkSource().chunkMap).rtaddon$hasChunkHolder(chunk.toLong()))
            return Availability.OCCUPIED;
        if (UniverseQuota.get(server).completed(id, chunk.toLong())) return Availability.OCCUPIED;

        var checks = PROBES.computeIfAbsent(server, ignored -> new LinkedHashMap<>());
        var key = new Key(id, chunk);
        int now = server.getTickCount();
        Probe prior = checks.get(key);
        if (prior != null) {
            Availability answer = prior.read().getNow(Availability.UNKNOWN);
            if (answer == Availability.OCCUPIED || !prior.read().isDone() || now - prior.tick() < ABSENCE_TICKS)
                return answer;
            checks.remove(key);
        }
        if (checks.size() >= MAX_REQUESTS) {
            Iterator<Probe> oldest = checks.values().iterator();
            while (oldest.hasNext()) {
                Probe check = oldest.next();
                if (check.read().isDone() && now - check.tick() >= ABSENCE_TICKS) {
                    oldest.remove();
                    break;
                }
            }
            if (checks.size() >= MAX_REQUESTS) return Availability.UNKNOWN;
        }
        Path regionRoot = runtime.storage().dimension(id, UniverseDimension.OVERWORLD);
        // Forge's native RegionFileStorage can use dimensions/<namespace>/<path> even when
        // the addon's metadata and materialization markers are in the short child directory.
        var dimensionKey = UniverseDimension.OVERWORLD.key(id).location();
        Path nativeRoot = runtime.storage().universe(id).resolve("dimensions")
                .resolve(dimensionKey.getNamespace()).resolve(dimensionKey.getPath());
        CompletableFuture<Availability> read = CompletableFuture.supplyAsync(() -> {
            try {
                var shortPath = onDisk(regionRoot, chunk);
                if (shortPath == Availability.OCCUPIED) return shortPath;
                var nativePath = onDisk(nativeRoot, chunk);
                return nativePath == Availability.UNTOUCHED ? shortPath : nativePath;
            } catch (IOException | RuntimeException failure) {
                Diagnostics.debug("UNIVERSE_SURVEY_IO", "world", id, "chunk", chunk, "error", failure.getMessage());
                return Availability.UNKNOWN;
            }
        }, Util.ioPool());
        checks.put(key, new Probe(now, read));
        return Availability.UNKNOWN;
    }

    private static Availability onDisk(Path root, ChunkPos chunk) throws IOException {
        if (Files.isRegularFile(root.resolve("materialized").resolve(chunk.x + "." + chunk.z), LinkOption.NOFOLLOW_LINKS))
            return Availability.OCCUPIED;
        Path region = root.resolve("region").resolve("r." + chunk.getRegionX() + "." + chunk.getRegionZ() + ".mca");
        try (FileChannel file = FileChannel.open(region, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            ByteBuffer location = ByteBuffer.allocate(Integer.BYTES);
            long offset = Integer.BYTES * ((chunk.x & 31) + (chunk.z & 31) * 32);
            while (location.hasRemaining()) {
                int count = file.read(location, offset + location.position());
                if (count <= 0) return Availability.UNKNOWN;
            }
            return location.getInt(0) == 0 ? Availability.UNTOUCHED : Availability.OCCUPIED;
        } catch (NoSuchFileException none) {
            return Availability.UNTOUCHED;
        }
    }

    static void stopped(MinecraftServer server) {
        PROBES.remove(server);
    }
}
