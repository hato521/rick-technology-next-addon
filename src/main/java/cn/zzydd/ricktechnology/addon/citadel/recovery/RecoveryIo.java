package cn.zzydd.ricktechnology.addon.citadel.recovery;

import net.minecraft.Util;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.chunk.storage.IOWorker;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.regex.Pattern;

final class RecoveryIo {
    private static final Pattern REGION_FILE = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private static final TicketType<ChunkPos> TICKET = TicketType.create("rtaddon_citadel_recovery",
        Comparator.comparingLong(ChunkPos::toLong));

    // Snapshot on the server thread. The region worker only receives detached NBT.
    static CompletableFuture<Void> save(ServerLevel city, LevelChunk chunk) {
        if (!(city.getChunkSource().chunkScanner() instanceof IOWorker storage)) {
            throw new IllegalStateException("Citadel world lacks its native region worker");
        }
        return storage.store(chunk.getPos(), ChunkSerializer.write(city, chunk))
            .thenCompose(ignored -> storage.synchronize(true));
    }

    static CompletableFuture<LinkedHashSet<Long>> inventory(Path cityFolder) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                var chunks = new LinkedHashSet<Long>();
                regions(cityFolder.resolve("region"), chunks);
                regions(cityFolder.resolve("entities"), chunks);
                return chunks;
            } catch (IOException problem) {
                throw new CompletionException(problem);
            }
        }, Util.ioPool());
    }

    private static void regions(Path directory, LinkedHashSet<Long> result) throws IOException {
        if (Files.notExists(directory)) return;
        try (var files = Files.list(directory)) {
            for (Path file : files.sorted().toList()) {
                var name = REGION_FILE.matcher(file.getFileName().toString());
                if (!name.matches()) continue;
                int startX = Math.multiplyExact(Integer.parseInt(name.group(1)), 32);
                int startZ = Math.multiplyExact(Integer.parseInt(name.group(2)), 32);
                var locations = ByteBuffer.allocate(4096);
                try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
                    if (channel.size() == 0L) continue;
                    while (locations.hasRemaining()) {
                        if (channel.read(locations) < 0) throw new EOFException("Short Citadel region header: " + file);
                    }
                }
                locations.flip();
                for (int slot = 0; slot < 1024; slot++) {
                    if (locations.getInt() != 0) result.add(ChunkPos.asLong(startX + (slot & 31), startZ + (slot >>> 5)));
                }
            }
        }
    }

    static final class Lease implements AutoCloseable {
        private final ServerLevel level;
        private final ChunkPos chunk;
        private final int distance;
        private boolean released;

        Lease(ServerLevel level, ChunkPos chunk, int distance) {
            this.level = level;
            this.chunk = chunk;
            this.distance = distance;
            level.getChunkSource().addRegionTicket(TICKET, chunk, distance, chunk);
        }

        LevelChunk loaded() { return level.getChunkSource().getChunkNow(chunk.x, chunk.z); }
        boolean entitiesLoaded() { return level.areEntitiesLoaded(chunk.toLong()); }

        @Override public void close() {
            if (released) return;
            released = true;
            level.getChunkSource().removeRegionTicket(TICKET, chunk, distance, chunk);
        }
    }
}
