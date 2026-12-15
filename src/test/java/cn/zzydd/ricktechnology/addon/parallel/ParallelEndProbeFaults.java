package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndAccess;
import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndCity;
import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndPlan;
import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndService;
import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.structures.EndCityPieces;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;

import static cn.zzydd.ricktechnology.addon.parallel.ParallelEndProbeSupport.*;

/** Real NBT/I/O failure injection, strictly in UUID test targets and explicitly disposable source fixtures. */
final class ParallelEndProbeFaults {
    private ParallelEndProbeFaults() {}

    static CompletableFuture<Void> durable(ServerLevel level) {
        // NO probe save before these reads: otherwise the regression would repair its own missing flush.
        var fight = level.getDragonFight().saveData();
        BlockPos portal = fight.exitPortalLocation().orElseThrow();
        ChunkPos pos = new ChunkPos(portal);
        EndCrystal crystal = entities(level).stream().filter(EndCrystal.class::isInstance)
            .map(EndCrystal.class::cast).findFirst().orElseThrow(() -> new AssertionError("BETA6_END native generated crystals missing"));
        UUID crystalId = crystal.getUUID();
        var manager = (ParallelEndAccess.Entities)(Object)ParallelEndSource.entities(level);
        var storage = (ParallelEndAccess.Storage)(Object)manager.rtaddon$endStorage();
        var entityDisk = storage.rtaddon$endWorker().loadAsync(new ChunkPos(crystal.blockPosition()));
        var terrainDisk = level.getChunkSource().chunkMap.read(pos);
        return terrainDisk.thenCombineAsync(entityDisk, (blocks, savedEntities) -> {
            require(blocks.isPresent(), "arena ready but portal chunk never persisted");
            var decoded = ChunkSerializer.read(level, level.getPoiManager(), pos, blocks.orElseThrow());
            require(decoded.getBlockState(portal).is(Blocks.BEDROCK), "completed arena portal absent from native disk NBT");
            require(savedEntities.isPresent(), "arena ready but crystal entity storage never persisted");
            boolean found = false;
            for (Tag entry : savedEntities.orElseThrow().getList("Entities", Tag.TAG_COMPOUND)) {
                CompoundTag tag = (CompoundTag)entry;
                if (tag.hasUUID("UUID") && tag.getUUID("UUID").equals(crystalId)) found = true;
            }
            require(found, "arena completion preceded native crystal entity flush");
            System.out.println("BETA6_END_CHECK arena-native-terrain-and-entity-durable-before-probe-save");
            return (Void)null;
        }, level.getServer());
    }

    static void pending(ServerLevel existing) throws Exception {
        var original = ParallelEndService.prepared(existing);
        Path parent = original.endRoot().resolve("end-probe-faults");
        // Includes the dangerous last-step/complete shortcut: a pending intent always wins.
        for (int variant = 0; variant < 3; variant++) {
            UUID id = UUID.randomUUID();
            Path root = parent.resolve(id.toString());
            Path endRoot = root.resolve(UniverseDimension.END.suffix());
            var prepared = new ParallelEndService.Prepared(id, original.kind(), original.seed(), endRoot,
                original.sourceTick(), original.plan());
            CompoundTag interrupted = read(local(original));
            interrupted.putUUID("Universe", id);
            interrupted.putBoolean("ArenaComplete", variant == 2);
            interrupted.putInt("ArenaStep", variant == 0 ? 0 : 999);
            interrupted.putInt("ArenaMutationPending", 0);
            write(local(prepared), interrupted);
            boolean rejected = false;
            try {
                WorldMountAdapter.mount(existing.getServer(), id, UniverseDimension.END, original.seed(), root, true,
                    target -> ParallelEndService.bind(target, prepared));
            } catch (IOException expected) {
                require(hasMessage(expected, "Interrupted End arena mutation"), "pending rejected for correct reason, not unrelated mount error");
                rejected = true;
            } finally {
                ServerLevel leaked = existing.getServer().getLevel(UniverseDimension.END.key(id));
                if (leaked != null) {
                    ParallelEndService.detach(leaked);
                    WorldMountAdapter.close(existing.getServer(), id);
                }
            }
            require(rejected, "persisted pending intent accepted on bind variant=" + variant);
            require(read(local(prepared)).contains("ArenaMutationPending"), "failure preserved repair evidence");
        }
        System.out.println("BETA6_END_CHECK interrupted-arena-bind-rejected-all-three-states");
    }

    static CompletableFuture<Void> city(MinecraftServer server, Source source, Path root) {
        try { return new City(server, source.level, root).run(); }
        catch (Throwable error) { return CompletableFuture.failedFuture(error); }
    }

    private static boolean hasMessage(Throwable error, String text) {
        for (int depth = 0; error != null && depth < 12; depth++, error = error.getCause())
            if (String.valueOf(error.getMessage()).contains(text)) return true;
        return false;
    }

    private static CompletableFuture<Void> rejected(MinecraftServer server, CompletableFuture<Void> work, String reason) {
        // A never-completing terrain future exposes an illicit recapture instead of providing fresh source NBT.
        return until(server, "fail closed: " + reason, 40, work::isDone).thenRunAsync(() -> {
            require(work.isCompletedExceptionally(), "expected failure: " + reason);
            try { work.join(); throw new AssertionError("BETA6_END accepted corrupt frozen record"); }
            catch (CompletionException error) { require(hasMessage(error, reason), "specific failure: " + reason + ": " + error); }
        }, server);
    }

    private static final class City {
        final MinecraftServer server;
        final ServerLevel source;
        final Path root;
        final ParallelEndService.Prepared prepared;
        final Tickets tickets;
        final List<ChunkPos> chunks = new ArrayList<>();
        final List<Entity> created = new ArrayList<>();
        final CompoundTag start = new CompoundTag();
        final AtomicInteger recursiveReads = new AtomicInteger();
        ChunkPos frameChunk;
        ItemFrame frame;
        Path record;
        CompoundTag frozen;

        City(MinecraftServer server, ServerLevel source, Path root) {
            this.server = server; this.source = source; this.root = root;
            UUID id = UUID.randomUUID();
            var plan = ParallelEndPlan.normalize(UniverseCatalog.Kind.MIRROR, source.getSeed(),
                EndDragonFight.Data.DEFAULT, false, false);
            prepared = new ParallelEndService.Prepared(id, UniverseCatalog.Kind.MIRROR, source.getSeed(),
                root.resolve(id.toString()).resolve("end"), source.getGameTime(), plan);
            tickets = new Tickets(source);
            // Certified vanilla ship TEMPLATE and real native ItemFrame, not a synthetic claim of ship membership.
            var piece = new EndCityPieces.EndCityPiece(source.getStructureManager(), "ship",
                new BlockPos(1024, 120, 1024), Rotation.NONE, true);
            ListTag children = new ListTag();
            children.add(piece.createTag(StructurePieceSerializationContext.fromLevel(source)));
            start.putString("id", "minecraft:end_city");
            start.put("Children", children);
            var bounds = piece.getBoundingBox();
            for (int x = bounds.minX() >> 4; x <= bounds.maxX() >> 4; x++)
                for (int z = bounds.minZ() >> 4; z <= bounds.maxZ() >> 4; z++) chunks.add(new ChunkPos(x, z));
            require(chunks.size() <= 32, "bounded ship fixture chunks");
        }

        CompletableFuture<Void> run() {
            return tickets.load(chunks).thenComposeAsync(ignored -> {
                try {
                    var markers = chunks.stream().flatMap(chunk ->
                        ParallelEndCity.markers(source.getStructureManager(), List.of(start), chunk).stream()).toList();
                    var location = markers.stream().filter(marker -> marker.type().equals("frame")).findFirst().orElseThrow();
                    require(markers.stream().anyMatch(marker -> marker.type().equals("sentry")), "real ship contains Sentry markers");
                    frameChunk = new ChunkPos(location.position());
                    require(!ParallelEndService.inFrozenArena(frameChunk), "city fixture outside frozen arena");
                    source.setBlock(location.position(), Blocks.AIR.defaultBlockState(), 2);
                    source.setBlock(location.position().relative(location.facing().getOpposite()), Blocks.PURPUR_BLOCK.defaultBlockState(), 2);
                    frame = new ItemFrame(source, location.position(), location.facing());
                    ItemStack elytra = new ItemStack(Items.ELYTRA);
                    elytra.getOrCreateTag().putString("EndProbePayload", "frozen-source-nbt");
                    elytra.setDamageValue(37);
                    frame.setItem(elytra);
                    require(source.addFreshEntity(frame), "source certified frame added");
                    created.add(frame);
                    // A player's arbitrary nearby elytra is NOT a certified ship marker.
                    BlockPos other = new BlockPos(frameChunk.getMinBlockX() + 1, 180, frameChunk.getMinBlockZ() + 1);
                    source.setBlock(other.north(), Blocks.PURPUR_BLOCK.defaultBlockState(), 2);
                    ItemFrame playerFrame = new ItemFrame(source, other, Direction.SOUTH);
                    playerFrame.setItem(new ItemStack(Items.ELYTRA));
                    require(source.addFreshEntity(playerFrame), "source unrelated frame added");
                    created.add(playerFrame);
                    CompoundTag terrain = new CompoundTag(), structures = new CompoundTag(), starts = new CompoundTag();
                    starts.put("minecraft:end_city", start.copy());
                    structures.put("starts", starts);
                    terrain.put("structures", structures);
                    record = prepared.endRoot().resolve("parallel-end/city/" + frameChunk.x + "." + frameChunk.z + ".dat");
                    return capture(frameChunk, CompletableFuture.completedFuture(Optional.of(terrain)));
                } catch (Throwable error) { return CompletableFuture.failedFuture(error); }
            }, server).thenComposeAsync(ignored -> ticks(server, 2), server).thenComposeAsync(ignored -> {
                try {
                    frozen = read(record);
                    ListTag objects = frozen.getList("Objects", Tag.TAG_COMPOUND);
                    List<CompoundTag> frames = new ArrayList<>();
                    for (Tag raw : objects) if (((CompoundTag)raw).getString("Type").equals("frame")) frames.add((CompoundTag)raw);
                    require(frames.size() == 1, "only the certified source elytra frame captured");
                    CompoundTag saved = frames.get(0);
                    require(saved.hasUUID("LocalUUID") && !saved.getUUID("LocalUUID").equals(frame.getUUID()), "frame gets local UUID");
                    require(saved.getCompound("Item").equals(frame.getItem().save(new CompoundTag())), "elytra damage/custom NBT preserved");
                    frame.setItem(ItemStack.EMPTY);
                    // Existing completed record must not await/inspect terrain or ask for another source chunk.
                    return capture(frameChunk, new CompletableFuture<>());
                } catch (Throwable error) { return CompletableFuture.failedFuture(error); }
            }, server).thenComposeAsync(ignored -> {
                try {
                    require(read(record).equals(frozen), "later source frame removal did not rewrite frozen objects");
                    Path intent = record.resolveSibling(record.getFileName() + ".started");
                    require(Files.isRegularFile(intent), "city capture intent persisted");
                    Files.delete(record); // Only this newly-created, known fixture record; leave its intent intact.
                    return rejected(server, capture(frameChunk, new CompletableFuture<>()), "Incomplete city first sample");
                } catch (Throwable error) { return CompletableFuture.failedFuture(error); }
            }, server).thenComposeAsync(ignored -> {
                try {
                    require(!Files.exists(record), "missing frozen record must NOT be repaired by reading source again");
                    write(record, frozen);
                    CompoundTag corrupt = frozen.copy(); corrupt.putInt("Schema", 999);
                    write(record, corrupt);
                    return rejected(server, capture(frameChunk, new CompletableFuture<>()), "Invalid frozen city entity record");
                } catch (Throwable error) { return CompletableFuture.failedFuture(error); }
            }, server).thenRunAsync(() -> {
                try {
                    require(read(record).getInt("Schema") == 999, "corrupt record not overwritten by fresh source");
                    require(recursiveReads.get() == 0, "no recursive source capture");
                    write(record, frozen);
                    System.out.println("BETA6_END_CHECK city-certified-frame-frozen-missing-corrupt-fail-closed");
                } catch (Exception error) { throw new CompletionException(error); }
            }, server).whenCompleteAsync((ignored, error) -> {
                for (Entity entity : created) entity.discard();
                tickets.close();
            }, server);
        }

        CompletableFuture<Void> capture(ChunkPos pos, CompletableFuture<Optional<CompoundTag>> terrain) {
            return ParallelEndService.captureChunk(prepared, source, pos, terrain, lookup -> {
                recursiveReads.incrementAndGet();
                return CompletableFuture.failedFuture(new AssertionError("BETA6_END recursive source reread " + lookup));
            });
        }
    }
}
