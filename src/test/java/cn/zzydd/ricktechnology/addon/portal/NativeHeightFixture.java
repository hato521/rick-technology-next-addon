package cn.zzydd.ricktechnology.addon.portal;

import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.material.Fluids;
import java.util.List;
import java.util.Map;

/** The tested read path is the actual 1.20.1 LevelChunk -> section -> palette code.
 * Unsafe supplies only the otherwise server-owned Level/Chunk fields. There is no FML server,
 * I/O, chunk generation, ticket processing or game tick simulation in this fixture.
 */
final class NativeHeightFixture {
    private static final sun.misc.Unsafe UNSAFE=unsafe();
    final LevelChunk chunk;
    private static final class World extends ServerLevel {
        int minimum, height;
        Source source;
        private World(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public int getMinBuildHeight(){return minimum;}
        @Override public int getHeight(){return height;}
        @Override public ServerChunkCache getChunkSource(){return source;}
    }

    private static final class Source extends ServerChunkCache {
        LevelChunk chunk;
        int probes;
        private Source(){super(null,null,null,null,null,null,0,0,false,null,null,null);}
        @Override public LevelChunk getChunkNow(int x,int z){
            probes++;
            return x==0 && z==0 ? chunk : null;
        }
        @Override public ChunkAccess getChunk(int x,int z,ChunkStatus status,boolean create){
            throw new AssertionError("Synchronous terrain load");
        }
    }

    private final World level;
    HeightTerrain view(){return new HeightTerrain(level);}
    int probes(){return level.source.probes;}
    private NativeHeightFixture(int minimum,int height,BlockState fill)throws Exception {
        level=(World)UNSAFE.allocateInstance(World.class);
        level.minimum=minimum;
        level.height=height;
        level.source=(Source)UNSAFE.allocateInstance(Source.class);
        chunk=(LevelChunk)UNSAFE.allocateInstance(LevelChunk.class);
        level.source.chunk=chunk;
        var sections=new LevelChunkSection[height/16];
        for(int i=0;i<sections.length;i++)sections[i]=new LevelChunkSection(
            new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY,fill,PalettedContainer.Strategy.SECTION_STATES),null);
        field(LevelChunk.class,chunk,"level",level);
        field(ChunkAccess.class,chunk,"sections",sections);
        field(ChunkAccess.class,chunk,"levelHeightAccessor",LevelHeightAccessor.create(minimum,height));
    }
    static void bootstrap() {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        // Bootstrap alone does not perform a server data-pack tag reload. Bind the two vanilla
        // fluid tags explicitly, including flowing lava, so exclusion is genuinely exercised.
        BuiltInRegistries.FLUID.bindTags(Map.of(
            FluidTags.LAVA,List.of(BuiltInRegistries.FLUID.wrapAsHolder(Fluids.LAVA),BuiltInRegistries.FLUID.wrapAsHolder(Fluids.FLOWING_LAVA)),
            FluidTags.WATER,List.of(BuiltInRegistries.FLUID.wrapAsHolder(Fluids.WATER),BuiltInRegistries.FLUID.wrapAsHolder(Fluids.FLOWING_WATER))));
    }
    static NativeHeightFixture of(int minimum,int height,BlockState fill)throws Exception {
        if((minimum&15)!=0||height<=0||(height&15)!=0)throw new IllegalArgumentException();
        return new NativeHeightFixture(minimum,height,fill);
    }
    void set(int x,int y,int z,BlockState state) {
        chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x&15,y&15,z&15,state);
    }
    void debug(boolean value)throws Exception {field(Level.class,level,"isDebug",value);}
    private static void field(Class<?> owner,Object target,String name,Object value)throws Exception {
        var field=owner.getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
    private static sun.misc.Unsafe unsafe() {
        try {var f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);return (sun.misc.Unsafe)f.get(null);}
        catch(ReflectiveOperationException e){throw new ExceptionInInitializerError(e);}
    }

}
