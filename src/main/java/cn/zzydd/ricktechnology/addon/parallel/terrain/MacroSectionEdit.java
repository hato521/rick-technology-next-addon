package cn.zzydd.ricktechnology.addon.parallel.terrain;

import java.util.BitSet;
import java.util.EnumMap;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.ScheduledTick;

/** Section-local destructive writes, with metadata repair separated from geometry.
 * No Level.setBlock, removal callbacks, inventory clearContent, neighbour notifications or drops.
 * This class owns only an unpublished target. It never obtains a neighbouring/source chunk.
 * Linked: MacroTerrainTask; ParallelMacroLightMixin batches the final light-engine invalidations. */
public final class MacroSectionEdit {
    private final LevelChunk chunk;
    private final ServerLevel level;
    private final int minY;
    private final BitSet changed = new BitSet(), columns = new BitSet(256), poi = new BitSet();
    private final EnumMap<Heightmap.Types, SimpleBitStorage> heights = new EnumMap<>(Heightmap.Types.class);
    private final int[] highestChange = new int[256];
    private int destroyedEntities, waterSeeds;

    public MacroSectionEdit(LevelChunk chunk) {
        this.chunk = chunk;
        level = chunk.getLevel() instanceof ServerLevel server ? server : null;
        minY = chunk.getMinBuildHeight();
        java.util.Arrays.fill(highestChange, minY - 1);
        int bits = Mth.ceillog2(chunk.getHeight() + 1);
        for (var height : chunk.getHeightmaps())
            heights.put(height.getKey(), new SimpleBitStorage(bits, 256, height.getValue().getRawData().clone()));
    }
    public int changedBlocks() { return changed.cardinality(); }
    public int destroyedEntities() { return destroyedEntities; }
    public int waterSeeds() { return waterSeeds; }
    public BitSet changedPositions() { return (BitSet)changed.clone(); }

    /** Section palette must be acquired by the caller for the current contiguous batch. */
    public void set(int x, int y, int z, BlockState before, BlockState after) {
        if (before == after) return;
        BlockPos pos = new BlockPos(chunk.getPos().getMinBlockX() + x, y, chunk.getPos().getMinBlockZ() + z);
        if (before.getBlock() != after.getBlock()) destroyBlockEntity(pos);
        else {
            BlockEntity entity = chunk.getBlockEntities().get(pos);
            if (entity != null) entity.setBlockState(after);
        }
        if (PoiTypes.hasPoi(before) && !PoiTypes.forState(before).equals(PoiTypes.forState(after)))
            poi.set(index(x, y, z));
        chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x, y & 15, z, after, false);
        int column = z * 16 + x;
        columns.set(column); changed.set(index(x, y, z));
        highestChange[column] = Math.max(highestChange[column], y);
    }

    private void destroyBlockEntity(BlockPos pos) {
        // removeBlockEntity alone does not erase the live map on an unpublished (!isInLevel)
        // LevelChunk. Do not promote pending NBT just to destroy it: mod onLoad is not safe here.
        if (chunk.getBlockEntityNbt(pos) != null) {
            if (!(chunk instanceof MacroChunkAccess access))
                throw new IllegalStateException("ParallelMacroChunkMixin is required for pending machine destruction");
            access.rtaddon$discardPendingBlockEntity(pos);
            destroyedEntities++;
        }
        BlockEntity live = chunk.getBlockEntities().get(pos);
        chunk.removeBlockEntity(pos);
        chunk.getBlockEntities().remove(pos);
        if (live != null) { live.setRemoved(); destroyedEntities++; }
        // Forge BlockEntity.setRemoved invalidates its capabilities. No item-producing method
        // is called. Pending machine data is consumed/deleted even when native loading fails.
    }

    /** Rebuild each affected column ONCE. Called in 16-column slices, not per edited block. */
    public void repairColumn(int column) {
        if (!columns.get(column)) return;
        int x = column & 15, z = column >>> 4;
        var unresolved = java.util.EnumSet.noneOf(Heightmap.Types.class);
        unresolved.addAll(heights.keySet());
        for (var type : unresolved) heights.get(type).set(column, 0);
        for (int y = chunk.getMaxBuildHeight() - 1; y >= minY && !unresolved.isEmpty(); y--) {
            BlockState state = chunk.getSection(chunk.getSectionIndex(y)).getBlockState(x, y & 15, z);
            var iterator = unresolved.iterator();
            while (iterator.hasNext()) {
                var type = iterator.next();
                if (type.isOpaque().test(state)) {
                    heights.get(type).set(column, y + 1 - minY); iterator.remove();
                }
            }
        }
        var sky = chunk.getSkyLightSources();
        int old = sky.getLowestSourceY(x, z);
        // Deletions may lower the old top edge; additions may create a higher edge.
        if (old > minY && old <= chunk.getMaxBuildHeight()) sky.update(chunk, x, old - 1, z);
        sky.update(chunk, x, highestChange[column], z);
    }

    public void installHeights() {
        heights.forEach((type, data) -> chunk.setHeightmap(type, data.getRaw()));
    }

    /** Existing schedules are unpacked once, then filtered once per chunk, never once per block.
     * Cost is proportional to this chunk's own schedule count and is reported by metadataWork().
     * No LevelTicks.clearArea (which can affect other owners/in-flight global ticks) is used. */
    public int metadataWork() {
        return chunk.getBlockTicks().count() + chunk.getFluidTicks().count() + poi.cardinality();
    }
    public void cleanSchedulesAndPoi(long gameTime) {
        chunk.unpackTicks(gameTime);
        if (chunk.getBlockTicks() instanceof LevelChunkTicks<Block> ticks)
            ticks.removeIf(tick -> changed(tick.pos()) && tick.type() != chunk.getBlockState(tick.pos()).getBlock());
        if (chunk.getFluidTicks() instanceof LevelChunkTicks<Fluid> ticks)
            ticks.removeIf(tick -> changed(tick.pos()) && tick.type() != chunk.getFluidState(tick.pos()).getType());
        if (level != null) for (int bit = poi.nextSetBit(0); bit >= 0; bit = poi.nextSetBit(bit + 1))
            level.getPoiManager().remove(position(bit));
    }
    public void seedWater(int x, int y, int z, long gameTime) {
        if (waterSeeds >= 80 || y < minY || y >= chunk.getMaxBuildHeight()) return;
        var pos = new BlockPos(chunk.getPos().getMinBlockX() + x, y, chunk.getPos().getMinBlockZ() + z);
        var fluid = chunk.getFluidState(pos);
        if (!fluid.isEmpty()) {
            chunk.getFluidTicks().schedule(new ScheduledTick<>(fluid.getType(), pos, gameTime + 5 + waterSeeds, waterSeeds));
            waterSeeds++;
        }
    }
    public CompletableFuture<Void> finishLighting() { return finishLighting(new BitSet()); }
    public CompletableFuture<Void> finishLighting(BitSet earlierChanges) {
        BitSet snapshot = (BitSet)changed.clone();
        snapshot.or(earlierChanges);
        if (snapshot.isEmpty()) return CompletableFuture.completedFuture(null);
        if (level == null) throw new IllegalStateException("Native lighting requires a ServerLevel");
        var light = level.getChunkSource().getLightEngine();
        if (!(light instanceof MacroSectionLight batch))
            throw new IllegalStateException("ParallelMacroLightMixin is required before macro publication");
        chunk.setLightCorrect(false); chunk.setUnsaved(true);
        for (int section = 0; section < chunk.getSectionsCount(); section++) {
            if (snapshot.nextSetBit(section * 4096) < 0 || snapshot.nextSetBit(section * 4096) >= (section + 1) * 4096) continue;
            light.updateSectionStatus(SectionPos.of(chunk.getPos(), chunk.getSectionYFromSectionIndex(section)),
                chunk.getSection(section).hasOnlyAir());
        }
        // initializeLight's POST_UPDATE is an ordering barrier for section status and saved data.
        // The returned completion does NOT release native light tickets owned by another stage.
        return light.initializeLight(chunk, true)
            .thenCompose(ignored -> batch.rtaddon$macroLight(chunk.getPos(), minY, snapshot));
    }
    public void markLightCorrect() { if (!changed.isEmpty()) chunk.setLightCorrect(true); }
    private boolean changed(BlockPos pos) {
        return pos.getX() >> 4 == chunk.getPos().x && pos.getZ() >> 4 == chunk.getPos().z
            && pos.getY() >= minY && pos.getY() < chunk.getMaxBuildHeight()
            && changed.get(index(pos.getX() & 15, pos.getY(), pos.getZ() & 15));
    }
    private int index(int x, int y, int z) { return (y - minY) * 256 + z * 16 + x; }
    private BlockPos position(int index) {
        return new BlockPos(chunk.getPos().getMinBlockX() + (index & 15), minY + (index >>> 8),
            chunk.getPos().getMinBlockZ() + ((index >>> 4) & 15));
    }
}
