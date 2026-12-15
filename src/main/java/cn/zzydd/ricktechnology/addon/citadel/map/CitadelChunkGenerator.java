package cn.zzydd.ricktechnology.addon.citadel.map;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.StructureSet;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Stream;

final class CitadelChunkGenerator extends ChunkGenerator {
    static final Codec<CitadelChunkGenerator> CODEC = Biome.CODEC.fieldOf("biome")
        .xmap(CitadelChunkGenerator::new, generator -> generator.biome).codec();

    private final Holder<Biome> biome;

    CitadelChunkGenerator(Holder<Biome> biome) {
        super(new FixedBiomeSource(biome));
        this.biome = biome;
    }

    @Override
    protected Codec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structures, RandomState random, long seed) {
        return ChunkGeneratorStructureState.createForFlat(random, seed, getBiomeSource(), Stream.empty());
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor executor, Blender blender, RandomState random,
                                                        StructureManager structures, ChunkAccess chunk) {
        ChunkPos pos = chunk.getPos();
        CitadelBlueprint.Template template = CitadelBlueprint.bundled().chunk(pos.x, pos.z);
        if (template == null) return CompletableFuture.completedFuture(chunk);
        return CompletableFuture.supplyAsync(() -> {
            template.placeIn(chunk);
            Heightmap.primeHeightmaps(chunk, ChunkStatus.NOISE.heightmapsAfter());
            return chunk;
        }, executor);
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor height, RandomState random) {
        CitadelBlueprint.Template template = CitadelBlueprint.bundled().chunk(x >> 4, z >> 4);
        if (template == null) return height.getMinBuildHeight();
        int usableTop = Math.min(getMinY() + getGenDepth(), height.getMaxBuildHeight());
        int usableBottom = Math.max(getMinY(), height.getMinBuildHeight());
        for (int y = usableTop - 1; y >= usableBottom; y--) {
            if (type.isOpaque().test(template.state(x, y, z))) return y + 1;
        }
        return height.getMinBuildHeight();
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor height, RandomState random) {
        CitadelBlueprint.Template template = CitadelBlueprint.bundled().chunk(x >> 4, z >> 4);
        BlockState[] states = new BlockState[height.getHeight()];
        for (int index = 0; index < states.length; index++) {
            int y = height.getMinBuildHeight() + index;
            states[index] = template != null && CitadelBlueprint.inHeight(y) ? template.state(x, y, z) : Blocks.AIR.defaultBlockState();
        }
        return new NoiseColumn(height.getMinBuildHeight(), states);
    }

    @Override public int getGenDepth() { return CitadelBlueprint.HEIGHT; }
    @Override public int getMinY() { return CitadelBlueprint.MIN_Y; }
    @Override public int getSeaLevel() { return getMinY(); }
    @Override public int getSpawnHeight(LevelHeightAccessor height) { return CitadelMap.RETURN_BLOCK.getY(); }
    @Override public void applyCarvers(WorldGenRegion region, long seed, RandomState random, BiomeManager biomes,
                                      StructureManager structures, ChunkAccess chunk, GenerationStep.Carving carving) {}
    @Override public void buildSurface(WorldGenRegion region, StructureManager structures, RandomState random, ChunkAccess chunk) {}
    @Override public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {}
    @Override public void spawnOriginalMobs(WorldGenRegion region) {}
    @Override public void addDebugScreenInfo(List<String> text, RandomState random, BlockPos pos) {}
}
