package cn.zzydd.ricktechnology.addon.parallel.end;

import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog.Kind;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.structures.EndCityPieces;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Frozen, position-certified End-city exceptions. Never runs a structure placement or copies a source shulker.
 * The generic lookup argument is deliberately NOT recursively invoked: A->B->A reference cycles would await
 * terrain completion which itself awaits these observers. Instead, metadata-only start reads have their own
 * first-read journal and use vanilla's ordered raw terrain I/O; they cannot invoke an entity observer.
 */
public final class ParallelEndCity {
    private static final int MAX_STARTS = 16, MAX_PIECES = 512, MAX_MARKERS = 1024;
    private static final Map<Path, CompletableFuture<Void>> CAPTURES = new HashMap<>();
    private static final Map<Path, CompletableFuture<CompoundTag>> STARTS = new HashMap<>();
    public record Marker(String type, BlockPos position, Direction facing) {}
    private ParallelEndCity() {}

    public static CompletableFuture<Void> capture(ParallelEndService.Prepared prepared, ServerLevel source, ChunkPos pos,
            CompletableFuture<Optional<CompoundTag>> terrain,
            Function<ChunkPos, CompletableFuture<Optional<CompoundTag>>> unusedRecursiveLookup) {
        WorldMountAdapter.requireServerThread(source.getServer());
        if (prepared.kind() != Kind.MIRROR) return CompletableFuture.completedFuture(null);
        // Arena crystals were captured with the fight at T0. NO second live entity read here.
        if (ParallelEndService.inFrozenArena(pos)) return CompletableFuture.completedFuture(null);
        Path file = file(prepared, pos);
        var existing = CAPTURES.get(file);
        if (existing != null) return existing;
        try {
            if (Files.exists(file)) {
                return CompletableFuture.runAsync(() -> validate(ParallelEndFiles.readUnchecked(file), prepared, pos),
                    ParallelEndFiles.IO);
            }
            Path claim = file.resolveSibling(file.getFileName() + ".started");
            if (Files.exists(claim)) throw new IOException("Incomplete city first sample; refusing recapture " + pos);
            ParallelEndFiles.claim(claim);
            // Capture live entities immediately, before waiting for disk terrain or any executor continuation.
            var entities = ParallelEndSource.specialEntities(source, pos);
            var result = terrain.thenComposeAsync(blocks -> {
                if (blocks.isEmpty()) return CompletableFuture.completedFuture(List.<CompoundTag>of());
                CompoundTag structures = blocks.get().getCompound("structures");
                CompoundTag local = structures.getCompound("starts").getCompound("minecraft:end_city");
                long[] refs = structures.getCompound("References").getLongArray("minecraft:end_city");
                if (refs.length > MAX_STARTS) return CompletableFuture.failedFuture(new IOException("End-city reference budget exceeded"));
                List<CompletableFuture<CompoundTag>> reads = new ArrayList<>();
                if (!local.isEmpty() && !local.getString("id").equals("INVALID")) reads.add(CompletableFuture.completedFuture(local));
                for (long ref : refs) {
                    if (ref == pos.toLong()) continue; // use the already frozen local start, never self-await
                    ChunkPos start = new ChunkPos(ref);
                    if (Math.abs((long)start.x - pos.x) > 8 || Math.abs((long)start.z - pos.z) > 8)
                        return CompletableFuture.failedFuture(new IOException("Invalid distant End-city reference"));
                    reads.add(start(prepared, source, start));
                }
                return CompletableFuture.allOf(reads.toArray(CompletableFuture[]::new))
                    .thenApply(ignored -> reads.stream().map(CompletableFuture::join).toList());
            }, source.getServer()).thenCombineAsync(entities, (starts, savedEntities) -> {
                List<Marker> markers = markers(source.getStructureManager(), starts, pos);
                return build(prepared, pos, markers, savedEntities);
            }, source.getServer()).thenAcceptAsync(tag -> ParallelEndFiles.writeUnchecked(file, tag), ParallelEndFiles.IO);
            CAPTURES.put(file, result);
            result.whenCompleteAsync((value, error) -> CAPTURES.remove(file, result), source.getServer());
            return result;
        } catch (Exception error) {
            return CompletableFuture.failedFuture(error);
        }
    }

    private static CompletableFuture<CompoundTag> start(ParallelEndService.Prepared prepared, ServerLevel source, ChunkPos pos) {
        WorldMountAdapter.requireServerThread(source.getServer());
        Path path = ParallelEndFiles.directory(prepared.endRoot()).resolve("city-starts").resolve(pos.x + "." + pos.z + ".dat");
        var pending = STARTS.get(path);
        if (pending != null) return pending;
        try {
            if (Files.exists(path)) return CompletableFuture.supplyAsync(() -> ParallelEndFiles.readUnchecked(path), ParallelEndFiles.IO);
            Path claim = path.resolveSibling(path.getFileName() + ".started");
            if (Files.exists(claim)) throw new IOException("Missing frozen city structure start " + pos);
            ParallelEndFiles.claim(claim);
            var result = ParallelEndSource.terrain(source, pos).thenApplyAsync(blocks -> {
                if (blocks.isEmpty()) throw new IllegalStateException("Referenced city start is absent " + pos);
                CompoundTag tag = blocks.get().getCompound("structures").getCompound("starts").getCompound("minecraft:end_city").copy();
                if (tag.isEmpty() || tag.getString("id").equals("INVALID"))
                    throw new IllegalStateException("Referenced End city has no valid start " + pos);
                ParallelEndFiles.writeUnchecked(path, tag);
                return tag;
            }, ParallelEndFiles.IO);
            STARTS.put(path, result);
            result.whenCompleteAsync((value, error) -> STARTS.remove(path, result), source.getServer());
            return result;
        } catch (Exception error) { return CompletableFuture.failedFuture(error); }
    }

    public static List<Marker> markers(StructureTemplateManager manager, List<CompoundTag> starts, ChunkPos chunk) {
        Map<String, Marker> result = new LinkedHashMap<>();
        int pieces = 0, markers = 0;
        for (CompoundTag start : starts) {
            if (!start.getString("id").equals("minecraft:end_city")) throw new IllegalArgumentException("Not a vanilla End city");
            ListTag children = start.getList("Children", Tag.TAG_COMPOUND);
            pieces += children.size();
            if (pieces > MAX_PIECES) throw new IllegalArgumentException("End-city piece budget exceeded");
            for (Tag child : children) {
                CompoundTag pieceTag = (CompoundTag)child;
                if (!pieceTag.getString("id").equals("minecraft:ecp")) continue;
                EndCityPieces.EndCityPiece piece = new EndCityPieces.EndCityPiece(manager, pieceTag);
                boolean ship = pieceTag.getString("Template").equals("ship")
                    || pieceTag.getString("Template").equals("minecraft:end_city/ship");
                var blocks = piece.template().filterBlocks(piece.templatePosition(), piece.placeSettings(), Blocks.STRUCTURE_BLOCK);
                markers += blocks.size();
                if (markers > MAX_MARKERS) throw new IllegalArgumentException("End-city marker budget exceeded");
                for (var block : blocks) {
                    if (!new ChunkPos(block.pos()).equals(chunk) || block.nbt() == null
                            || !block.nbt().getString("mode").equals("DATA")) continue;
                    String marker = block.nbt().getString("metadata");
                    String type = marker.startsWith("Sentry") ? "sentry" : ship && marker.startsWith("Elytra") ? "frame" : "";
                    if (type.isEmpty()) continue;
                    Marker value = new Marker(type, block.pos().immutable(), piece.getRotation().rotate(Direction.SOUTH));
                    result.putIfAbsent(type + ":" + block.pos().asLong(), value);
                }
            }
        }
        return List.copyOf(result.values());
    }

    static CompoundTag build(ParallelEndService.Prepared prepared, ChunkPos pos, List<Marker> markers, ListTag entities) {
        CompoundTag record = new CompoundTag();
        record.putInt("Schema", 1); record.putUUID("Universe", prepared.universeId()); record.putLong("Chunk", pos.toLong());
        ListTag objects = new ListTag();
        for (Marker marker : markers) {
            CompoundTag object = new CompoundTag();
            object.putString("Type", marker.type()); object.putLong("Position", marker.position().asLong());
            object.putUUID("LocalUUID", UUID.randomUUID());
            if (marker.type().equals("frame")) {
                CompoundTag source = findFrame(entities, marker);
                if (source == null) continue; // removed/empty/player-hung elsewhere: no replacement elytra
                object.putByte("Facing", (byte)marker.facing().get3DDataValue());
                object.put("Item", source.getCompound("Item").copy()); // full elytra NBT, no container retention
                object.putByte("ItemRotation", source.getByte("ItemRotation"));
                object.putBoolean("Invisible", source.getBoolean("Invisible"));
                object.putBoolean("Fixed", source.getBoolean("Fixed"));
                if (source.contains("ItemDropChance")) object.putFloat("ItemDropChance", source.getFloat("ItemDropChance"));
            }
            objects.add(object);
        }
        record.put("Objects", objects);
        record.putBoolean("Empty", objects.isEmpty()); // explicit success/skip, including source-absent chunks
        return record;
    }

    public static CompoundTag findFrame(ListTag entities, Marker marker) {
        if (!marker.type().equals("frame")) return null;
        for (Tag entry : entities) {
            CompoundTag tag = (CompoundTag)entry;
            if (tag.getString("id").equals("minecraft:item_frame")
                    && tag.getCompound("Item").getString("id").equals("minecraft:elytra")
                    && tag.getCompound("Item").getByte("Count") > 0
                    && tag.contains("TileX", Tag.TAG_INT) && tag.contains("TileY", Tag.TAG_INT) && tag.contains("TileZ", Tag.TAG_INT)
                    && ParallelEndSource.hangingPosition(tag).equals(marker.position())
                    && tag.getByte("Facing") == marker.facing().get3DDataValue())
                return tag;
        }
        return null;
    }
    static Path file(ParallelEndService.Prepared prepared, ChunkPos pos) {
        return ParallelEndFiles.directory(prepared.endRoot()).resolve("city").resolve(pos.x + "." + pos.z + ".dat");
    }
    static void validate(CompoundTag record, ParallelEndService.Prepared prepared, ChunkPos pos) {
        if (record.getInt("Schema") != 1 || !record.hasUUID("Universe") || !record.getUUID("Universe").equals(prepared.universeId())
                || !record.contains("Chunk", Tag.TAG_LONG) || record.getLong("Chunk") != pos.toLong()
                || !record.contains("Objects", Tag.TAG_LIST) || !record.contains("Empty", Tag.TAG_BYTE)
                || record.getList("Objects", Tag.TAG_COMPOUND).size() > MAX_MARKERS)
            throw new IllegalArgumentException("Invalid frozen city entity record");
    }
}
