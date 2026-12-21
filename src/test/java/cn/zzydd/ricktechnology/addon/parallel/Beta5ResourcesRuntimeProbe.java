package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelRuinTerrain;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeScan;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.extensions.IForgeBlockEntity;
import net.minecraftforge.items.wrapper.InvWrapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Separate Forge test mod: real T0 -> FULL mirror, lazy LootTable, persisted player edits,
 * registered profile rewards and controlled local ore/structure commits. No production hooks. */
public final class Beta5ResourcesRuntimeProbe {
    private static final ChunkPos AT=new ChunkPos(72,72);
    private static final BlockPos PLAYER=pos(1,200,1),UNCAPPED=pos(4,200,1),LATER_ORE=pos(14,200,14);
    private static final ResourceLocation LOOT=new ResourceLocation("parallel_world_probe:chests/provenance");
    private static final UniverseOptions POLICY=UniverseOptions.DEFAULTS;

    public static CompletableFuture<Void> run(MinecraftServer server)throws Exception{
        require(AddonConfig.universe().ordinaryRetention()==.8&&AddonConfig.universe().ordinaryContainerChance()==.9,
            "Disposable server must use beta5 natural defaults");
        profiles();
        String campaign=System.getProperty("parallel.themeId","beta5-resources");
        UUID id=UUID.nameUUIDFromBytes((campaign+":resources").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var directory=server.getWorldPath(LevelResource.ROOT).resolve("beta5-resources-probe").resolve(id.toString());
        Files.createDirectories(directory);
        Path marker=directory.resolve("expected.dat");
        var entry=entry(id,server.overworld().getSeed(),UniverseCatalog.Kind.MIRROR,UniverseCatalog.Theme.PRISTINE);
        var capture=new MirrorSourceCapture(server.overworld(),directory);
        if(Files.isRegularFile(marker)){
            var expected=NbtIo.readCompressed(marker.toFile());
            var level=mount(server,entry,directory,capture,false);
            return load(level).thenAcceptAsync(chunk->{
                checkSaved(chunk,entry,expected);
                PortableContainersRuntimeProbe.verifyMirrorFixture(chunk,server.overworld(),pos(14,200,1));
                try{ruins(level,entry,marker.getParent(),true);}
                catch(Exception failure){throw new RuntimeException(failure);}
                System.out.println("BETA5_RESOURCES_RESTART_PASS");
            },server).thenCompose(ignored->closeAfterCallbacks(server,id));
        }
        var nativeLevel=server.overworld();nativeLevel.getChunk(AT.x,AT.z);
        var player=barrel(nativeLevel,PLAYER);player.setItem(0,new ItemStack(Items.DIAMOND,64));
        player.setItem(1,new ItemStack(Items.IRON_INGOT,64));ContainerProvenance.player(player);
        var uncapped=barrel(nativeLevel,UNCAPPED);
        for(int slot=0;slot<5;slot++)uncapped.setItem(slot,new ItemStack(Items.IRON_INGOT,64));
        ContainerProvenance.player(uncapped);
        PortableContainersRuntimeProbe.placeMirrorFixture(nativeLevel,pos(14,200,1));
        for(int i=0;i<32;i++){
            var natural=barrel(nativeLevel,naturalPos(i));natural.setLootTable(LOOT,314L+i);
            require(natural.saveWithFullMetadata().contains("LootTable"),"Unopened natural fixture keeps its real lazy table");
        }
        return capture.freezeInitial(AT).thenComposeAsync(ignored->{
            try{return load(mount(server,entry,directory,capture,true));}
            catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server).thenAcceptAsync(chunk->{
            try{
                var target=(Container)chunk.getBlockEntity(PLAYER);var saved=new CompoundTag();
                int diamonds=count(target,Items.DIAMOND),iron=count(target,Items.IRON_INGOT);
                require(diamonds==8&&(iron==19||iron==20),"Mirror PLAYER stock caps diamonds after normal retention and leaves ordinary iron uncapped");
                require(count((Container)chunk.getBlockEntity(UNCAPPED),Items.IRON_INGOT)==96,"PLAYER 320 iron keeps 96 without natural cap");
                saved.putInt("diamonds",diamonds);saved.putInt("iron",iron);
                int survived=0;
                for(int i=0;i<32;i++){
                    var at=naturalPos(i);var box=(BarrelBlockEntity)chunk.getBlockEntity(at);
                    require(box.saveWithFullMetadata().contains("LootTable"),"Lazy source is not filled before publication");
                    long salt=id.getMostSignificantBits()^id.getLeastSignificantBits()^at.asLong()^0x41C64E6DL;
                    int expected=new Random(salt).nextDouble()<.9?16:0;
                    require(count(box,Items.DIAMOND)==expected,"Real lazy natural contents use 90% presence and 80% quantity");
                    require(ContainerProvenance.origin(box)==ContainerProvenance.Origin.NATURAL,"Opening does not promote natural provenance");
                    if(expected>0)survived++;
                }
                require(survived>20,"Fixed 32-box natural fixture preserves exploration stock");
                var edited=(BarrelBlockEntity)chunk.getBlockEntity(naturalPos(0));edited.clearContent();
                new InvWrapper(edited).insertItem(0,new ItemStack(Items.GOLD_INGOT,23),false);
                require(ContainerProvenance.origin(edited)==ContainerProvenance.Origin.PLAYER,"Actual insertion still promotes source");
                chunk.setBlockState(LATER_ORE,Blocks.DIAMOND_ORE.defaultBlockState(),false);
                require(ParallelChunkRules.initialize(chunk,entry,POLICY,true,ParallelChunkState.state(chunk)).alreadyDone(),"Completed mirror never reapplies new policy");
                checkSaved(chunk,entry,saved);
                require(count(player,Items.DIAMOND)==64&&count(player,Items.IRON_INGOT)==64,"Native source inventory is unchanged");
                PortableContainersRuntimeProbe.verifyMirrorFixture(chunk,nativeLevel,pos(14,200,1));
                ores((ServerLevel)chunk.getLevel(),entry);
                ruins((ServerLevel)chunk.getLevel(),entry,directory,false);
                NbtIo.writeCompressed(saved,marker.toFile());
                System.out.println("BETA5_RESOURCES_INITIAL_PASS player="+diamonds+"/"+iron+" naturalSurvived="+survived+"/32 uncapped=96");
            }catch(Exception failure){throw new RuntimeException(failure);}
        },server).thenCompose(ignored->closeAfterCallbacks(server,id));
    }

    private static CompletableFuture<Void> closeAfterCallbacks(MinecraftServer server,UUID id){
        var done=new CompletableFuture<Void>();
        // Loading native chunk block entities can queue POI work even without probe edits.
        // Let already-queued server callbacks run before closing this disposable world's I/O.
        server.tell(new net.minecraft.server.TickTask(server.getTickCount(),()->{
            try{WorldMountAdapter.close(server,id);done.complete(null);}
            catch(Exception failure){done.completeExceptionally(failure);}
        }));
        return done;
    }

    private static void checkSaved(LevelChunk chunk,UniverseCatalog.Entry entry,CompoundTag saved){
        require(ParallelChunkState.state(chunk).getBoolean("complete"),"Real chunk completion persists");
        var player=(Container)chunk.getBlockEntity(PLAYER);
        require(count(player,Items.DIAMOND)==saved.getInt("diamonds")&&count(player,Items.IRON_INGOT)==saved.getInt("iron"),"PLAYER not reduced again after reload");
        var edited=(BarrelBlockEntity)chunk.getBlockEntity(naturalPos(0));
        require(count(edited,Items.GOLD_INGOT)==23&&ContainerProvenance.origin(edited)==ContainerProvenance.Origin.PLAYER,"Post-generation stock and provenance persist");
        require(chunk.getBlockState(LATER_ORE).is(Blocks.DIAMOND_ORE),"Later ore survives completed chunk reload");
        require(ParallelChunkRules.initialize(chunk,entry,POLICY,true,ParallelChunkState.state(chunk)).alreadyDone(),"No reprocessing of complete chunks");
    }

    private static void ores(ServerLevel level,UniverseCatalog.Entry basis){
        int[] kept=new int[3];int index=0;
        for(var kind:UniverseCatalog.Kind.values()){
            int previous=-1;
            for(var theme:UniverseCatalog.Theme.values()){
                var chunk=new LevelChunk(level,new ChunkPos(300,300));
                for(int y=16;y<24;y++)for(int z=0;z<8;z++)for(int x=0;x<8;x++)set(chunk,new BlockPos(4800+x,y,4800+z),Blocks.DIAMOND_ORE.defaultBlockState());
                var state=new CompoundTag();
                var result=ParallelChunkRules.initialize(chunk,entry(basis.id(),basis.seed(),kind,theme),POLICY,kind==UniverseCatalog.Kind.MIRROR,state);
                int remaining=512-result.oreRemoved();require(remaining>0&&remaining<512,"Loaded Forge ore tag participates");
                require(previous<0||remaining==previous,"Changing theme cannot change mineral copy policy");previous=remaining;
                require(ParallelChunkRules.initialize(chunk,entry(basis.id(),basis.seed(),kind,theme),POLICY,true,state).alreadyDone(),"Dense cell only processed once");
            }
            kept[index++]=previous;
        }
        require(kept[0]<kept[1]&&kept[1]<kept[2],"Mirror < fresh < different ore retention");
        System.out.println("BETA5_ORE_ORIGINS_PASS retained="+Arrays.toString(kept)+" of512 themeIndependent=true");
    }

    private static void profiles()throws Exception{
        var method=ParallelRuinLoot.class.getDeclaredMethod("materialize",RandomizableContainerBlockEntity.class,double.class);method.setAccessible(true);
        Set<Item> crystals=Set.of(cn.zzydd.mcmod.rick_technology.registry.ModItems.AETHER_CRYSTAL.get(),
            cn.zzydd.mcmod.rick_technology.registry.ModItems.SUB_AETHER_CRYSTAL.get(),cn.zzydd.mcmod.rick_technology.registry.ModItems.SUPER_AETHER_CRYSTAL.get());
        Set<Item> seen=new HashSet<>();int rareBoxes=0;
        for(int sample=0;sample<128;sample++){
            long seed=ParallelThemeTerrain.mix(sample);boolean expected=RandomSource.create(seed).nextDouble()<.05;
            if(expected)rareBoxes++;
            for(var profile:ParallelRuinLootProfile.values()){
                var box=new BarrelBlockEntity(BlockPos.ZERO,Blocks.BARREL.defaultBlockState());ParallelRuinLoot.prepare(box,seed,profile);
                require((Boolean)method.invoke(null,box,.05),"One materialization");
                var state=((IForgeBlockEntity)box).getPersistentData().getCompound(ParallelRuinLoot.KEY);
                require(state.getBoolean("rare")==expected,"All profiles share exactly the same per-seed rare gate");
                var before=box.saveWithFullMetadata();require(!(Boolean)method.invoke(null,box,1D)&&before.equals(box.saveWithFullMetadata()),"Config changes cannot reroll complete boxes");
                var forced=new BarrelBlockEntity(BlockPos.ZERO,Blocks.BARREL.defaultBlockState());ParallelRuinLoot.prepare(forced,seed,profile);
                method.invoke(null,forced,1D);int occupied=0,discs=0;
                for(int slot=0;slot<forced.getContainerSize();slot++){
                    var stack=forced.getItem(slot);if(stack.isEmpty())continue;occupied++;
                    require(stack.getCount()<=45&&stack.getCount()<=stack.getMaxStackSize(),"Native/common caps");
                    if(crystals.contains(stack.getItem())){seen.add(stack.getItem());require(stack.getCount()<=25,"Crystal rare cap");}
                    if(stack.is(ItemTags.MUSIC_DISCS))discs++;
                    require(stack.getTag()==null||!stack.getTag().contains(ParallelRuinLoot.KEY),"No item return-exemption tag");
                }
                require(occupied>=23&&occupied<=27&&discs<=2,"Shared slot budget and disc cap");
                var clone=new BarrelBlockEntity(BlockPos.ZERO,Blocks.BARREL.defaultBlockState());ParallelRuinLoot.prepare(clone,seed,profile);method.invoke(null,clone,1D);
                require(forced.saveWithFullMetadata().equals(clone.saveWithFullMetadata()),"Same seed and profile deterministic with real registries");
            }
        }
        require(seen.containsAll(crystals),"All three actual private-base crystal items are reachable");
        rewardSlots();
        System.out.println("BETA5_PROFILE_REGISTRIES_PASS profiles="+ParallelRuinLootProfile.values().length+" seeds=128 rareSeeds="+rareBoxes);
    }

    private static void rewardSlots()throws Exception{
        var method=ParallelRuinLoot.class.getDeclaredMethod("contents",int.class,RandomSource.class,boolean.class,
            ParallelRuinLootProfile.class,ItemStack.class);method.setAccessible(true);
        var gun=new ItemStack(cn.zzydd.mcmod.rick_technology.registry.ModItems.RICK_PORTAL_GUN.get());
        int protectedIron=0;
        for(long seed=0;seed<256;seed++){
            var original=(List<ItemStack>)method.invoke(null,27,RandomSource.create(seed),true,ParallelRuinLootProfile.WAR_GRAVE,ItemStack.EMPTY);
            var rewarded=(List<ItemStack>)method.invoke(null,27,RandomSource.create(seed),true,ParallelRuinLootProfile.WAR_GRAVE,gun);
            int changed=0;
            for(int slot=0;slot<27;slot++){
                var before=original.get(slot);var after=rewarded.get(slot);
                // Grave common iron is exactly one; two iron can only have come from a rare slot.
                if(before.is(Items.IRON_INGOT)&&before.getCount()==2){
                    require(ItemStack.matches(before,after),"Independent green reward never replaces rare iron");protectedIron++;
                }
                if(!ItemStack.matches(before,after)){
                    require(!before.isEmpty()&&after.is(gun.getItem()),"Reward replaces exactly one occupied common slot");changed++;
                }
            }
            require(changed==1,"Green reward preserves total occupied slots");
        }
        require(protectedIron>0,"Rare/common iron overlap fixture exercised");
        System.out.println("BETA5_GREEN_REWARD_SLOTS_PASS protectedRareIron="+protectedIron);
    }

    private static void ruins(ServerLevel level,UniverseCatalog.Entry basis,Path directory,boolean restart)throws Exception{
        if(restart){
            for(var kind:ParallelRuinTerrain.Kind.values()){
                var data=NbtIo.readCompressed(directory.resolve(kind.name()+".dat").toFile());
                var restored=new BarrelBlockEntity(BlockPos.ZERO,Blocks.BARREL.defaultBlockState());restored.load(data);
                require(!ParallelRuinLoot.materialize(restored),"Real ruin profile and completion survive a new JVM");
                require(((IForgeBlockEntity)restored).getPersistentData().getCompound(ParallelRuinLoot.KEY).getString("loot_profile").equals(profile(kind).id()),"Saved structure profile persists");
            }
            return;
        }
        var kinds=EnumSet.noneOf(ParallelRuinTerrain.Kind.class);
        for(int rx=-120;rx<=120&&kinds.size()<5;rx++)for(int rz=1;rz<=8&&kinds.size()<5;rz++)
            for(var theme:new UniverseCatalog.Theme[]{UniverseCatalog.Theme.WAR,UniverseCatalog.Theme.DERELICT}){
                var site=ParallelRuinTerrain.site(basis.id(),theme,rx,rz);if(site==null||kinds.contains(site.kind()))continue;
                if(theme==UniverseCatalog.Theme.WAR&&ParallelThemeTerrain.graveSite(basis.id(),rx,rz)!=null)continue;
                var chunk=new LevelChunk(level,new ChunkPos(site.x()>>4,site.z()>>4));
                for(int y=194;y<=200;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++)set(chunk,new BlockPos(chunk.getPos().getMinBlockX()+x,y,chunk.getPos().getMinBlockZ()+z),Blocks.STONE.defaultBlockState());
                Heightmap.primeHeightmaps(chunk,EnumSet.allOf(Heightmap.Types.class));
                var entry=entry(basis.id(),basis.seed(),basis.kind(),theme);
                var plan=ParallelThemeTerrain.plan(new ParallelThemeScan(chunk,theme),entry);if(plan.supplies().isEmpty())continue;
                var state=new CompoundTag();ParallelChunkRules.initialize(chunk,entry,POLICY,false,state);
                for(var supply:plan.supplies()){
                    var box=(RandomizableContainerBlockEntity)chunk.getBlockEntity(supply.pos());
                    require(ParallelRuinLoot.owns(box)&&supply.profile()==profile(site.kind()),"Actual structure commit chooses correct profile");
                    var data=((IForgeBlockEntity)box).getPersistentData().getCompound(ParallelRuinLoot.KEY);
                    require(data.getString("loot_profile").equals(profile(site.kind()).id())&&data.getBoolean("complete")&&data.contains("rare"),"Profile/rare/completion saved together");
                    var items=new ArrayList<ItemStack>();for(int slot=0;slot<box.getContainerSize();slot++)items.add(box.getItem(slot).copy());
                    var returned=InventorySnapshot.capture(items).decay(InventorySnapshot.capture(List.of()),17,1,.2);
                    require(!returned.receipts().isEmpty(),"New exclusive ruin goods still undergo return net-addition decay");
                    NbtIo.writeCompressed(box.saveWithFullMetadata(),directory.resolve(site.kind().name()+".dat").toFile());
                }
                kinds.add(site.kind());
            }
        require(kinds.size()==5,"All building profiles pass actual chunk commit");
        System.out.println("BETA5_RUIN_COMMIT_PASS "+kinds+" returnDecay=true");
    }
    private static ParallelRuinLootProfile profile(ParallelRuinTerrain.Kind kind){return switch(kind){
        case ARTILLERY->ParallelRuinLootProfile.WAR_ARTILLERY;case OUTPOST->ParallelRuinLootProfile.WAR_OUTPOST;
        case LABORATORY->ParallelRuinLootProfile.DERELICT_LABORATORY;case GREENHOUSE->ParallelRuinLootProfile.DERELICT_GREENHOUSE;case ARCHIVE->ParallelRuinLootProfile.DERELICT_ARCHIVE;
    };}
    private static void set(LevelChunk chunk,BlockPos pos,net.minecraft.world.level.block.state.BlockState state){chunk.getSection(chunk.getSectionIndex(pos.getY())).setBlockState(pos.getX()&15,pos.getY()&15,pos.getZ()&15,state);}
    private static BarrelBlockEntity barrel(ServerLevel level,BlockPos pos){level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());level.setBlockAndUpdate(pos,Blocks.BARREL.defaultBlockState());return (BarrelBlockEntity)level.getBlockEntity(pos);}
    private static int count(Container container,Item item){int count=0;for(int slot=0;slot<container.getContainerSize();slot++)if(container.getItem(slot).is(item))count+=container.getItem(slot).getCount();return count;}
    private static BlockPos pos(int x,int y,int z){return new BlockPos(AT.getMinBlockX()+x,y,AT.getMinBlockZ()+z);}
    private static BlockPos naturalPos(int i){return pos(1+i%8,204,1+i/8);}
    private static UniverseCatalog.Entry entry(UUID id,long seed,UniverseCatalog.Kind kind,UniverseCatalog.Theme theme){return new UniverseCatalog.Entry(id,"BETA5-RESOURCES",id,kind,seed,theme,UniverseCatalog.State.READY,false,false,0);}
    private static ServerLevel mount(MinecraftServer server,UniverseCatalog.Entry entry,Path directory,MirrorSourceCapture capture,boolean create)throws Exception{
        return WorldMountAdapter.mount(server,entry.id(),entry.seed(),directory,create,level->MirrorChunkPipeline.attach(level,entry,POLICY,directory,capture,(pos,radius)->true));
    }
    private static CompletableFuture<LevelChunk> load(ServerLevel level){return level.getChunkSource().getChunkFuture(AT.x,AT.z,ChunkStatus.FULL,true).thenApplyAsync(value->(LevelChunk)value.left().orElseThrow(),level.getServer());}
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
