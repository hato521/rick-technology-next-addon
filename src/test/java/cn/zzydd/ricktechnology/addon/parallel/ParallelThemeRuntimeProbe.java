package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeScan;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelRuinTerrain;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Separate Forge probe: local planning fixtures, then actual pre-FULL import and disk remount.
 * Linked: ParallelProbeMod and prepare_parallel_probe.py. Never included in the release JAR. */
public final class ParallelThemeRuntimeProbe {
    private static final int GROUND=160;
    private static final String SUPPLIES="rick_technology_addon:chests/war_supplies";
    private static final String COMMON="rick_technology_addon:chests/war_supplies_common";
    private ParallelThemeRuntimeProbe() {}

    public static CompletableFuture<Void> run(MinecraftServer server) throws Exception {
        String campaign=System.getProperty("parallel.themeId","beta4-theme-release");
        UUID campaignId=UUID.nameUUIDFromBytes(campaign.getBytes(StandardCharsets.UTF_8));
        Path marker=server.getWorldPath(LevelResource.ROOT).resolve("theme-probe-"+campaignId+".dat");
        if(Files.isRegularFile(marker))return reopen(server,NbtIo.readCompressed(marker.toFile()),"PROCESS_RESTART");
        UUID id=activeUniverse(server,campaign);
        var entry=entry(id,server.overworld().getSeed(),UniverseCatalog.Theme.WAR);
        Path directory=directory(server,id);
        var preview=WorldMountAdapter.mount(server,id,entry.seed(),directory,true);
        CompoundTag expected;
        try {expected=planning(preview,entry);}
        finally {WorldMountAdapter.close(server,id);}
        var at=new ChunkPos(expected.getInt("ChunkX"),expected.getInt("ChunkZ"));
        // One source chunk is a controlled fixture; the real mirror pipeline still supplies T0,
        // full publication, the serialized block entities, and the normal save completion marker.
        LevelChunk source=server.overworld().getChunk(at.x,at.z);
        fixture(source);
        var fireAt=new ChunkPos(BlockPos.of(expected.getLong("Fire")));
        if(!fireAt.equals(at))fixture(server.overworld().getChunk(fireAt.x,fireAt.z));
        var capture=new MirrorSourceCapture(server.overworld(),directory);
        return capture.freezeInitial(at).thenComposeAsync(ignored->{
            try {return load(mount(server,entry,capture),at);}
            catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server).thenComposeAsync(chunk->{
            BlockPos supply=BlockPos.of(expected.getLong("Supply"));
            require(ParallelChunkState.state(chunk).getBoolean("complete"),"theme finishes before the FULL future publishes");
            require(ParallelChunkState.state(chunk).getBoolean("mirrored"),"theme retains immutable-source provenance");
            checkSupply(chunk,supply);
            checkProtected(chunk);
            checkFire((ServerLevel)chunk.getLevel(),expected);
            BlockPos repair=new BlockPos(at.getMinBlockX()+8,GROUND+12,at.getMinBlockZ()+8);
            chunk.setBlockState(repair,Blocks.GOLD_BLOCK.defaultBlockState(),false);
            expected.putLong("Repair",repair.asLong());
            expected.putUUID("Universe",id);expected.putLong("Seed",entry.seed());
            try {
                WorldMountAdapter.close(server,id);
                return reopen(server,expected,"REMOUNT").thenRun(()->{
                    try{NbtIo.writeCompressed(expected,marker.toFile());}
                    catch(java.io.IOException failure){throw new java.io.UncheckedIOException(failure);}
                });
            }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server);
    }

    private static CompoundTag planning(ServerLevel level,UniverseCatalog.Entry war) {
        int before=loaded(level),total=0,supplies=0,flames=0,advanced=0;
        Set<BlockPos> excavation=new HashSet<>();
        CompoundTag expected=new CompoundTag();
        for(int z=0;z<4;z++)for(int x=0;x<4;x++){
            var chunk=new LevelChunk(level,new ChunkPos(x,z));fixture(chunk);
            var scan=scan(chunk,UniverseCatalog.Theme.WAR);
            require(scan.ground(x*16+1,z*16+1)==GROUND,"heightmap ground is the top occupied block");
            require(scan.solidGround(x*16+1,GROUND,z*16+1,5),"ordinary deep ground permits bounded excavation");
            var plan=ParallelThemeTerrain.plan(scan,war);
            total+=plan.blocks().size();
            for(var change:plan.blocks()){
                require((change.pos().getX()>>4)==x&&(change.pos().getZ()>>4)==z,"every mutation belongs to the supplied chunk");
                require(change.pos().getY()>=chunk.getMinBuildHeight()&&change.pos().getY()<chunk.getMaxBuildHeight(),"mutation stays within world height");
                require(!change.pos().equals(machine(chunk)),"unknown machine is protected");
                require(!change.pos().equals(water(chunk)),"fluid fixture is protected");
                if(change.pos().getY()==GROUND&&change.state().isAir())excavation.add(change.pos());
                if(change.state().is(Blocks.FIRE)){
                    flames++;
                    if(!expected.contains("Fire"))expected.putLong("Fire",change.pos().asLong());
                }
            }
            for(var barrel:plan.supplies()){
                supplies++;
                if(!expected.contains("Supply")){
                    expected.putInt("ChunkX",x);expected.putInt("ChunkZ",z);
                    expected.putLong("Supply",barrel.pos().asLong());
                }
            }
        }
        require(total>0,"selected 4-percent war site creates bounded terrain plans");
        require(supplies>=1&&supplies<=9,"a complete trench supports one to nine supply containers");
        require(flames>0,"safe interior burn scar includes the requested netherrack flame");
        var site=ParallelThemeTerrain.warSite(war.id(),0,0);int crossings=0;
        for(int u=-site.length()/2;u<site.length()/2;u++){
            var a=new BlockPos(site.x(u,-8),GROUND,site.z(u,-8));
            var b=new BlockPos(site.x(u+1,-8),GROUND,site.z(u+1,-8));
            if(!new ChunkPos(a).equals(new ChunkPos(b))&&excavation.contains(a)&&excavation.contains(b))crossings++;
        }
        require(crossings>0,"independently planned chunk slices share continuous trench coordinates");
        require(loaded(level)==before,"planning sixteen detached chunks never loads a world or neighboring chunk");

        var pristineChunk=new LevelChunk(level,new ChunkPos(0,0));fixture(pristineChunk);
        var pristine=ParallelThemeTerrain.plan(scan(pristineChunk,UniverseCatalog.Theme.PRISTINE),
            entry(war.id(),war.seed(),UniverseCatalog.Theme.PRISTINE));
        require(pristine.blocks().isEmpty()&&pristine.supplies().isEmpty(),"PRISTINE creates no theme mutations or supplies");
        var derelictChunk=new LevelChunk(level,new ChunkPos(0,0));fixture(derelictChunk);
        var derelict=ParallelThemeTerrain.plan(scan(derelictChunk,UniverseCatalog.Theme.DERELICT),
            entry(war.id(),war.seed(),UniverseCatalog.Theme.DERELICT));
        for(var change:derelict.blocks()){
            require(!change.pos().equals(machine(derelictChunk)),"DERELICT protects unknown machines");
            require(!change.pos().equals(water(derelictChunk)),"DERELICT protects fluids");
            require(!change.state().is(Blocks.FIRE)&&!change.state().is(Blocks.NETHERRACK),"DERELICT does not acquire WAR fire scars");
        }
        rejectionFixtures(level,war);
        unevenFire(level,war);
        matureInvasion(level,war);
        gravesAndSupplies(level,war);
        ruinBuildings(level,war);
        System.out.println("PARALLEL_THEME_LOCAL_PLAN_PASS changes="+total+" supplies="+supplies);
        return expected;
    }

    private static void rejectionFixtures(ServerLevel level,UniverseCatalog.Entry entry) {
        var thin=new LevelChunk(level,new ChunkPos(0,0));
        for(int z=0;z<16;z++)for(int x=0;x<16;x++)set(thin,new BlockPos(x,GROUND,z),Blocks.GRASS_BLOCK.defaultBlockState());
        prime(thin);var scan=scan(thin,UniverseCatalog.Theme.WAR);
        require(!scan.solidGround(4,GROUND,4,5),"one-block cave roof is not valid excavation support");
        for(var change:ParallelThemeTerrain.plan(scan,entry).blocks())
            require(!(change.state().isAir()&&change.pos().getY()<=GROUND),"war plan never excavates a thin cave roof");

        var flooded=new LevelChunk(level,new ChunkPos(0,0));fixture(flooded);
        for(int z=0;z<16;z++)for(int x=0;x<16;x++)set(flooded,new BlockPos(x,GROUND+1,z),Blocks.WATER.defaultBlockState());
        prime(flooded);scan=scan(flooded,UniverseCatalog.Theme.WAR);
        for(var change:ParallelThemeTerrain.plan(scan,entry).blocks())
            require(!flooded.getBlockState(change.pos()).is(Blocks.WATER),"flooded ground never replaces water with battlefield terrain");
        var empty=new LevelChunk(level,new ChunkPos(0,0));prime(empty);
        var emptyPlan=ParallelThemeTerrain.plan(scan(empty,UniverseCatalog.Theme.WAR),entry);
        require(emptyPlan.blocks().isEmpty()&&emptyPlan.supplies().isEmpty(),"empty world-height columns do not create floating terrain");
    }

    private static void unevenFire(ServerLevel level,UniverseCatalog.Entry entry){
        var site=ParallelThemeTerrain.warSite(entry.id(),0,0);
        int x=site.x(10,-15),z=site.z(10,-15);
        var chunk=new LevelChunk(level,new ChunkPos(new BlockPos(x,GROUND,z)));fixture(chunk);
        // A one-block stone step invalidated beta2's flat 5x5 requirement, although
        // native fire can safely survive on netherrack beside this nonflammable step.
        set(chunk,new BlockPos(x+1,GROUND+1,z),Blocks.STONE.defaultBlockState());prime(chunk);
        var plan=ParallelThemeTerrain.plan(scan(chunk,UniverseCatalog.Theme.WAR),entry);
        require(plan.blocks().stream().anyMatch(c->c.state().is(Blocks.FIRE)),"uneven nonflammable ground still receives a supported flame");
        System.out.println("PARALLEL_THEME_UNEVEN_FIRE_PASS");
    }

    private static void matureInvasion(ServerLevel level,UniverseCatalog.Entry war){
        UniverseCatalog.Entry derelict=entry(war.id(),war.seed(),UniverseCatalog.Theme.DERELICT);
        boolean checked=false;
        for(int n=0;n<32&&!checked;n++){
            var chunk=new LevelChunk(level,new ChunkPos(8+n,8));fixture(chunk);
            int bx=chunk.getPos().getMinBlockX(),bz=chunk.getPos().getMinBlockZ();
            for(int z=0;z<16;z++)for(int x=0;x<16;x++)
                set(chunk,new BlockPos(bx+x,GROUND+5,bz+z),Blocks.STONE_BRICKS.defaultBlockState());
            prime(chunk);
            var plan=ParallelThemeTerrain.plan(scan(chunk,UniverseCatalog.Theme.DERELICT),derelict);
            var trunk=plan.blocks().stream().filter(c->c.pos().getY()==GROUND+5
                &&(c.state().is(Blocks.OAK_LOG)||c.state().is(Blocks.MUSHROOM_STEM))).findFirst();
            if(trunk.isEmpty())continue;
            var d=UniverseOptions.DEFAULTS;
            var ruinAll=new UniverseOptions(d.maxRetained(),d.maxMounted(),d.maxChunks(),d.borderRadius(),
                d.maxDiskGiB(),d.minimumFreeGiB(),d.gcGraceMinutes(),d.mirrorChance(),d.ordinaryRetention(),
                d.baseRetention(),0,d.extraOres(),1,1,d.decayChance(),d.decayLoss(),d.capture());
            var state=new CompoundTag();
            ParallelChunkRules.initialize(chunk,derelict,ruinAll,true,state);
            for(var change:plan.blocks())if(change.structural())
                require(chunk.getBlockState(change.pos()).equals(change.state()),"whole mature structures override cosmetic ruin holes during commit");
            checkProtected(chunk);
            BlockPos repaired=trunk.orElseThrow().pos();set(chunk,repaired,Blocks.GOLD_BLOCK.defaultBlockState());
            require(ParallelChunkRules.initialize(chunk,derelict,ruinAll,true,state).alreadyDone()
                &&chunk.getBlockState(repaired).is(Blocks.GOLD_BLOCK),"later player repair is never regrown through");
            checked=true;
        }
        require(checked,"bounded derelict fixture exercises actual roof-breaking mature plants");
        System.out.println("PARALLEL_THEME_MATURE_COMMIT_PASS");
    }

    private static void checkFire(ServerLevel level,CompoundTag expected){
        BlockPos fire=BlockPos.of(expected.getLong("Fire"));
        LevelChunk chunk=level.getChunk(fire.getX()>>4,fire.getZ()>>4);
        require(chunk.getBlockState(fire).is(Blocks.FIRE)&&chunk.getBlockState(fire.below()).is(Blocks.NETHERRACK),
            "published/saved theme retains fire with its netherrack support");
        // Run the real native fire tick, not just a planned-state assertion.
        ((net.minecraft.world.level.block.FireBlock)Blocks.FIRE).tick(chunk.getBlockState(fire),level,fire,level.random);
        require(chunk.getBlockState(fire).is(Blocks.FIRE),"native fire tick preserves the netherrack flame");
    }

    private static void gravesAndSupplies(ServerLevel level,UniverseCatalog.Entry war){
        boolean graveChecked=false,multipleChecked=false;
        // 4% sites and 50% buried supplies do not guarantee a hit in 160 regions.
        // Search deterministic candidates without loading world chunks; stop at coverage.
        for(int rx=0;rx<4096&&!(graveChecked&&multipleChecked);rx++){
            int rz=7;
            var grave=ParallelThemeTerrain.graveSite(war.id(),rx,rz);
            if(!graveChecked&&grave!=null&&grave.hasSupply()){
                var at=new ChunkPos(new BlockPos(grave.x(),GROUND,grave.z()));
                var chunk=new LevelChunk(level,at);flatFixture(chunk);
                var plan=ParallelThemeTerrain.plan(scan(chunk,UniverseCatalog.Theme.WAR),war);
                BlockPos buried=new BlockPos(grave.x(),GROUND-1,grave.z());
                if(plan.supplies().stream().noneMatch(b->b.pos().equals(buried)))continue;
                ParallelChunkRules.initialize(chunk,war,UniverseOptions.DEFAULTS,false,new CompoundTag());
                require(chunk.getBlockEntity(buried) instanceof RandomizableContainerBlockEntity,"grave cache is underground after actual initialization");
                require(!chunk.getBlockState(buried.above(2)).isAir(),"grave marker remains above its cache");
                checkSupply(chunk,buried);graveChecked=true;
            }
            if(!multipleChecked&&ParallelThemeTerrain.warSite(war.id(),rx,rz)!=null){
                int count=0,advanced=0;
                for(int dz=0;dz<4;dz++)for(int dx=0;dx<4;dx++){
                    var chunk=new LevelChunk(level,new ChunkPos(rx*4+dx,rz*4+dz));flatFixture(chunk);
                    var plan=ParallelThemeTerrain.plan(scan(chunk,UniverseCatalog.Theme.WAR),war);
                    count+=plan.supplies().size();
                }
                require(count<=10,"one ruin has at most nine caches plus an independent buried grave cache");
                multipleChecked=count>=2;
            }
        }
        require(graveChecked,"Fixture must exercise an accepted buried grave cache");
        require(multipleChecked,"Fixture must exercise an actual multiple-cache region");
        System.out.println("PARALLEL_THEME_GRAVES_MULTI_SUPPLIES_PASS");
    }

    private static void flatFixture(LevelChunk chunk){
        int bx=chunk.getPos().getMinBlockX(),bz=chunk.getPos().getMinBlockZ();
        for(int y=GROUND-5;y<=GROUND;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++)
            set(chunk,new BlockPos(bx+x,y,bz+z),(y==GROUND?Blocks.GRASS_BLOCK:Blocks.DIRT).defaultBlockState());
        prime(chunk);
    }

    private static CompletableFuture<Void> reopen(MinecraftServer server,CompoundTag expected,String label) {
        UUID id=expected.getUUID("Universe");
        var entry=entry(id,expected.getLong("Seed"),UniverseCatalog.Theme.WAR);
        try {
            var level=mount(server,entry,new MirrorSourceCapture(server.overworld(),directory(server,id)));
            return load(level,new ChunkPos(expected.getInt("ChunkX"),expected.getInt("ChunkZ"))).thenComposeAsync(chunk->{
                require(ParallelChunkState.state(chunk).getBoolean("complete"),"complete marker survives actual region save/reload");
                require(chunk.getBlockState(BlockPos.of(expected.getLong("Repair"))).is(Blocks.GOLD_BLOCK),"player repairs survive theme reload");
                BlockPos supply=BlockPos.of(expected.getLong("Supply"));checkProtected(chunk);
                checkFire((ServerLevel)chunk.getLevel(),expected);
                var barrel=(RandomizableContainerBlockEntity)chunk.getBlockEntity(supply);
                require(barrel!=null,"supply block entity survives region reload");
                boolean opening=!expected.getBoolean("SuppliesOpened");
                if(opening){
                    checkSupply(chunk,supply);
                    barrel.getItem(0);
                    require(!barrel.saveWithFullMetadata().contains("LootTable"),"Published ruin inventory is already materialized");
                    barrel.clearContent();barrel.setItem(0,new ItemStack(Items.GOLD_INGOT,23));
                    expected.putBoolean("SuppliesOpened",true);
                }else{
                    require(!barrel.saveWithFullMetadata().contains("LootTable"),"opened supply never restores its loot table");
                    require(barrel.getItem(0).is(Items.GOLD_INGOT)&&barrel.getItem(0).getCount()==23,"later player stock is not refilled or reduced again");
                }
                var result=ParallelChunkRules.initialize(chunk,entry,UniverseOptions.DEFAULTS,true,ParallelChunkState.state(chunk));
                require(result.alreadyDone()&&result.ruined()==0,"completed chunks never rerun theme generation");
                try{WorldMountAdapter.close(server,id);}catch(Exception failure){throw new RuntimeException(failure);}
                System.out.println("PARALLEL_THEME_"+label+"_PASS");
                return opening?reopen(server,expected,"OPENED_REMOUNT"):CompletableFuture.completedFuture(null);
            },server);
        }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
    }

    private static UUID activeUniverse(MinecraftServer server,String campaign) {
        for(int i=0;i<10000;i++){
            UUID id=UUID.nameUUIDFromBytes((campaign+":"+i).getBytes(StandardCharsets.UTF_8));
            if(Files.exists(directory(server,id)))continue;
            var site=ParallelThemeTerrain.warSite(id,0,0);if(site==null||ParallelRuinTerrain.warVariant(site)!=0)continue;
            // Choose an interior, unobstructed burn/supply position for the fixed fixture.
            int fireX=Math.floorMod(site.x(10,-15),16),fireZ=Math.floorMod(site.z(10,-15),16);
            int supplyX=Math.floorMod(site.x(-6,5),16),supplyZ=Math.floorMod(site.z(-6,5),16);
            if(fireX>=2&&fireX<=13&&fireZ>=3&&fireZ<=8&&supplyZ!=12
                    &&ParallelThemeTerrain.graveSite(id,0,0)==null
                    &&!(supplyX==14&&supplyZ==14)&&!(supplyX==1&&supplyZ==14))return id;
        }
        throw new AssertionError("bounded search found no active 4-percent site");
    }
    private static void ruinBuildings(ServerLevel level,UniverseCatalog.Entry war){
        var kinds=EnumSet.noneOf(ParallelRuinTerrain.Kind.class);
        for(int rx=-120;rx<=120&&kinds.size()<5;rx++)for(int rz=1;rz<=8&&kinds.size()<5;rz++)
            for(var theme:new UniverseCatalog.Theme[]{UniverseCatalog.Theme.WAR,UniverseCatalog.Theme.DERELICT}){
                var site=ParallelRuinTerrain.site(war.id(),theme,rx,rz);if(site==null||kinds.contains(site.kind()))continue;
                var chunk=new LevelChunk(level,new ChunkPos(site.x()>>4,site.z()>>4));flatFixture(chunk);
                var themed=entry(war.id(),war.seed(),theme);
                var plan=ParallelThemeTerrain.plan(scan(chunk,theme),themed);
                if(plan.fixtures().isEmpty())continue;
                ParallelChunkRules.initialize(chunk,themed,UniverseOptions.DEFAULTS,false,new CompoundTag());
                for(var supply:plan.supplies())checkSupply(chunk,supply.pos());
                for(var spawn:plan.fixtures())require(chunk.getBlockEntity(spawn.pos()) instanceof net.minecraft.world.level.block.entity.SpawnerBlockEntity,"Actual ruin commit installs spawner NBT");
                for(var change:plan.blocks())if(change.state().is(Blocks.TNT))require(chunk.getBlockState(change.pos()).is(Blocks.TNT),"Atomic trap bed is fully committed");
                kinds.add(site.kind());
            }
        require(kinds.size()==5,"All five buildings plus the regional trench commit successfully");
        System.out.println("BETA4_RUIN_BUILDINGS_COMMIT_PASS "+kinds);
    }
    private static UniverseCatalog.Entry entry(UUID id,long seed,UniverseCatalog.Theme theme) {
        return new UniverseCatalog.Entry(id,"THEME-PROBE",id,UniverseCatalog.Kind.MIRROR,seed,theme,
            UniverseCatalog.State.READY,false,false,0);
    }
    private static ServerLevel mount(MinecraftServer server,UniverseCatalog.Entry entry,MirrorSourceCapture capture)throws Exception {
        return WorldMountAdapter.mount(server,entry.id(),entry.seed(),directory(server,entry.id()),false,level->
            MirrorChunkPipeline.attach(level,entry,UniverseOptions.DEFAULTS,directory(server,entry.id()),capture,(pos,radius)->true));
    }
    private static CompletableFuture<LevelChunk> load(ServerLevel level,ChunkPos at) {
        return level.getChunkSource().getChunkFuture(at.x,at.z,ChunkStatus.FULL,true)
            .thenApply(value->(LevelChunk)value.left().orElseThrow(()->new AssertionError(value.right().orElseThrow().toString())));
    }
    private static Path directory(MinecraftServer server,UUID id) {
        return server.getWorldPath(LevelResource.ROOT).resolve("theme-probe").resolve(id.toString());
    }
    private static void fixture(LevelChunk chunk) {
        for(var pos:java.util.List.copyOf(chunk.getBlockEntitiesPos()))chunk.removeBlockEntity(pos);
        for(var section:chunk.getSections())if(!section.hasOnlyAir())
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++)section.setBlockState(x,y,z,Blocks.AIR.defaultBlockState());
        int bx=chunk.getPos().getMinBlockX(),bz=chunk.getPos().getMinBlockZ();
        for(int y=GROUND-5;y<=GROUND;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++)
            set(chunk,new BlockPos(bx+x,y,bz+z),(y==GROUND?Blocks.GRASS_BLOCK:Blocks.DIRT).defaultBlockState());
        for(int y=GROUND+1;y<=GROUND+5;y++)for(int x=3;x<=12;x++)
            set(chunk,new BlockPos(bx+x,y,bz+12),(y==GROUND+3?Blocks.GLASS:Blocks.STONE_BRICKS).defaultBlockState());
        BlockPos machine=machine(chunk);BlockState state=ModCompatibilityFixtures.PRIVATE_BLOCK.get().defaultBlockState();
        set(chunk,machine,state);
        var entity=new ModCompatibilityFixtures.PrivateMachine(machine,state);
        entity.payload.putString("NetworkBinding","theme-protection");entity.privateVault.putInt("OpaqueContents",37);
        chunk.setBlockEntity(entity);
        set(chunk,water(chunk),Blocks.WATER.defaultBlockState());prime(chunk);chunk.setUnsaved(true);
    }
    private static ParallelThemeScan scan(LevelChunk chunk,UniverseCatalog.Theme theme) {
        var result=new ParallelThemeScan(chunk,theme);
        for(int sectionIndex=0;sectionIndex<chunk.getSectionsCount();sectionIndex++){
            var section=chunk.getSection(sectionIndex);if(section.hasOnlyAir())continue;
            int baseY=chunk.getSectionYFromSectionIndex(sectionIndex)<<4;
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
                BlockState state=section.getBlockState(x,y,z);if(!state.isAir())
                    result.accept(chunk.getPos().getMinBlockX()+x,baseY+y,chunk.getPos().getMinBlockZ()+z,state,ParallelChunkRules.buildingMaterial(state));
            }
        }
        return result;
    }
    private static void checkSupply(LevelChunk chunk,BlockPos pos) {
        BlockEntity entity=chunk.getBlockEntity(pos);
        require(entity instanceof RandomizableContainerBlockEntity,"Supply is a real native container block entity");
        require(ParallelRuinLoot.owns(entity),"Source marker survives generation and reload");
        require(((net.minecraftforge.common.extensions.IForgeBlockEntity)entity).getPersistentData().getCompound(ParallelRuinLoot.KEY).getBoolean("complete"),"Inventory materialization is saved atomically");
        var box=(RandomizableContainerBlockEntity)entity;int filled=0;
        for(int slot=0;slot<box.getContainerSize();slot++)if(!box.getItem(slot).isEmpty())filled++;
        require(filled>=23&&filled<=27,"Generated ruin box is nearly full and exempt from ordinary/base reduction");
    }
    private static void checkProtected(LevelChunk chunk) {
        BlockEntity entity=chunk.getBlockEntity(machine(chunk));
        require(entity instanceof ModCompatibilityFixtures.PrivateMachine,"unknown machine remains in theme terrain");
        var saved=entity.saveWithFullMetadata();
        require(saved.getCompound("OpaqueMachineState").getString("NetworkBinding").equals("theme-protection"),"unknown binding NBT survives");
        require(saved.getCompound("PrivateVault").getInt("OpaqueContents")==37,"opaque private inventory survives");
        require(chunk.getBlockState(water(chunk)).is(Blocks.WATER),"theme keeps the water fixture");
    }
    private static BlockPos machine(LevelChunk chunk){return new BlockPos(chunk.getPos().getMinBlockX()+14,GROUND+1,chunk.getPos().getMinBlockZ()+14);}
    private static BlockPos water(LevelChunk chunk){return new BlockPos(chunk.getPos().getMinBlockX()+1,GROUND+1,chunk.getPos().getMinBlockZ()+14);}
    private static void prime(LevelChunk chunk){Heightmap.primeHeightmaps(chunk,EnumSet.allOf(Heightmap.Types.class));}
    private static void set(LevelChunk chunk,BlockPos pos,BlockState state){chunk.getSection(chunk.getSectionIndex(pos.getY())).setBlockState(pos.getX()&15,pos.getY()&15,pos.getZ()&15,state);}
    private static int loaded(ServerLevel level){int count=0;for(int z=-1;z<=4;z++)for(int x=-1;x<=4;x++)if(level.getChunkSource().getChunkNow(x,z)!=null)count++;return count;}
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
