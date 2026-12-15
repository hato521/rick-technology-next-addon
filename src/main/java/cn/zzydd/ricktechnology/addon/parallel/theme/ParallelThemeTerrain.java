package cn.zzydd.ricktechnology.addon.parallel.theme;

import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkRules;
import cn.zzydd.ricktechnology.addon.parallel.ParallelRuinLootProfile;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import cn.zzydd.ricktechnology.addon.parallel.structure.ParallelStructures;
import cn.zzydd.ricktechnology.addon.parallel.structure.ParallelStructureKind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.common.extensions.IForgeBlockState;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One-shot, bounded theme plans consumed by ParallelChunkRules before FULL publication.
 * World-coordinate region geometry is independently reproducible by every intersected chunk.
 * No caches, worker access, tick hooks, neighbor requests, explosions or early loot-table fill. */
public final class ParallelThemeTerrain {
    // A complete 13x13 building envelope plus mature invasion and cosmetic cells.
    // The bound applies to this one unpublished chunk, with no neighboring requests.
    public static final int REGION_SIZE=64,MAX_THEME_CHANGES=4096;
    public static final double WAR_SITE_CHANCE=.04,GRAVE_SITE_CHANCE=.04;
    private static final long SITE=0x53A09E59A1L,TRENCH=0x345ABF38L,CRATER=0x435241544552L,
        BURN=0x4255524E53434152L,BREACH=0x425245414348L,BARRICADE=0x424152524943L,
        WRECK=0x575245434B414745L,TREE=0x4255524E54524545L,SUPPLY=0x535550504C494553L,
        GRAVE=0x475241564553L,OVERGROWTH=0x4F56455247524F57L;
    private static final int COSMETIC=1,STRUCTURE=2,EXCAVATE=3,COMPLETE_STRUCTURE=4;
    public record Change(BlockPos pos,BlockState state,boolean structural){
        public Change(BlockPos pos,BlockState state){this(pos,state,false);}
    }
    public record SpawnerSite(BlockPos pos,long seed){}
    /** Identity is known during planning; ParallelChunkRules passes it to ParallelRuinLoot without world lookups. */
    public record SupplySite(BlockPos pos,boolean trapped,long seed,ParallelRuinLootProfile profile,boolean featuredCache){
        public BlockState state(){return (trapped?Blocks.TRAPPED_CHEST:Blocks.BARREL).defaultBlockState();}
    }
    /** sites counts accepted complete buildings, graves or cache-bearing local main-trench slices.
     * Scattered defensive decorations without a main trench do not count as a completed site. */
    public record Plan(List<Change> blocks,List<SupplySite> supplies,List<SpawnerSite> fixtures,int sites,List<ParallelStructures.Site> structures){}
    /** u follows the trench; v points from the trench toward the broken defensive wall. */
    public record WarSite(int regionX,int regionZ,int anchorX,int anchorZ,boolean alongX,int length,long seed){
        public int x(int u,int v){return anchorX+(alongX?u:v);}
        public int z(int u,int v){return anchorZ+(alongX?v:u);}
        public int u(int x,int z){return alongX?x-anchorX:z-anchorZ;}
        public int v(int x,int z){return alongX?z-anchorZ:x-anchorX;}
        public int width(){return 3+bounded(seed^0x5749445448L,2);}
        public int firstU(){return -length/2;}
        public int lastU(){return firstU()+length-1;}
    }
    public record GraveSite(int x,int z,long seed,boolean hasSupply){}
    private record Ranked(Change change,int priority){}
    private final ParallelThemeScan scan;
    private final Map<Integer,Ranked> changes=new LinkedHashMap<>();
    private final List<SupplySite> supplies=new ArrayList<>();
    private final List<SpawnerSite> fixtures=new ArrayList<>();
    private final List<ParallelStructures.Site> structures=new ArrayList<>();
    private int cosmeticChanges;
    private ParallelThemeTerrain(ParallelThemeScan scan){this.scan=scan;}

    public static Plan plan(ParallelThemeScan scan,UniverseCatalog.Entry entry){
        if(scan==null||entry.theme()==UniverseCatalog.Theme.PRISTINE)return new Plan(List.of(),List.of(),List.of(),0,List.of());
        var planner=new ParallelThemeTerrain(scan);int sites=0;
        int rx=Math.floorDiv(scan.chunk().getPos().getMinBlockX(),REGION_SIZE);
        int rz=Math.floorDiv(scan.chunk().getPos().getMinBlockZ(),REGION_SIZE);
        if(entry.theme()==UniverseCatalog.Theme.DERELICT){
            if(planner.accept(ParallelRuinTerrain.plan(scan,ParallelRuinTerrain.site(entry.id(),entry.theme(),rx,rz))))sites++;
            else for(Change change:ParallelDerelictTerrain.plan(scan,entry.id()))
                planner.changes.put(scan.index(change.pos()),new Ranked(change,COMPLETE_STRUCTURE));
            planner.derelict(entry.id());
        }else{
            WarSite site=warSite(entry.id(),rx,rz);
            GraveSite grave=graveSite(entry.id(),rx,rz);
            if(site!=null){
                if(ParallelRuinTerrain.warVariant(site)==0){
                    long supplySeed=regionSeed(entry.id(),rx,rz,SUPPLY);
                    if(planner.site(site,supplySeed))sites++;
                    planner.trenchSpawner(site);
                }else if(planner.accept(ParallelRuinTerrain.plan(scan,ParallelRuinTerrain.site(entry.id(),entry.theme(),rx,rz))))sites++;
            }
            // Excavations precede graves so each monument validates its final support.
            planner.background(entry.id(),rx,rz,site==null);
            if(grave!=null&&planner.grave(grave))sites++;
        }
        return new Plan(planner.changes.values().stream().map(Ranked::change).toList(),
            List.copyOf(planner.supplies),List.copyOf(planner.fixtures),sites,List.copyOf(planner.structures));
    }
    public static WarSite warSite(UUID id,int regionX,int regionZ){
        long seed=regionSeed(id,regionX,regionZ,SITE);
        if(unit(seed)>=WAR_SITE_CHANCE)return null;
        boolean alongX=(mix(seed^TRENCH)&1)==0;
        return new WarSite(regionX,regionZ,regionX*REGION_SIZE+(alongX?32:28+bounded(seed^0x21L,9)),
            regionZ*REGION_SIZE+(alongX?28+bounded(seed^0x32L,9):32),alongX,
            48+bounded(seed^TRENCH,17),seed);
    }
    public static GraveSite graveSite(UUID id,int regionX,int regionZ){
        long seed=regionSeed(id,regionX,regionZ,GRAVE);
        if(unit(seed)>=GRAVE_SITE_CHANCE)return null;
        // Keep the small, atomic monument inside one chunk while choosing any of
        // the region's sixteen chunks independently of the fortification gate.
        int x=regionX*REGION_SIZE+bounded(seed^1,4)*16+4+bounded(seed^2,8);
        int z=regionZ*REGION_SIZE+bounded(seed^3,4)*16+4+bounded(seed^4,8);
        return new GraveSite(x,z,seed,unit(seed^SUPPLY)<.5);
    }
    /** Stateless salts: adding one feature never consumes another feature's random sequence. */
    public static long regionSeed(UUID id,int x,int z,long salt){
        return mix(id.getMostSignificantBits()^Long.rotateLeft(id.getLeastSignificantBits(),23)
            ^mix(((long)x<<32)^(z&0xffffffffL))^salt);
    }
    public static long mix(long value){
        value=(value^(value>>>30))*0xBF58476D1CE4E5B9L;
        value=(value^(value>>>27))*0x94D049BB133111EBL;
        return value^(value>>>31);
    }
    public static double unit(long value){return (mix(value)>>>11)*0x1.0p-53;}
    private static int bounded(long seed,int bound){return (int)Long.remainderUnsigned(mix(seed),bound);}
    private boolean valid(int y){return y>=scan.chunk().getMinBuildHeight()+5&&y<scan.chunk().getMaxBuildHeight()-6;}
    private boolean add(int x,int y,int z,BlockState after,int priority){
        BlockState before=scan.state(x,y,z);
        if(!ParallelThemeScan.vanilla(before)||!before.getFluidState().isEmpty()||before==after)return false;
        int index=scan.index(x,y,z);Ranked previous=changes.get(index);
        if(previous!=null&&previous.priority()>=priority)return false;
        if(previous==null&&changes.size()>=MAX_THEME_CHANGES)return false;
        if(priority==COSMETIC&&cosmeticChanges>=512)return false;
        if(priority==COSMETIC)cosmeticChanges++;
        changes.put(index,new Ranked(new Change(new BlockPos(x,y,z),after,priority==COMPLETE_STRUCTURE),priority));return true;
    }
    private boolean air(int x,int y,int z){return ParallelThemeScan.soft(scan.state(x,y,z));}
    private boolean place(int x,int y,int z,BlockState after){return air(x,y,z)&&add(x,y,z,after,STRUCTURE);}
    /** Section writes do not send vanilla neighbor updates: remove both halves explicitly. */
    private boolean clearSurfacePlants(int x,int y,int z,int priority){
        BlockState lower=scan.state(x,y+1,z);
        if(lower==null||lower.isAir())return true;
        int height=(lower.is(Blocks.TALL_GRASS)||lower.is(Blocks.LARGE_FERN))
            &&scan.state(x,y+2,z)!=null&&scan.state(x,y+2,z).is(lower.getBlock())?2:1;
        int required=0;
        for(int dy=1;dy<=height;dy++){
            Ranked previous=changes.get(scan.index(x,y+dy,z));
            if(previous==null)required++;
            else if(!previous.change().state().isAir()&&previous.priority()>=priority)return false;
        }
        if(changes.size()+required>MAX_THEME_CHANGES)return false;
        for(int dy=height;dy>=1;dy--)add(x,y+dy,z,Blocks.AIR.defaultBlockState(),priority);
        return true;
    }
    private void groundDecoration(int x,int z,long seed){
        int y=scan.ground(x,z);if(!valid(y)||!scan.solidGround(x,y,z,2))return;
        BlockState above=scan.state(x,y+1,z),upper=scan.state(x,y+2,z);
        if((above.is(Blocks.TALL_GRASS)||above.is(Blocks.LARGE_FERN))&&upper!=null&&upper.is(above.getBlock())){
            if(changes.size()+3>MAX_THEME_CHANGES)return;
            add(x,y+2,z,Blocks.AIR.defaultBlockState(),COSMETIC);
        }
        if(unit(seed)<.15){
            if(add(x,y,z,Blocks.PODZOL.defaultBlockState(),COSMETIC))
                add(x,y+1,z,(unit(seed^0x71)<.7?Blocks.BROWN_MUSHROOM:Blocks.RED_MUSHROOM).defaultBlockState(),COSMETIC);
        }else{
            add(x,y,z,Blocks.MOSS_BLOCK.defaultBlockState(),COSMETIC);
            add(x,y+1,z,(unit(seed^0x72)<.30?Blocks.AZALEA:Blocks.MOSS_CARPET).defaultBlockState(),COSMETIC);
        }
    }
    private void derelict(UUID id){
        long seed=id.getMostSignificantBits()^Long.rotateLeft(id.getLeastSignificantBits(),17)^OVERGROWTH;
        for(BlockPos pos:scan.buildings()){
            int x=pos.getX(),y=pos.getY(),z=pos.getZ();BlockState source=scan.chunk().getBlockState(pos);
            if((source.is(Blocks.COBBLESTONE)||source.is(Blocks.MOSSY_COBBLESTONE))&&!scan.nearManufactured(pos))continue;
            long local=mix(seed^pos.asLong());
            // Non-destructive aging has its own sparse gate; the configured ruin budget is
            // still applied separately by ParallelChunkRules for missing blocks and cobwebs.
            if(unit(local)<.12){
                BlockState aged=overgrown(source);
                if(aged!=source)add(x,y,z,aged,COSMETIC);
            }
            if(unit(local^0x931L)<.025)vines(x,y,z,local);
            if(unit(local^0x932L)<.012){
                Direction side=Direction.from2DDataValue(bounded(local^0x933L,4));
                int tx=x+side.getStepX(),tz=z+side.getStepZ();
                if(air(tx,y,tz)&&scan.manufactured(tx,y-1,tz))add(tx,y,tz,Blocks.COBWEB.defaultBlockState(),COSMETIC);
            }
            if(unit(local^0x934L)<.035){
                int tx=x+bounded(local^0x935L,7)-3,tz=z+bounded(local^0x936L,7)-3;
                groundDecoration(tx,tz,local^0x937L);
            }
        }
    }
    private void vines(int x,int y,int z,long seed){
        Direction side=Direction.from2DDataValue(bounded(seed^0x431L,4));
        int tx=x+side.getStepX(),tz=z+side.getStepZ();
        BlockState source=scan.state(x,y,z);
        if(!source.isFaceSturdy(scan.chunk(),new BlockPos(x,y,z),side)||!air(tx,y,tz))return;
        BlockState vine=Blocks.VINE.defaultBlockState().setValue(switch(side.getOpposite()){
            case NORTH->BlockStateProperties.NORTH;case SOUTH->BlockStateProperties.SOUTH;
            case EAST->BlockStateProperties.EAST;default->BlockStateProperties.WEST;},true);
        for(int dy=0;dy<2+bounded(seed^0x432L,3);dy++){
            if(!air(tx,y-dy,tz))break;
            add(tx,y-dy,tz,vine,COSMETIC);
        }
    }
    public static BlockState overgrown(BlockState source){
        if(source.is(Blocks.STONE_BRICKS)||source.is(Blocks.CRACKED_STONE_BRICKS))return Blocks.MOSSY_STONE_BRICKS.defaultBlockState();
        return ParallelChunkRules.weather(source);
    }
    private void background(UUID id,int rx,int rz,boolean allowed){
        if(!allowed)return;
        long crater=regionSeed(id,rx,rz,CRATER),burn=regionSeed(id,rx,rz,BURN);
        if(unit(crater)<.30)crater(rx*64+8+bounded(crater^1,48),rz*64+8+bounded(crater^2,48),2+bounded(crater^3,3),crater);
        if(unit(burn)<.25)burn(rx*64+8+bounded(burn^1,48),rz*64+8+bounded(burn^2,48),3+bounded(burn^3,3),burn,true);
    }
    private boolean site(WarSite site,long supplySeed){
        // Stage this chunk's excavation and cache together. The 48-64 block main
        // trench intersects four chunks; one cache per accepted slice caps it at four.
        var local=new ParallelThemeTerrain(scan);local.trench(site);
        boolean complete=!local.changes.isEmpty()&&local.trenchSupply(site,supplySeed);
        if(complete){
            changes.putAll(local.changes);supplies.addAll(local.supplies);
            var positions=local.changes.values().stream().map(r->r.change().pos()).toList();
            structures.add(new ParallelStructures.Site(ParallelStructureKind.WAR_TRENCH,local.supplies.get(0).pos().above(),
                net.minecraft.world.level.levelgen.structure.BoundingBox.encapsulatingPositions(positions).orElseThrow()));
        }
        // Preserve independently clipped walls, wrecks and scars in adjoining chunks.
        // These fragments alone are not reported as completed main-trench sites.
        burn(site.x(10,-15),site.z(10,-15),4,site.seed()^BURN,true);
        crater(site.x(-10,-2),site.z(-10,-2),3,site.seed()^CRATER);
        breach(site);
        wall(site);
        barricade(site);
        wreck(site);
        deadTree(site);
        return complete;
    }
    private void trench(WarSite site){
        for(int u=site.firstU();u<=site.lastU();u++)for(int v=-9;v<-9+site.width();v++){
            int x=site.x(u,v),z=site.z(u,v),y=scan.ground(x,z);
            if(!valid(y)||!scan.solidGround(x,y,z,5)||!clearSurfacePlants(x,y,z,EXCAVATE))continue;
            add(x,y,z,Blocks.AIR.defaultBlockState(),EXCAVATE);
            add(x,y-1,z,Blocks.AIR.defaultBlockState(),EXCAVATE);
            add(x,y-2,z,(unit(site.seed()^TRENCH^new BlockPos(x,y,z).asLong())<.25?Blocks.PACKED_MUD:Blocks.COARSE_DIRT).defaultBlockState(),EXCAVATE);
        }
    }
    private void crater(int cx,int cz,int radius,long seed){
        for(int x=cx-radius;x<=cx+radius;x++)for(int z=cz-radius;z<=cz+radius;z++){
            int dx=x-cx,dz=z-cz,distance=dx*dx+dz*dz;if(distance>radius*radius)continue;
            int y=scan.ground(x,z);if(!valid(y)||!scan.solidGround(x,y,z,5)||!clearSurfacePlants(x,y,z,EXCAVATE))continue;
            int depth=distance<(radius-1)*(radius-1)?2:1;
            for(int dy=0;dy<depth;dy++)add(x,y-dy,z,Blocks.AIR.defaultBlockState(),EXCAVATE);
            add(x,y-depth,z,(unit(seed^new BlockPos(x,y,z).asLong())<.30?Blocks.GRAVEL:Blocks.COARSE_DIRT).defaultBlockState(),EXCAVATE);
        }
    }
    private void wall(WarSite site){
        for(int u=-18;u<=18;u++){
            if(Math.abs(u)<=2)continue;
            int x=site.x(u,3),z=site.z(u,3),y=scan.ground(x,z);
            if(!valid(y)||!scan.solidGround(x,y,z,3))continue;
            int height=2+bounded(site.seed()^BREACH^u,3);
            for(int dy=1;dy<=height;dy++)place(x,y+dy,z,
                (dy==height&&Math.abs(u)%3==0?Blocks.COBBLESTONE_WALL:Blocks.CRACKED_STONE_BRICKS).defaultBlockState());
        }
    }
    private void breach(WarSite site){
        BlockPos center=null;long best=-1;
        for(BlockPos pos:scan.buildings()){
            if(Math.abs(site.u(pos.getX(),pos.getZ()))>22||Math.abs(site.v(pos.getX(),pos.getZ()))>18)continue;
            if((scan.chunk().getBlockState(pos).is(Blocks.COBBLESTONE)||scan.chunk().getBlockState(pos).is(Blocks.MOSSY_COBBLESTONE))&&!scan.nearManufactured(pos))continue;
            if(!scan.manufactured(pos.getX()-1,pos.getY(),pos.getZ())&&!scan.manufactured(pos.getX()+1,pos.getY(),pos.getZ())
                &&!scan.manufactured(pos.getX(),pos.getY(),pos.getZ()-1)&&!scan.manufactured(pos.getX(),pos.getY(),pos.getZ()+1))continue;
            long weight=mix(site.seed()^BREACH^pos.asLong());
            if(center==null||Long.compareUnsigned(weight,best)<0){center=pos;best=weight;}
        }
        if(center==null)return;
        for(BlockPos pos:scan.buildings()){
            int dx=pos.getX()-center.getX(),dy=pos.getY()-center.getY(),dz=pos.getZ()-center.getZ();
            int horizontal=dx*dx+dz*dz;
            if(horizontal>9||dy*dy>4)continue;
            if((scan.chunk().getBlockState(pos).is(Blocks.COBBLESTONE)||scan.chunk().getBlockState(pos).is(Blocks.MOSSY_COBBLESTONE))&&!scan.nearManufactured(pos))continue;
            if(horizontal+dy*dy<=8)add(pos.getX(),pos.getY(),pos.getZ(),Blocks.AIR.defaultBlockState(),EXCAVATE);
            else add(pos.getX(),pos.getY(),pos.getZ(),ParallelChunkRules.weather(scan.chunk().getBlockState(pos)),COSMETIC);
        }
    }
    private void barricade(WarSite site){
        boolean stone=(mix(site.seed()^BARRICADE)&1)==0;
        for(int u=-12;u<=12;u++){
            if(Math.abs(u)<=1)continue;
            int x=site.x(u,-3),z=site.z(u,-3),y=scan.ground(x,z);
            if(!valid(y)||!scan.solidGround(x,y,z,3))continue;
            place(x,y+1,z,(stone?Blocks.COBBLESTONE:Blocks.DARK_OAK_PLANKS).defaultBlockState());
            if((u&1)==0)place(x,y+2,z,(stone?Blocks.COBBLESTONE_WALL:Blocks.DARK_OAK_FENCE).defaultBlockState());
        }
    }
    private void wreck(WarSite site){
        int cx=site.x(8,9),cz=site.z(8,9),base=scan.ground(cx,cz);
        if(!valid(base))return;
        for(int u=6;u<=10;u++)for(int v=8;v<=10;v++){
            int x=site.x(u,v),z=site.z(u,v),y=scan.ground(x,z);
            if(!valid(y)||Math.abs(y-base)>1||!scan.solidGround(x,y,z,3))continue;
            BlockState block=((u==6||u==10)&&v!=9?Blocks.POLISHED_BLACKSTONE_SLAB:Blocks.ANDESITE_SLAB).defaultBlockState();
            place(x,y+1,z,block);
            if(u==8&&v==9)place(x,y+2,z,Blocks.IRON_TRAPDOOR.defaultBlockState());
            if(u==9&&v==10)place(x,y+2,z,Blocks.IRON_BARS.defaultBlockState());
        }
    }
    private void deadTree(WarSite site){
        int x=site.x(-10,10),z=site.z(-10,10),y=scan.ground(x,z);
        if(!valid(y)||!scan.solidGround(x,y,z,3))return;
        int height=4+bounded(site.seed()^TREE,3);
        for(int dy=1;dy<=height;dy++)if(!air(x,y+dy,z))return;
        for(int dy=1;dy<=height;dy++)place(x,y+dy,z,Blocks.STRIPPED_DARK_OAK_LOG.defaultBlockState());
        place(x+1,y+height-1,z,Blocks.STRIPPED_DARK_OAK_LOG.defaultBlockState().setValue(BlockStateProperties.AXIS,Direction.Axis.X));
        add(x,y,z,Blocks.BLACKSTONE.defaultBlockState(),COSMETIC);
    }
    private boolean trenchSupply(WarSite site,long seed){
        // v=-11 puts the complete 3x3 bed outside the main trench and inside its
        // chunk row for every existing anchor (28..36). Never narrow the trench.
        for(int u=site.firstU();u<=site.lastU();u++){
            int x=site.x(u,-11),z=site.z(u,-11);
            if((x&15)==0||(x&15)==15||(z&15)==0||(z&15)==15||!valid(scan.ground(x,z)))continue;
            ParallelRuinPiece piece=supplyFoundation(x,z,mix(seed^scan.chunk().getPos().toLong()));
            if(piece==null)continue;
            if(accept(piece))return true;
        }
        return false;
    }
    /** Bounded earthwork handles a gentle slope while preserving fluids, containers,
     * machines, unknown blocks and solid obstructions. Two clear layers keep the lid usable. */
    private ParallelRuinPiece supplyFoundation(int x,int z,long seed){
        int minimum=Integer.MAX_VALUE,maximum=Integer.MIN_VALUE;
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){
            int y=scan.ground(x+dx,z+dz);
            if(!valid(y)||!scan.solidGround(x+dx,y,z+dz,3))return null;
            minimum=Math.min(minimum,y);maximum=Math.max(maximum,y);
        }
        if(maximum-minimum>3)return null;
        var piece=new ParallelRuinPiece();
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){
            int wx=x+dx,wz=z+dz,ground=scan.ground(wx,wz);
            for(int y=ground;y<=maximum+2;y++){
                if(y>ground&&!air(wx,y,wz))return null;
                piece.put(wx,y,wz,(y<=maximum?Blocks.COBBLESTONE:Blocks.AIR).defaultBlockState());
            }
        }
        piece.container(x,maximum+1,z,seed,false,ParallelRuinLootProfile.WAR_TRENCH);
        return piece;
    }
    private void trenchSpawner(WarSite site){
        int x=site.x(2,7),z=site.z(2,7),y=scan.ground(x,z);
        if(!valid(y)||!graveGround(x,y,z)||!air(x,y+1,z))return;
        var piece=new ParallelRuinPiece();piece.spawner(x,y+1,z,site.seed()^0x535041574E4552L);accept(piece);
    }
    private boolean grave(GraveSite grave){
        int x=grave.x(),z=grave.z(),y=scan.ground(x,z);
        if(!valid(y))return false;
        // All three silhouettes share a complete 5x5 base. Uneven support rejects
        // the whole grave rather than suspending its hedge, bed or buried cache.
        for(int dx=-2;dx<=2;dx++)for(int dz=-1;dz<=3;dz++){
            if(scan.ground(x+dx,z+dz)!=y||!graveGround(x+dx,y,z+dz))return false;
            for(int dy=1;dy<=4;dy++)if(!air(x+dx,y+dy,z+dz))return false;
        }
        return accept(ParallelGraves.create(grave,y));
    }
    private boolean accept(ParallelRuinPiece piece){
        if(piece==null)return false;
        List<Change> proposed=piece.changes();
        if(!reserve(proposed,COMPLETE_STRUCTURE))return false;
        // Include unchanged air in the reservation: subsequent theme decorations
        // cannot fill the entrance or clip an already accepted complete silhouette.
        for(Change change:proposed)changes.put(scan.index(change.pos()),new Ranked(change,COMPLETE_STRUCTURE));
        supplies.addAll(piece.supplies);fixtures.addAll(piece.fixtures);
        if(piece.site!=null)structures.add(piece.site);
        return true;
    }
    /** The scan describes the immutable source. Earlier trench/crater excavations must
     * also leave this monument's support and its buried cache covered by ground. */
    private boolean graveGround(int x,int y,int z){
        if(!scan.solidGround(x,y,z,3))return false;
        for(int depth=0;depth<3;depth++){
            Ranked planned=changes.get(scan.index(x,y-depth,z));
            if(planned!=null&&planned.change().state().isAir())return false;
        }
        return true;
    }
    private boolean reserve(List<Change> proposed,int priority){
        int required=0;
        for(Change change:proposed){
            BlockPos pos=change.pos();BlockState before=scan.state(pos.getX(),pos.getY(),pos.getZ());
            if(!ParallelThemeScan.vanilla(before)||!before.getFluidState().isEmpty())return false;
            Ranked existing=changes.get(scan.index(pos));
            if(supplies.stream().anyMatch(supply->supply.pos().equals(pos)))return false;
            if(existing==null)required++;
            else if(existing.priority()>=priority)return false;
        }
        return changes.size()+required<=MAX_THEME_CHANGES;
    }
    private void burn(int cx,int cz,int radius,long seed,boolean flames){
        for(int x=cx-radius;x<=cx+radius;x++)for(int z=cz-radius;z<=cz+radius;z++){
            int dx=x-cx,dz=z-cz;if(dx*dx+dz*dz>radius*radius)continue;
            int y=scan.ground(x,z);if(!valid(y)||!scan.solidGround(x,y,z,3)||!clearSurfacePlants(x,y,z,COSMETIC))continue;
            long local=seed^new BlockPos(x,y,z).asLong();
            add(x,y,z,(unit(local)<.28?Blocks.NETHERRACK:unit(local^0x19)<.5?Blocks.GRAVEL:Blocks.COARSE_DIRT).defaultBlockState(),COSMETIC);
        }
        burnTrees(cx,cz,radius+2,seed);
        if(flames)fire(cx,cz,radius);
    }
    /** A scar tries at most 25 nearby candidates. Uneven terrain is safe when the
     * actual vanilla fire-spread envelope contains no fuel; it need not be a flat
     * 5x5 platform with five empty layers. No candidate reads another chunk. */
    private void fire(int cx,int cz,int radius){
        for(int ring=0;ring<=2;ring++)for(int dx=-ring;dx<=ring;dx++)for(int dz=-ring;dz<=ring;dz++){
            if(Math.max(Math.abs(dx),Math.abs(dz))!=ring||dx*dx+dz*dz>radius*radius)continue;
            if(fireAt(cx+dx,cz+dz))return;
        }
    }
    private boolean fireAt(int x,int z){
        int y=scan.ground(x,z);
        if(!valid(y)||!scan.solidGround(x,y,z,1))return false;
        var proposed=new ArrayList<Change>();
        // Fire checks adjacent blocks and air offsets [-1,+1] x [-1,+1] x
        // [-1,+4], whose six neighboring fuel blocks extend this envelope.
        for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++)for(int dy=-1;dy<=6;dy++){
            BlockPos pos=new BlockPos(x+dx,y+dy,z+dz);
            BlockState original=scan.state(pos.getX(),pos.getY(),pos.getZ());
            if(!ParallelThemeScan.vanilla(original))return false;
            Ranked planned=changes.get(scan.index(pos));
            BlockState state=planned==null?original:planned.change().state();
            if(ParallelThemeScan.soft(state)&&!state.isAir()){
                // Clear tall plants as complete cells before their flame exists.
                proposed.add(new Change(pos,Blocks.AIR.defaultBlockState()));
            }else for(Direction face:Direction.values()){
                IForgeBlockState fireState=(IForgeBlockState)(Object)state;
                if(fireState.isFlammable(scan.chunk(),pos,face)||fireState.getFireSpreadSpeed(scan.chunk(),pos,face)>0)return false;
            }
        }
        proposed.removeIf(change->change.pos().equals(new BlockPos(x,y+1,z)));
        proposed.add(new Change(new BlockPos(x,y,z),Blocks.NETHERRACK.defaultBlockState()));
        proposed.add(new Change(new BlockPos(x,y+1,z),Blocks.FIRE.defaultBlockState()));
        if(!reserve(proposed,COMPLETE_STRUCTURE))return false;
        for(Change change:proposed)add(change.pos().getX(),change.pos().getY(),change.pos().getZ(),change.state(),COMPLETE_STRUCTURE);
        return true;
    }
    private void burnTrees(int cx,int cz,int radius,long seed){
        if(scan.logs()==null)return;
        for(int index=scan.leaves().nextSetBit(0);index>=0;index=scan.leaves().nextSetBit(index+1)){
            BlockPos pos=scan.position(index);int dx=pos.getX()-cx,dz=pos.getZ()-cz;
            if(dx*dx+dz*dz<=radius*radius&&unit(seed^pos.asLong())<.88)
                add(pos.getX(),pos.getY(),pos.getZ(),Blocks.AIR.defaultBlockState(),COSMETIC);
        }
        for(int index=scan.logs().nextSetBit(0);index>=0;index=scan.logs().nextSetBit(index+1)){
            BlockPos pos=scan.position(index);int dx=pos.getX()-cx,dz=pos.getZ()-cz;
            if(dx*dx+dz*dz>radius*radius||!treeLeaves(pos))continue;
            BlockState before=scan.chunk().getBlockState(pos),after=Blocks.STRIPPED_DARK_OAK_LOG.defaultBlockState();
            if(before.hasProperty(BlockStateProperties.AXIS))after=after.setValue(BlockStateProperties.AXIS,before.getValue(BlockStateProperties.AXIS));
            add(pos.getX(),pos.getY(),pos.getZ(),after,COSMETIC);
        }
    }
    private boolean treeLeaves(BlockPos pos){
        int found=0;
        for(int dy=-2;dy<=2;dy++)for(int dz=-2;dz<=2;dz++)for(int dx=-2;dx<=2;dx++)
            if(scan.contains(pos.getX()+dx,pos.getY()+dy,pos.getZ()+dz)
                &&scan.leaves().get(scan.index(pos.getX()+dx,pos.getY()+dy,pos.getZ()+dz))&&++found>=3)return true;
        return false;
    }
}
