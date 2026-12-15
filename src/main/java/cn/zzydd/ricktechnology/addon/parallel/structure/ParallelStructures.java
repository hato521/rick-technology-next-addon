package cn.zzydd.ricktechnology.addon.parallel.structure;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.api.HuntWorlds;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import cn.zzydd.ricktechnology.addon.parallel.nether.NetherRuinPlanner;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.*;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;
import com.mojang.serialization.Codec;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

/** ParallelChunkRules records only accepted, committed pieces in vanilla chunk structure data.
 * No StructureSet is installed in the source world: the mirror publication barrier still owns
 * block generation. ParallelLocate consumes these real starts, never an unverified candidate. */
public final class ParallelStructures {
    private static final DeferredRegister<StructureType<?>> TYPES=DeferredRegister.create(Registries.STRUCTURE_TYPE,RickTechnologyAddon.ID);
    private static final DeferredRegister<StructurePieceType> PIECES=DeferredRegister.create(Registries.STRUCTURE_PIECE,RickTechnologyAddon.ID);
    private static final RegistryObject<StructureType<Ruin>> TYPE=TYPES.register("parallel_ruin",()->()->Ruin.CODEC);
    private static final RegistryObject<StructurePieceType> PIECE=PIECES.register("parallel_ruin",()->Marker::new);
    private ParallelStructures(){}
    public static void register(IEventBus bus){
        TYPES.register(bus);PIECES.register(bus);
        cn.zzydd.ricktechnology.addon.parallel.nether.RuinEnchantmentBooks.register(bus);
    }
    public record Site(ParallelStructureKind kind,BlockPos locator,BoundingBox bounds){}
    public static Optional<HuntWorlds.Ruin> findRuin(ServerLevel level, BlockPos pos, int distance, java.util.Set<String> kinds) {
        UUID world = WorldMountAdapter.mountedId(level);
        if (world == null || UniverseDimension.of(level) != UniverseDimension.OVERWORLD
                || !level.getServer().isSameThread() || distance < 0 || distance > 32) return Optional.empty();
        var candidates = java.util.Arrays.stream(ParallelStructureKind.values())
                .filter(kind -> kinds.contains(kind.id().getPath())).toList();
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        HuntWorlds.Ruin nearest = null;
        double best = (double) distance * distance;
        for (int x = (pos.getX() - distance) >> 4; x <= (pos.getX() + distance) >> 4; x++) {
            for (int z = (pos.getZ() - distance) >> 4; z <= (pos.getZ() + distance) >> 4; z++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                for (var kind : candidates) {
                    StructureStart start = chunk.getStartForStructure(registry.get(kind.id()));
                    if (start == null || !start.isValid() || start.getPieces().isEmpty()
                            || !(start.getPieces().get(0) instanceof Marker marker)) continue;
                    BlockPos anchor = marker.getLocatorPosition();
                    double score = anchor.distSqr(pos);
                    if (!marker.getBoundingBox().isInside(pos) && score > best) continue;
                    if (marker.getBoundingBox().isInside(pos)) score = 0;
                    if (score > best) continue;
                    best = score;
                    String type = kind.id().getPath();
                    UUID key = UUID.nameUUIDFromBytes((world + "/" + type + "/" + anchor.asLong()).getBytes(StandardCharsets.UTF_8));
                    nearest = new HuntWorlds.Ruin(type, anchor, key);
                }
            }
        }
        return Optional.ofNullable(nearest);
    }
    public static void commit(LevelChunk chunk,List<Site> sites){
        if(sites.isEmpty())return;
        var registry=chunk.getLevel().registryAccess().registryOrThrow(Registries.STRUCTURE);
        for(var site:sites){
            Structure structure=registry.getOrThrow(ResourceKey.create(Registries.STRUCTURE,site.kind().id()));
            var start=new StructureStart(structure,chunk.getPos(),0,new PiecesContainer(List.of(new Marker(site))));
            chunk.setStartForStructure(structure,start);
            chunk.addReferenceForStructure(structure,chunk.getPos().toLong());
        }
    }
    /** The accepted footprint was surveyed in full before any slice was published.
     * Exactly the anchor owns the native start; intersecting chunks hold only native
     * references to that anchor, never duplicate starts or substitute locator guesses. */
    public static void commitNether(LevelChunk chunk,NetherRuinPlanner.Site site,int floorY){
        if(!site.intersects(chunk.getPos()))throw new IllegalArgumentException("Nether start outside footprint");
        var registry=chunk.getLevel().registryAccess().registryOrThrow(Registries.STRUCTURE);
        Structure structure=registry.getOrThrow(ResourceKey.create(Registries.STRUCTURE,site.kind().id()));
        var anchor=site.anchor();
        if(chunk.getPos().equals(anchor)){
            var existing=chunk.getStartForStructure(structure);
            if(existing==null||!existing.isValid()){
                var marker=new Marker(new BlockPos(site.x()+4,floorY+1,site.z()+4),site.bounds(floorY));
                chunk.setStartForStructure(structure,new StructureStart(structure,anchor,0,new PiecesContainer(List.of(marker))));
            }
        }
        chunk.addReferenceForStructure(structure,anchor.toLong());
    }
    public static final class Ruin extends Structure {
        public static final Codec<Ruin> CODEC=simpleCodec(Ruin::new);
        public Ruin(StructureSettings settings){super(settings);}
        @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext context){return Optional.empty();}
        @Override public StructureType<?> type(){return TYPE.get();}
    }
    /** The existing planner already wrote every block. This serializable native piece records
     * its real bounds/locator and must never run a second placement pass on a player's repair. */
    public static final class Marker extends StructurePiece {
        private final BlockPos locator;
        Marker(Site site){this(site.locator(),site.bounds());}
        Marker(BlockPos locator,BoundingBox bounds){super(PIECE.get(),0,bounds);this.locator=locator.immutable();}
        Marker(StructurePieceSerializationContext context,CompoundTag tag){super(PIECE.get(),tag);locator=BlockPos.of(tag.getLong("RuinLocator"));}
        @Override public BlockPos getLocatorPosition(){return locator;}
        @Override protected void addAdditionalSaveData(StructurePieceSerializationContext context,CompoundTag tag){tag.putLong("RuinLocator",locator.asLong());}
        @Override public void postProcess(WorldGenLevel level,StructureManager manager,ChunkGenerator generator,RandomSource random,
                BoundingBox box,ChunkPos chunk,BlockPos origin){}
    }
}
