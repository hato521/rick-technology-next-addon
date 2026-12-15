package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeScan;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelRuinTerrain;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeTerrain;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.Heightmap;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.UUID;

/** Geometry and policy checks; actual chunk mutation/save/loot cases live in the Forge probe. */
public final class ParallelThemeTerrainTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        UUID id=UUID.fromString("00b29511-2124-4666-b0e5-121296c5b88e");
        int sites=0,negative=0,crossChunk=0,graves=0,buried=0,both=0;
        for(int rx=-100;rx<=100;rx++)for(int rz=-100;rz<=100;rz++){
            var site=ParallelThemeTerrain.warSite(id,rx,rz);
            var grave=ParallelThemeTerrain.graveSite(id,rx,rz);
            if(grave!=null){
                graves++;if(grave.hasSupply())buried++;if(site!=null)both++;
                assert Math.floorDiv(grave.x(),64)==rx&&Math.floorDiv(grave.z(),64)==rz;
                assert grave.equals(ParallelThemeTerrain.graveSite(id,rx,rz));
            }
            assert java.util.Objects.equals(site,ParallelThemeTerrain.warSite(id,rx,rz)):"Site discovery must be reproducible";
            if(site==null)continue;
            sites++;if(rx<0||rz<0)negative++;
            assert site.length()>=48&&site.length()<=64:"Expanded trench must be 48 to 64 blocks long";
            assert Math.floorDiv(site.anchorX(),64)==rx&&Math.floorDiv(site.anchorZ(),64)==rz:"Negative regions use floor division";
            assert Math.floorDiv(site.x(-site.length()/2,-8),64)==rx;
            assert Math.floorDiv(site.z(-site.length()/2,-8),64)==rz;
            assert site.width()>=3&&site.width()<=4;
            assert Math.floorDiv(site.x(site.lastU(),10),64)==rx;
            assert Math.floorDiv(site.z(site.lastU(),10),64)==rz;
            int startX=site.x(-site.length()/2,-8),startZ=site.z(-site.length()/2,-8);
            int endX=site.x(site.length()/2,-8),endZ=site.z(site.length()/2,-8);
            if((startX>>4)!=(endX>>4)||(startZ>>4)!=(endZ>>4))crossChunk++;
            for(int u=-site.length()/2;u<=site.length()/2;u++){
                int x=site.x(u,-8),z=site.z(u,-8);
                assert site.u(x,z)==u&&site.v(x,z)==-8:"Every chunk derives the same world-coordinate trench";
            }
        }
        assert ParallelThemeTerrain.WAR_SITE_CHANCE==.04:"Confirmed fixed beta2 probability";
        assert sites>1400&&sites<1850:"Four percent of independent region opportunities, not village-dependent";
        assert graves>1400&&graves<1850&&both>30&&both<110:"Graves use an independent four-percent gate";
        assert buried>graves*.45&&buried<graves*.55:"Half of grave candidates have a buried barrel";
        assert negative>0&&crossChunk==sites:"Sites exist at negative coordinates and trenches cross chunk seams";
        assert ParallelThemeTerrain.overgrown(Blocks.STONE_BRICKS.defaultBlockState()).is(Blocks.MOSSY_STONE_BRICKS);
        var stair=Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED,true);
        assert ParallelThemeTerrain.overgrown(stair).getValue(BlockStateProperties.WATERLOGGED):"Aging preserves stair properties";
        assert !ParallelThemeScan.naturalGround(Blocks.CHEST.defaultBlockState());
        assert !ParallelThemeScan.naturalGround(Blocks.STONE_BRICKS.defaultBlockState());
        assert !ParallelThemeScan.naturalGround(Blocks.WATER.defaultBlockState());
        assert !ParallelThemeScan.soft(Blocks.OAK_LOG.defaultBlockState());
        // Standalone Bootstrap does not load datapack tags; grass/dirt tag cases run
        // against the real Forge server in ParallelThemeRuntimeProbe.
        assert ParallelThemeScan.naturalGround(Blocks.STONE.defaultBlockState());
        assert ParallelThemeScan.soft(Blocks.GRASS.defaultBlockState());
        graveRetainsSupport(id,-244,53); // Trench and grave gates overlap.
        graveRetainsSupport(id,-447,-223); // Background crater overlaps a grave without fortifications.
        ruinsAndGraves();
        trenchCaches();
        System.out.println("PASS beta4 terrain: six ruins, three graves, source-marked caches, atomic protection, nine-TNT traps; independent 4% war/graves, 50% buried supplies, 48-64 by 3-4 trenches, deterministic negative-coordinate geometry and local guards (sites="+sites+", graves="+graves+")");
    }

    private static void graveRetainsSupport(UUID id,int rx,int rz) throws Exception {
        var grave=ParallelThemeTerrain.graveSite(id,rx,rz);
        assert grave!=null&&grave.hasSupply();
        var chunk=flatChunk(new ChunkPos(grave.x()>>4,grave.z()>>4));
        var scan=new ParallelThemeScan(chunk,UniverseCatalog.Theme.WAR);
        var entry=new UniverseCatalog.Entry(id,"GRAVE-OVERLAP",id,UniverseCatalog.Kind.MIRROR,1,
            UniverseCatalog.Theme.WAR,UniverseCatalog.State.READY,false,false,0);
        var plan=ParallelThemeTerrain.plan(scan,entry);
        BlockPos buried=new BlockPos(grave.x(),63,grave.z());
        if(plan.supplies().stream().anyMatch(barrel->barrel.pos().equals(buried))){
            var cover=plan.blocks().stream().filter(change->change.pos().equals(buried.above()))
                .map(ParallelThemeTerrain.Change::state).findFirst().orElse(chunk.getBlockState(buried.above()));
            assert !cover.isAir():"A grave must retain ground over its buried barrel when excavations overlap it";
        }
        assert chunk.getBlockState(buried.above()).is(Blocks.STONE):"Planning leaves source support unchanged";
    }

    private static void ruinsAndGraves() throws Exception {
        var kinds=EnumSet.noneOf(ParallelRuinTerrain.Kind.class);var styles=new java.util.HashSet<Integer>();
        int traps=0,boxes=0;
        for(int n=0;n<2000&&(kinds.size()<5||styles.size()<3||traps==0);n++){
            UUID id=new UUID(0xB4L,n);
            for(var theme:new UniverseCatalog.Theme[]{UniverseCatalog.Theme.WAR,UniverseCatalog.Theme.DERELICT}){
                var site=ParallelRuinTerrain.site(id,theme,0,0);if(site==null)continue;
                if(theme==UniverseCatalog.Theme.WAR&&ParallelThemeTerrain.graveSite(id,0,0)!=null)continue;
                var chunk=flatChunk(new ChunkPos(site.x()>>4,site.z()>>4));
                var entry=new UniverseCatalog.Entry(id,"RUIN-TEST",id,UniverseCatalog.Kind.MIRROR,1,theme,UniverseCatalog.State.READY,false,false,0);
                var plan=ParallelThemeTerrain.plan(new ParallelThemeScan(chunk,theme),entry);
                assert plan.supplies().size()>=1&&plan.supplies().size()<=9:"Every complete ruin has 1-9 caches";
                var expected=switch(site.kind()){
                    case ARTILLERY->ParallelRuinLootProfile.WAR_ARTILLERY;case OUTPOST->ParallelRuinLootProfile.WAR_OUTPOST;
                    case LABORATORY->ParallelRuinLootProfile.DERELICT_LABORATORY;case GREENHOUSE->ParallelRuinLootProfile.DERELICT_GREENHOUSE;
                    case ARCHIVE->ParallelRuinLootProfile.DERELICT_ARCHIVE;
                };
                assert plan.supplies().stream().allMatch(box->box.profile()==expected):"Accepted building identity travels with each cache";
                assert plan.fixtures().size()==1:"Each new building has a monster fixture";
                assert plan.blocks().size()<=ParallelThemeTerrain.MAX_THEME_CHANGES;
                for(var change:plan.blocks())assert new ChunkPos(change.pos()).equals(chunk.getPos()):"Atomic pieces never cross a chunk boundary";
                for(var box:plan.supplies())assert plan.blocks().stream().anyMatch(c->c.pos().equals(box.pos())&&c.state().equals(box.state())):"Every planned cache has its matching physical block";
                int trapped=(int)plan.supplies().stream().filter(box->box.trapped()).count();
                assert plan.blocks().stream().filter(c->c.state().is(Blocks.TNT)).count()==trapped*9L:"Each trap is one intact nine-TNT bed";
                boxes+=plan.supplies().size();traps+=trapped;kinds.add(site.kind());
                var blocked=flatChunk(chunk.getPos());BlockPos machine=new BlockPos(site.x(),65,site.z());
                blocked.getSection(blocked.getSectionIndex(65)).setBlockState(machine.getX()&15,65&15,machine.getZ()&15,Blocks.CHEST.defaultBlockState());
                Heightmap.primeHeightmaps(blocked,EnumSet.allOf(Heightmap.Types.class));
                var rejected=ParallelThemeTerrain.plan(new ParallelThemeScan(blocked,theme),entry);
                assert rejected.supplies().isEmpty()&&rejected.fixtures().isEmpty():"A protected cell rejects the whole building with all loot and spawners";
            }
            var grave=ParallelThemeTerrain.graveSite(id,0,0);
            if(grave==null||!grave.hasSupply()||ParallelThemeTerrain.warSite(id,0,0)!=null)continue;
            var chunk=flatChunk(new ChunkPos(grave.x()>>4,grave.z()>>4));
            var entry=new UniverseCatalog.Entry(id,"GRAVE-TEST",id,UniverseCatalog.Kind.MIRROR,1,UniverseCatalog.Theme.WAR,UniverseCatalog.State.READY,false,false,0);
            var plan=ParallelThemeTerrain.plan(new ParallelThemeScan(chunk,UniverseCatalog.Theme.WAR),entry);
            BlockPos buried=new BlockPos(grave.x(),63,grave.z());
            if(plan.supplies().stream().noneMatch(box->box.pos().equals(buried)))continue;
            assert plan.supplies().stream().allMatch(box->box.profile()==ParallelRuinLootProfile.WAR_GRAVE);
            int style=(int)Long.remainderUnsigned(ParallelThemeTerrain.mix(grave.seed()^0x47524156454B494EL),3);
            Block distinctive=switch(style){case 0->Blocks.OAK_LEAVES;case 1->Blocks.MOSSY_STONE_BRICK_STAIRS;default->Blocks.WHITE_CANDLE;};
            assert plan.blocks().stream().anyMatch(c->c.state().is(distinctive)):"The three grave silhouettes include their distinct geometry";
            styles.add(style);
        }
        assert kinds.size()==5&&styles.size()==3&&traps>0:"Deterministic sample exercises all buildings, all graves and a trap";
        System.out.println("PASS beta4 ruin geometry kinds="+kinds+" graveStyles="+styles+" boxes="+boxes+" traps="+traps);
    }

    private static LevelChunk flatChunk(ChunkPos at) throws Exception {
        var unsafeField=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");unsafeField.setAccessible(true);
        var unsafe=(sun.misc.Unsafe)unsafeField.get(null);
        var chunk=(LevelChunk)unsafe.allocateInstance(LevelChunk.class);
        var sections=new LevelChunkSection[8];
        for(int i=0;i<sections.length;i++)sections[i]=new LevelChunkSection(
            new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY,Blocks.AIR.defaultBlockState(),PalettedContainer.Strategy.SECTION_STATES),null);
        field(LevelChunk.class,chunk,"level",unsafe.allocateInstance(ServerLevel.class));
        field(ChunkAccess.class,chunk,"sections",sections);
        field(ChunkAccess.class,chunk,"levelHeightAccessor",LevelHeightAccessor.create(0,128));
        field(ChunkAccess.class,chunk,"chunkPos",at);
        field(ChunkAccess.class,chunk,"heightmaps",new EnumMap<>(Heightmap.Types.class));
        for(int y=60;y<=64;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++)
            chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x,y&15,z,Blocks.STONE.defaultBlockState());
        Heightmap.primeHeightmaps(chunk,EnumSet.allOf(Heightmap.Types.class));
        return chunk;
    }

    /** Regional geometry remains continuous, while every accepted local trench owns its cache. */
    private static void trenchCaches() throws Exception {
        for(boolean alongX:new boolean[]{false,true})for(boolean slope:new boolean[]{false,true}){
            UUID id=null;ParallelThemeTerrain.WarSite site=null;
            for(int n=0;n<10000;n++){
                UUID candidate=new UUID(0xB4CA5EL,n);
                var found=ParallelThemeTerrain.warSite(candidate,-1,-1);
                // Keep the flame center in the neighboring chunk row: its Forge
                // flammability interface is exercised by the real-server theme probe.
                if(found!=null&&found.alongX()==alongX&&Math.floorMod(alongX?found.anchorZ():found.anchorX(),64)<=30
                        &&ParallelRuinTerrain.warVariant(found)==0
                        &&ParallelThemeTerrain.graveSite(candidate,-1,-1)==null){id=candidate;site=found;break;}
            }
            assert site!=null;
            var entry=new UniverseCatalog.Entry(id,"TRENCH-CACHE",id,UniverseCatalog.Kind.MIRROR,1,
                UniverseCatalog.Theme.WAR,UniverseCatalog.State.READY,false,false,0);
            var chunks=new java.util.LinkedHashSet<ChunkPos>();
            for(int u=site.firstU();u<=site.lastU();u++)chunks.add(new ChunkPos(new BlockPos(site.x(u,-9),64,site.z(u,-9))));
            int boxes=0,columns=0;
            for(ChunkPos at:chunks){
                var chunk=trenchChunk(at,alongX,slope);var scan=new ParallelThemeScan(chunk,UniverseCatalog.Theme.WAR);
                var plan=ParallelThemeTerrain.plan(scan,entry);
                assert plan.supplies().size()==1:"Every generated main-trench chunk must have exactly one local cache";
                assert plan.supplies().get(0).profile()==ParallelRuinLootProfile.WAR_TRENCH;
                boxes+=plan.supplies().size();
                var states=new java.util.HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
                for(var change:plan.blocks()){
                    assert new ChunkPos(change.pos()).equals(at):"Trench plan cannot request a neighboring chunk";
                    states.put(change.pos(),change.state());
                }
                for(int u=site.firstU();u<=site.lastU();u++)for(int v=-9;v<-9+site.width();v++){
                    int x=site.x(u,v),z=site.z(u,v);if((x>>4)!=at.x||(z>>4)!=at.z)continue;
                    int ground=scan.ground(x,z);
                    assert states.get(new BlockPos(x,ground,z)).isAir()&&states.get(new BlockPos(x,ground-1,z)).isAir():
                        "Cache foundations must never narrow, fill or interrupt the 48-64 by 3-4 main trench";
                    columns++;
                }
                var box=plan.supplies().get(0);
                assert site.v(box.pos().getX(),box.pos().getZ())==-11:"Cache belongs on the outer trench rim";
                assert states.get(box.pos()).equals(box.state())&&states.get(box.pos().above()).isAir();
                for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){
                    var support=states.get(box.pos().offset(dx,-1,dz));
                    assert support!=null&&!support.isAir():"Sloping cache footprint has a complete local foundation";
                    if(box.trapped())assert support.is(Blocks.TNT):"A trap keeps all nine TNT blocks";
                }
                assert plan.equals(ParallelThemeTerrain.plan(new ParallelThemeScan(chunk,UniverseCatalog.Theme.WAR),entry)):
                    "Local cache choice and trap roll are deterministic";

                var blocked=trenchChunk(at,alongX,slope);var before=new ParallelThemeScan(blocked,UniverseCatalog.Theme.WAR);
                for(int u=site.firstU();u<=site.lastU();u++){
                    int x=site.x(u,-11),z=site.z(u,-11);if((x>>4)!=at.x||(z>>4)!=at.z)continue;
                    int y=before.ground(x,z)+1;
                    blocked.getSection(blocked.getSectionIndex(y)).setBlockState(x&15,y&15,z&15,Blocks.CHEST.defaultBlockState());
                }
                Heightmap.primeHeightmaps(blocked,EnumSet.allOf(Heightmap.Types.class));
                var rejected=ParallelThemeTerrain.plan(new ParallelThemeScan(blocked,UniverseCatalog.Theme.WAR),entry);
                final var selected=site;
                assert rejected.supplies().isEmpty()&&rejected.blocks().stream().noneMatch(change->{
                    int u=selected.u(change.pos().getX(),change.pos().getZ()),v=selected.v(change.pos().getX(),change.pos().getZ());
                    return u>=selected.firstU()&&u<=selected.lastU()&&v>=-9&&v<-9+selected.width();
                }):"Protected cache rim rejects the matching local trench instead of publishing an empty ruin";
            }
            assert boxes==4&&boxes<=9&&columns==site.length()*site.width():"Whole regional trench keeps its full dimensions and bounded loot count";
        }
        System.out.println("PASS trench caches: both orientations, negative regions, flat and sloping full-length trenches, one cache per local main-trench slice, four regional caches, protected-rim atomic rejection and deterministic local foundations");
    }

    private static LevelChunk trenchChunk(ChunkPos at,boolean alongX,boolean slope)throws Exception{
        var chunk=flatChunk(at);
        if(slope)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
            int coordinate=alongX?at.getMinBlockX()+x:at.getMinBlockZ()+z;
            int top=64+Math.floorMod(coordinate,64)/2;
            for(int y=65;y<=top;y++)chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x,y&15,z,Blocks.STONE.defaultBlockState());
        }
        Heightmap.primeHeightmaps(chunk,EnumSet.allOf(Heightmap.Types.class));return chunk;
    }
    private static void field(Class<?> owner,Object target,String name,Object value) throws Exception {
        var field=owner.getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
}
