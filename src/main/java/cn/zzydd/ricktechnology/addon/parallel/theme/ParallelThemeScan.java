package cn.zzydd.ricktechnology.addon.parallel.theme;

import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

/** Facts from the caller's single section scan. All lookups stay inside this unpublished chunk.
 * PRISTINE never creates this object, candidate lists, or masks. No world or neighbor lookup. */
public final class ParallelThemeScan {
    private final LevelChunk chunk;
    private final BitSet buildings=new BitSet(),manufactured=new BitSet();
    private final BitSet logs,leaves;
    private final List<BlockPos> candidates=new ArrayList<>();
    private final int[] ground=new int[256];
    private final int[] invasionGround;

    public ParallelThemeScan(LevelChunk chunk,UniverseCatalog.Theme theme){
        this.chunk=chunk;
        logs=theme==UniverseCatalog.Theme.WAR?new BitSet():null;
        leaves=logs==null?null:new BitSet();
        Arrays.fill(ground,Integer.MIN_VALUE);
        invasionGround=theme==UniverseCatalog.Theme.DERELICT?new int[256]:null;
        if(invasionGround!=null)Arrays.fill(invasionGround,Integer.MIN_VALUE);
    }
    public LevelChunk chunk(){return chunk;}
    public List<BlockPos> buildings(){return candidates;}
    public BitSet logs(){return logs;}
    public BitSet leaves(){return leaves;}
    public boolean acceptsVegetation(BlockState state){return logs!=null&&(state.is(BlockTags.LOGS)||state.is(BlockTags.LEAVES))&&vanilla(state);}
    public void accept(int x,int y,int z,BlockState state,boolean building){
        int index=index(x,y,z);
        if(building){
            buildings.set(index);candidates.add(position(index));
            if(!state.is(Blocks.COBBLESTONE)&&!state.is(Blocks.MOSSY_COBBLESTONE))manufactured.set(index);
        }
        if(logs!=null&&(state.is(BlockTags.LOGS)||state.is(BlockTags.LEAVES))&&vanilla(state)){
            if(state.is(BlockTags.LOGS))logs.set(index);
            if(state.is(BlockTags.LEAVES))leaves.set(index);
        }
    }
    public int index(int x,int y,int z){return ((y-chunk.getMinBuildHeight())<<8)|((z&15)<<4)|(x&15);}
    public int index(BlockPos pos){return index(pos.getX(),pos.getY(),pos.getZ());}
    public BlockPos position(int index){return new BlockPos(chunk.getPos().getMinBlockX()+(index&15),
        chunk.getMinBuildHeight()+(index>>8),chunk.getPos().getMinBlockZ()+((index>>4)&15));}
    public boolean contains(int x,int y,int z){return (x>>4)==chunk.getPos().x&&(z>>4)==chunk.getPos().z
        &&y>=chunk.getMinBuildHeight()&&y<chunk.getMaxBuildHeight();}
    public BlockState state(int x,int y,int z){return contains(x,y,z)?chunk.getBlockState(new BlockPos(x,y,z)):null;}
    public boolean manufactured(int x,int y,int z){return contains(x,y,z)&&manufactured.get(index(x,y,z));}
    public boolean building(int x,int y,int z){return contains(x,y,z)&&buildings.get(index(x,y,z));}
    /** Cobblestone also forms natural boulders; only adjoining manufactured blocks identify it as built. */
    public boolean confirmedBuilding(BlockPos pos){
        return building(pos.getX(),pos.getY(),pos.getZ())
            &&(manufactured(pos.getX(),pos.getY(),pos.getZ())||nearManufactured(pos));
    }
    public boolean nearManufactured(BlockPos pos){
        int x=pos.getX(),y=pos.getY(),z=pos.getZ();
        return manufactured(x-1,y,z)||manufactured(x+1,y,z)||manufactured(x,y-1,z)
            ||manufactured(x,y+1,z)||manufactured(x,y,z-1)||manufactured(x,y,z+1);
    }
    /** Heightmap + at most 32 local reads per column, cached only for this initialization.
     * Roofs, water, unknown blocks and machines terminate the search instead of excavating below. */
    public int ground(int x,int z){
        if((x>>4)!=chunk.getPos().x||(z>>4)!=chunk.getPos().z)return Integer.MIN_VALUE;
        int column=((z&15)<<4)|(x&15);
        if(ground[column]!=Integer.MIN_VALUE)return ground[column];
        int top=Math.min(chunk.getMaxBuildHeight()-2,chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x&15,z&15));
        int minimum=Math.max(chunk.getMinBuildHeight()+5,top-32);
        for(int y=top;y>=minimum;y--){
            BlockState state=state(x,y,z);
            if(naturalGround(state))return ground[column]=y;
            if(!soft(state)&&!(vanilla(state)&&(state.is(BlockTags.LOGS)||state.is(BlockTags.LEAVES))))break;
        }
        return ground[column]=Integer.MAX_VALUE;
    }
    public boolean solidGround(int x,int y,int z,int depth){
        for(int dy=0;dy<depth;dy++)if(!naturalGround(state(x,y-dy,z)))return false;
        return soft(state(x,y+1,z));
    }
    /** Derelict roots may cross a known floor/roof, unlike war excavations. The same local
     * 32-block bound applies; a machine, fluid or unknown solid ends the search. */
    public int invasionGround(int x,int z){
        if(invasionGround==null||(x>>4)!=chunk.getPos().x||(z>>4)!=chunk.getPos().z)return Integer.MAX_VALUE;
        int column=((z&15)<<4)|(x&15);
        if(invasionGround[column]!=Integer.MIN_VALUE)return invasionGround[column];
        int top=Math.min(chunk.getMaxBuildHeight()-2,chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x&15,z&15));
        int minimum=Math.max(chunk.getMinBuildHeight()+5,top-32);
        for(int y=top;y>=minimum;y--){
            BlockState state=state(x,y,z);
            if(naturalGround(state))return invasionGround[column]=y;
            if(!invasionReplaceable(x,y,z))break;
        }
        return invasionGround[column]=Integer.MAX_VALUE;
    }
    public boolean invasionReplaceable(int x,int y,int z){
        BlockState state=state(x,y,z);
        return vanilla(state)&&state.getFluidState().isEmpty()
            &&(soft(state)||confirmedBuilding(new BlockPos(x,y,z))||state.is(Blocks.COBWEB)
                ||state.is(BlockTags.LOGS)||state.is(BlockTags.LEAVES));
    }
    public static boolean vanilla(BlockState state){return state!=null&&!state.hasBlockEntity()
        &&BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("minecraft");}
    public static boolean soft(BlockState state){return vanilla(state)&&state.getFluidState().isEmpty()
        &&(state.isAir()||state.is(Blocks.GRASS)||state.is(Blocks.TALL_GRASS)||state.is(Blocks.FERN)
            ||state.is(Blocks.LARGE_FERN)||state.is(Blocks.DEAD_BUSH)||state.is(Blocks.SNOW)
            ||state.is(Blocks.VINE)||state.is(Blocks.MOSS_CARPET)||state.is(Blocks.BROWN_MUSHROOM)||state.is(Blocks.RED_MUSHROOM));}
    public static boolean naturalGround(BlockState state){return vanilla(state)&&state.getFluidState().isEmpty()
        &&(state.is(BlockTags.DIRT)||state.is(BlockTags.SAND)||state.is(Blocks.GRAVEL)||state.is(Blocks.STONE)
            ||state.is(Blocks.ANDESITE)||state.is(Blocks.DIORITE)||state.is(Blocks.GRANITE)
            ||state.is(Blocks.DEEPSLATE)||state.is(Blocks.TUFF)||state.is(Blocks.SNOW_BLOCK));}
}
