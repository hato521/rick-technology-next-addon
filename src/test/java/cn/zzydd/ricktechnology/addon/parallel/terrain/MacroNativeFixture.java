package cn.zzydd.ricktechnology.addon.parallel.terrain;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;
import net.minecraft.world.ticks.LevelChunkTicks;

/** Actual 1.20.1 palette, heightmap, BE and tick-container implementations; no FML server.
 * Unsafe fills only server-owned plumbing. World terrain reads/loading fail loudly.
 * POI is a recording boundary, and native threaded lighting/Forge capabilities are NOT simulated. */
final class MacroNativeFixture {
    private static final sun.misc.Unsafe UNSAFE = unsafe();
    final Chunk chunk;
    final World world;
    final Poi poi;
    MacroNativeFixture(ChunkPos position) throws Exception {
        world = (World)UNSAFE.allocateInstance(World.class);
        world.server = (MinecraftServer)UNSAFE.allocateInstance(DedicatedServer.class);
        field(MinecraftServer.class, world.server, "serverThread", Thread.currentThread());
        poi = (Poi)UNSAFE.allocateInstance(Poi.class); poi.removed = new HashSet<>(); world.poi = poi;
        chunk = (Chunk)UNSAFE.allocateInstance(Chunk.class);
        var accessor = LevelHeightAccessor.create(-64, 384);
        var sections = new LevelChunkSection[24];
        for (int i = 0; i < sections.length; i++) sections[i] = new LevelChunkSection(
            new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(),
                PalettedContainer.Strategy.SECTION_STATES), null);
        field(LevelChunk.class, chunk, "level", world);
        field(LevelChunk.class, chunk, "blockTicks", new LevelChunkTicks<Block>());
        field(LevelChunk.class, chunk, "fluidTicks", new LevelChunkTicks<net.minecraft.world.level.material.Fluid>());
        field(LevelChunk.class, chunk, "tickersInLevel", new HashMap<>());
        field(ChunkAccess.class, chunk, "sections", sections);
        field(ChunkAccess.class, chunk, "levelHeightAccessor", accessor);
        field(ChunkAccess.class, chunk, "chunkPos", position);
        field(ChunkAccess.class, chunk, "heightmaps", new EnumMap<>(Heightmap.Types.class));
        field(ChunkAccess.class, chunk, "blockEntities", new HashMap<>());
        field(ChunkAccess.class, chunk, "pendingBlockEntities", new HashMap<>());
        field(ChunkAccess.class, chunk, "skyLightSources", new ChunkSkyLightSources(accessor));
        for (int y = -64; y <= 64; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            set(x, y, z, (y < -59 ? Blocks.BEDROCK : Blocks.STONE).defaultBlockState());
        refresh();
    }
    void identity(cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog.Entry entry) {
        world.key = ResourceKey.create(Registries.DIMENSION, entry.dimension());
    }
    void set(int x, int y, int z, BlockState state) {
        chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x & 15, y & 15, z & 15, state);
    }
    BlockState get(int x, int y, int z) { return chunk.getSection(chunk.getSectionIndex(y)).getBlockState(x & 15, y & 15, z & 15); }
    void refresh() { Heightmap.primeHeightmaps(chunk, EnumSet.allOf(Heightmap.Types.class)); chunk.initializeLightSources(); }
    void blockTicks(LevelChunkTicks<Block> ticks) throws Exception { field(LevelChunk.class, chunk, "blockTicks", ticks); }
    static void field(Class<?> owner, Object target, String name, Object value) throws Exception {
        var field = owner.getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    private static sun.misc.Unsafe unsafe() {
        try { var field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true); return (sun.misc.Unsafe)field.get(null); }
        catch (Exception failure) { throw new ExceptionInInitializerError(failure); }
    }
    static final class Chunk extends LevelChunk implements MacroChunkAccess {
        private Chunk() { super(null, new ChunkPos(0, 0)); }
        @Override public void rtaddon$discardPendingBlockEntity(BlockPos position) { pendingBlockEntities.remove(position); }
        void pending(BlockPos position, CompoundTag tag) { pendingBlockEntities.put(position, tag); }
    }
    static final class World extends ServerLevel {
        MinecraftServer server;
        Poi poi;
        ResourceKey<Level> key;
        private World() { super(null, null, null, null, null, null, null, false, 0, null, false, null); }
        @Override public MinecraftServer getServer() { return server; }
        @Override public long getGameTime() { return 1000; }
        @Override public ResourceKey<Level> dimension() { return key; }
        @Override public PoiManager getPoiManager() { return poi; }
        @Override public ServerChunkCache getChunkSource() { throw new AssertionError("No native lighting/loading in data-only fixture"); }
        @Override public BlockState getBlockState(BlockPos pos) { throw new AssertionError("No live-world terrain reads"); }
    }
    static final class Poi extends PoiManager {
        Set<BlockPos> removed;
        private Poi() { super(null, null, false, null, null); }
        @Override public void remove(BlockPos pos) { removed.add(pos.immutable()); }
    }
}
