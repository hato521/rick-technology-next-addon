package cn.zzydd.ricktechnology.addon.parallel.nether;

import cn.zzydd.ricktechnology.addon.config.MultiverseOptions;
import cn.zzydd.ricktechnology.addon.parallel.ParallelRuinLoot;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** Linked: NetherRuinSurvey (whole-site acceptance), NetherRuinBlueprint (pure slices),
 * ParallelNetherRuins (publication), ParallelStructureCandidates (bounded candidates).
 * No live level access, neighbor loading, random retries, or dependence on traversal order. */
public final class NetherRuinPlanner {
    public static final int ROOF_LIMIT=120,MIN_FLOOR=12,MAX_CHUNKS=49;
    private NetherRuinPlanner(){}
    public record Site(int regionX,int regionZ,long seed,NetherRuinKind kind,int x,int z,
                       int width,int depth,int height,int rotation,int scrapContainer,int foundationDepth) {
        public Site(int regionX,int regionZ,long seed,NetherRuinKind kind,int x,int z,
                    int width,int depth,int height,int rotation,int scrapContainer) {
            this(regionX,regionZ,seed,kind,x,z,width,depth,height,rotation,scrapContainer,4);
        }
        public Site {
            if(kind==null||width<16||width>96||depth<16||depth>96||height<8||height>64
                    ||rotation<0||rotation>3||scrapContainer< -1||scrapContainer>1||foundationDepth<4||foundationDepth>32)
                throw new IllegalArgumentException("Invalid Nether ruin site");
        }
        public int spanX(){return (rotation&1)==0?width:depth;}
        public int spanZ(){return (rotation&1)==0?depth:width;}
        public ChunkPos anchor(){return new ChunkPos(x>>4,z>>4);}
        public BlockPos position(int u,int y,int v) {
            return switch(rotation) {
                case 0->new BlockPos(x+u,y,z+v);
                case 1->new BlockPos(x+depth-1-v,y,z+u);
                case 2->new BlockPos(x+width-1-u,y,z+depth-1-v);
                default->new BlockPos(x+v,y,z+width-1-u);
            };
        }
        public int u(int worldX,int worldZ){return switch(rotation){
            case 0->worldX-x;case 1->worldZ-z;case 2->width-1-(worldX-x);default->width-1-(worldZ-z);};}
        public int v(int worldX,int worldZ){return switch(rotation){
            case 0->worldZ-z;case 1->depth-1-(worldX-x);case 2->depth-1-(worldZ-z);default->worldX-x;};}
        public boolean intersects(ChunkPos chunk){
            return chunk.getMinBlockX()<=x+spanX()-1&&chunk.getMaxBlockX()>=x
                &&chunk.getMinBlockZ()<=z+spanZ()-1&&chunk.getMaxBlockZ()>=z;
        }
        public List<ChunkPos> chunks(){
            var result=new ArrayList<ChunkPos>();
            for(int cz=z>>4;cz<=(z+spanZ()-1)>>4;cz++)
                for(int cx=x>>4;cx<=(x+spanX()-1)>>4;cx++)result.add(new ChunkPos(cx,cz));
            return List.copyOf(result);
        }
        public BoundingBox bounds(int floorY){return new BoundingBox(x,floorY-foundationDepth,z,x+spanX()-1,floorY+height-5,z+spanZ()-1);}
        public BlockPos container(int ordinal,int floorY){
            if(ordinal<0||ordinal>1)throw new IllegalArgumentException("Container ordinal");
            return position(ordinal==0?3:width-4,floorY+1,ordinal==0?3:depth-4);
        }
        public long containerSeed(int ordinal){
            if(ordinal<0||ordinal>1)throw new IllegalArgumentException("Container ordinal");
            return mix(seed^0x434F4E5441494E52L^(ordinal*0x9E3779B97F4A7C15L));
        }
        public CompoundTag save(){
            var tag=new CompoundTag();tag.putInt("schema",1);tag.putInt("rx",regionX);tag.putInt("rz",regionZ);
            tag.putLong("seed",seed);tag.putString("kind",kind.name());tag.putInt("x",x);tag.putInt("z",z);
            tag.putInt("width",width);tag.putInt("depth",depth);tag.putInt("height",height);
            tag.putInt("rotation",rotation);tag.putInt("scrap_container",scrapContainer);
            tag.putInt("foundation",foundationDepth);return tag;
        }
        public static Site load(CompoundTag tag){
            if(tag.getInt("schema")!=1)throw new IllegalArgumentException("Unknown Nether ruin site schema");
            return new Site(tag.getInt("rx"),tag.getInt("rz"),tag.getLong("seed"),NetherRuinKind.valueOf(tag.getString("kind")),
                tag.getInt("x"),tag.getInt("z"),tag.getInt("width"),tag.getInt("depth"),tag.getInt("height"),
                tag.getInt("rotation"),tag.getInt("scrap_container"),tag.contains("foundation")?tag.getInt("foundation"):4);
        }
    }
    public static Site site(UniverseCatalog.Entry entry,int regionX,int regionZ){
        if(entry.traits().isLegacy())return null;
        return site(entry.id(),entry.seed(),entry.theme(),entry.traits().generation(),regionX,regionZ);
    }
    public static Site site(UUID universe,long universeSeed,UniverseCatalog.Theme theme,MultiverseOptions options,int rx,int rz){
        if(theme==UniverseCatalog.Theme.PRISTINE)return null;
        long seed=mix(universeSeed^universe.getMostSignificantBits()^Long.rotateLeft(universe.getLeastSignificantBits(),19)
            ^mix(ChunkPos.asLong(rx,rz))^0x4E4554485255494EL);
        Random random=new Random(seed);
        if(random.nextDouble()>=options.netherRuinAttemptChance())return null;
        NetherRuinKind a=theme==UniverseCatalog.Theme.WAR?NetherRuinKind.ARTILLERY:NetherRuinKind.ENERGY_STATION;
        NetherRuinKind b=theme==UniverseCatalog.Theme.WAR?NetherRuinKind.SUPPLY_BRIDGE:NetherRuinKind.FUNGAL_LAB;
        double first=a.weight(options),second=b.weight(options);
        if(first+second<=0)return null;
        var kind=random.nextDouble()*(first+second)<first?a:b;
        int rotation=random.nextInt(4),width=kind.width(options),depth=kind.depth(options);
        int spanX=(rotation&1)==0?width:depth,spanZ=(rotation&1)==0?depth:width,size=options.netherRuinRegionSize();
        // Keep the whole footprint inside its one region, even for non-16-aligned settings.
        long startX=(long)rx*size,startZ=(long)rz*size;
        long minX=-Math.floorDiv(-startX,16),minZ=-Math.floorDiv(-startZ,16);
        long maxX=Math.floorDiv(startX+size-((spanX+15)/16)*16,16);
        long maxZ=Math.floorDiv(startZ+size-((spanZ+15)/16)*16,16);
        long x=(minX+random.nextInt(Math.toIntExact(maxX-minX+1)))*16;
        long z=(minZ+random.nextInt(Math.toIntExact(maxZ-minZ+1)))*16;
        if(x<=-29999984||z<=-29999984||x+spanX>=29999984||z+spanZ>=29999984)return null;
        return new Site(rx,rz,seed,kind,(int)x,(int)z,width,depth,kind.height(options),rotation,
            ParallelRuinLoot.scrapContainer(seed,options.netherScrapChance()),options.netherRuinFoundationDepth());
    }
    public static Site forChunk(UniverseCatalog.Entry entry,ChunkPos chunk){
        int size=entry.traits().generation().netherRuinRegionSize();
        // A chunk can straddle an arbitrary configured region edge; check the four corners.
        for(int rz=Math.floorDiv(chunk.getMinBlockZ(),size);rz<=Math.floorDiv(chunk.getMaxBlockZ(),size);rz++)
            for(int rx=Math.floorDiv(chunk.getMinBlockX(),size);rx<=Math.floorDiv(chunk.getMaxBlockX(),size);rx++){
                var site=site(entry,rx,rz);if(site!=null&&site.intersects(chunk))return site;
            }
        return null;
    }
    @FunctionalInterface public interface BlocksView { BlockState state(int x,int y,int z); }
    public static BitSet sample(Site site,ChunkAccess chunk){
        return sample(site,chunk.getPos(),chunk.getMinBuildHeight(),chunk.getMaxBuildHeight(),
            (x,y,z)->chunk.getBlockState(new BlockPos(x,y,z)));
    }
    /** <=256*120 reads per chunk. Intersect feasible floor heights, rather than choosing
     * a different Y per slice. No unknown neighbor is interpreted as air or as a veto. */
    public static BitSet sample(Site site,ChunkPos chunk,int minY,int maxY,BlocksView view){
        if(!site.intersects(chunk))throw new IllegalArgumentException("Chunk outside site");
        int top=Math.min(ROOF_LIMIT,maxY),floorMin=Math.max(MIN_FLOOR,minY+site.foundationDepth()+1);
        var possible=new BitSet(ROOF_LIMIT);possible.set(floorMin,Math.max(floorMin,top-site.height()+5));
        for(int z=Math.max(site.z(),chunk.getMinBlockZ());z<=Math.min(site.z()+site.spanZ()-1,chunk.getMaxBlockZ());z++)
            for(int x=Math.max(site.x(),chunk.getMinBlockX());x<=Math.min(site.x()+site.spanX()-1,chunk.getMaxBlockX());x++){
                int u=site.u(x,z),v=site.v(x,z),clearance=NetherRuinBlueprint.clearance(site,u,v);
                var free=new BitSet(ROOF_LIMIT);var ground=new BitSet(ROOF_LIMIT);var foundation=new BitSet(ROOF_LIMIT);
                int run=0;
                for(int y=Math.max(minY,0);y<top;y++){
                    var state=view.state(x,y,z);
                    if(state==null)throw new IllegalStateException("Missing frozen Nether terrain");
                    boolean solid=support(state),empty=clear(state);
                    if(solid)ground.set(y);
                    if(solid||empty)foundation.set(y);
                    run=empty?run+1:0;
                    if(run>=clearance)free.set(y-clearance+1);
                }
                possible.and(free);
                if(possible.isEmpty())return possible;
                if(NetherRuinBlueprint.footing(site,u,v)){
                    for(int y=possible.nextSetBit(floorMin);y>=0;y=possible.nextSetBit(y+1)){
                        int support=ground.previousSetBit(y-1);
                        int bottom=y-site.foundationDepth();
                        if(support<bottom||foundation.previousClearBit(y-1)>=bottom)possible.clear(y);
                    }
                }
                if(possible.isEmpty())return possible;
            }
        return possible;
    }
    private static boolean clear(BlockState state){
        return state.isAir()||!state.hasBlockEntity()&&state.getFluidState().isEmpty()&&state.canBeReplaced();
    }
    private static boolean support(BlockState s){
        return s.is(Blocks.NETHERRACK)||s.is(Blocks.BASALT)||s.is(Blocks.SMOOTH_BASALT)
            ||s.is(Blocks.BLACKSTONE)||s.is(Blocks.SOUL_SAND)||s.is(Blocks.SOUL_SOIL)
            ||s.is(Blocks.CRIMSON_NYLIUM)||s.is(Blocks.WARPED_NYLIUM)
            ||s.is(Blocks.NETHER_QUARTZ_ORE)||s.is(Blocks.NETHER_GOLD_ORE)||s.is(Blocks.GRAVEL);
    }
    static long mix(long value){
        value=(value^(value>>>30))*0xBF58476D1CE4E5B9L;value=(value^(value>>>27))*0x94D049BB133111EBL;return value^(value>>>31);
    }
}
