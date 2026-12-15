package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeScan;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeTerrain;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.Heightmap;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/** Native section/palette geometry, without world loading; the Forge probe tests publication. */
public final class ParallelDerelictTerrainTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion(); Bootstrap.bootStrap();
        LevelChunk chunk=fixture();
        int mushrooms=0,trees=0,roofs=0,patches=0;
        for(int seed=0;seed<64;seed++) {
            UUID id=new UUID(0xBAD3L,seed);
            var plan=ParallelThemeTerrain.plan(scan(chunk),entry(id));
            assert plan.blocks().size()<=ParallelThemeTerrain.MAX_THEME_CHANGES;
            for(var change:plan.blocks()) {
                assert change.pos().getX()>=0&&change.pos().getX()<16&&change.pos().getZ()>=0&&change.pos().getZ()<16;
                if(change.state().is(Blocks.MUSHROOM_STEM))mushrooms++;
                if(change.state().is(Blocks.OAK_LOG))trees++;
                if(change.pos().getY()==69&&(change.state().is(Blocks.MUSHROOM_STEM)||change.state().is(Blocks.OAK_LOG)))roofs++;
                if(change.state().is(Blocks.MOSS_BLOCK))patches++;
            }
            assert chunk.getBlockState(new BlockPos(4,69,4)).is(Blocks.STONE_BRICKS):"Planning must leave the source untouched";
        }
        assert mushrooms>0:"Derelict invasion must create mature giant mushrooms";
        assert trees>0:"Derelict invasion must create mature azalea trees";
        assert roofs>0:"Mature trunks must break through an ordinary building roof";
        assert patches>64:"Invasion must form patches, not isolated small plants";
        naturalBoulder();
        System.out.println("PASS derelict invasion: mature mushrooms/azaleas, roof penetration, clustered moss, natural boulders excluded, source immutability and local bounds");
    }
    private static void naturalBoulder() throws Exception {
        LevelChunk chunk=fixture();
        for(int z=0;z<16;z++)for(int x=0;x<16;x++) {
            set(chunk,x,65,z,Blocks.AIR.defaultBlockState());
            set(chunk,x,69,z,Blocks.AIR.defaultBlockState());
        }
        for(int z=3;z<=5;z++)for(int x=3;x<=5;x++)
            set(chunk,x,65,z,Blocks.MOSSY_COBBLESTONE.defaultBlockState());
        Heightmap.primeHeightmaps(chunk,EnumSet.allOf(Heightmap.Types.class));
        for(int seed=0;seed<64;seed++)assert ParallelThemeTerrain.plan(scan(chunk),entry(new UUID(0xBAD3L,seed))).blocks().isEmpty()
            :"Natural mossy-cobble boulders must not trigger building invasion";
        assert !scan(chunk).invasionReplaceable(4,65,4):"Natural boulders are not replaceable building blocks";
        set(chunk,4,66,4,Blocks.OAK_PLANKS.defaultBlockState());
        assert scan(chunk).invasionReplaceable(4,65,4):"Cobblestone adjoining a manufactured block remains recognized as built";
    }
    public static UniverseCatalog.Entry entry(UUID id) {
        return new UniverseCatalog.Entry(id,"DERELICT-TEST",id,UniverseCatalog.Kind.MIRROR,1,
            UniverseCatalog.Theme.DERELICT,UniverseCatalog.State.READY,false,false,0);
    }
    public static ParallelThemeScan scan(LevelChunk chunk) {
        var scan=new ParallelThemeScan(chunk,UniverseCatalog.Theme.DERELICT);
        for(int y=60;y<=80;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++) {
            var state=chunk.getBlockState(new BlockPos(x,y,z));
            if(!state.isAir())scan.accept(x,y,z,state,ParallelChunkRules.buildingMaterial(state));
        }
        return scan;
    }
    private static LevelChunk fixture() throws Exception {
        var f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);
        var unsafe=(sun.misc.Unsafe)f.get(null);
        var chunk=(LevelChunk)unsafe.allocateInstance(LevelChunk.class);
        var sections=new LevelChunkSection[8];
        for(int i=0;i<sections.length;i++)sections[i]=new LevelChunkSection(
            new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY,Blocks.AIR.defaultBlockState(),PalettedContainer.Strategy.SECTION_STATES),null);
        field(LevelChunk.class,chunk,"level",unsafe.allocateInstance(ServerLevel.class));
        field(ChunkAccess.class,chunk,"sections",sections);
        field(ChunkAccess.class,chunk,"levelHeightAccessor",LevelHeightAccessor.create(0,128));
        field(ChunkAccess.class,chunk,"chunkPos",new ChunkPos(0,0));
        field(ChunkAccess.class,chunk,"heightmaps",new EnumMap<>(Heightmap.Types.class));
        for(int y=60;y<=64;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++)set(chunk,x,y,z,Blocks.STONE.defaultBlockState());
        for(int z=0;z<16;z++)for(int x=0;x<16;x++) {
            set(chunk,x,65,z,Blocks.OAK_PLANKS.defaultBlockState());
            set(chunk,x,69,z,Blocks.STONE_BRICKS.defaultBlockState());
        }
        Heightmap.primeHeightmaps(chunk,EnumSet.allOf(Heightmap.Types.class));
        return chunk;
    }
    private static void set(LevelChunk chunk,int x,int y,int z,BlockState state) {
        chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x&15,y&15,z&15,state);
    }
    private static void field(Class<?> owner,Object target,String name,Object value) throws Exception {
        var field=owner.getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
}
