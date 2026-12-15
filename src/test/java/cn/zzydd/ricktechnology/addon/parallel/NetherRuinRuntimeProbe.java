package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.parallel.nether.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.commands.CommandSource;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Invoke on the disposable Forge probe's server thread, once for a newly mounted WAR
 * Nether and once for DERELICT. This tests real registries/sections/ForgeData/native
 * StructureStart serialization; checkpoint files also support a second JVM invocation.
 * It is NOT by itself a natural-terrain async-pipeline or multiplayer acceptance test. */
public final class NetherRuinRuntimeProbe {
    private NetherRuinRuntimeProbe(){}
    public static CompletableFuture<Void> run(net.minecraft.server.MinecraftServer server) {
        var runtime=UniverseRuntime.get(server);
        Path root=server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
            .resolve("beta6-nether-probe");
        CompletableFuture<Void> chain=CompletableFuture.completedFuture(null);
        for(var theme:List.of(UniverseCatalog.Theme.WAR,UniverseCatalog.Theme.DERELICT)) {
            chain=chain.thenComposeAsync(ignored->{
                try {
                    Files.createDirectories(root);
                    Path identity=root.resolve(theme.name()+".dat");
                    UniverseCatalog.Entry entry;
                    if(Files.isRegularFile(identity))entry=Objects.requireNonNull(runtime.catalog().get(NbtIo.readCompressed(identity.toFile()).getUUID("id")));
                    else {
                        entry=runtime.catalog().create(UUID.randomUUID(),UniverseCatalog.Kind.SAME_SEED_FRESH,
                            server.overworld().getSeed(),theme,1000);
                        runtime.catalog().manage(entry.id(),entry.revision(),"LOCK");
                        var tag=new CompoundTag();tag.putUUID("id",entry.id());NbtIo.writeCompressed(tag,identity.toFile());
                        server.overworld().getDataStorage().save();
                    }
                    var target=entry;
                    return runtime.prepare(entry.id(),UniverseDimension.NETHER,new ChunkPos(0,0)).thenComposeAsync(level->{
                        try{run(level,target,root.resolve(theme.name()));return natural(level,target);}
                        catch(Exception failure){return CompletableFuture.failedFuture(failure);}
                    },server);
                }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
            },server);
        }
        return chain;
    }
    private static CompletableFuture<Void> natural(ServerLevel level,UniverseCatalog.Entry entry) {
        NetherRuinPlanner.Site selected=null;
        // Bounded pure planning only. These regions are separate from the controlled fixture sites.
        for(int z=100;z<108&&selected==null;z++)for(int x=100;x<108&&selected==null;x++)
            selected=NetherRuinPlanner.site(entry,x,z);
        if(selected==null)return CompletableFuture.failedFuture(new AssertionError("No planned natural test candidate"));
        var site=selected;
        CompletableFuture<Void> chain=CompletableFuture.completedFuture(null);
        for(ChunkPos pos:site.chunks())chain=chain.thenComposeAsync(ignored->
            level.getChunkSource().getChunkFuture(pos.x,pos.z,net.minecraft.world.level.chunk.ChunkStatus.FULL,true)
                .thenAccept(result->{if(result.left().isEmpty())throw new AssertionError("Natural site FULL refused "+result);}),level.getServer());
        return chain.thenRunAsync(()->{
            var decision=ParallelNetherRuins.prepared(level,entry,site.anchor());
            require(decision!=null&&decision.site().equals(site),"native async whole-footprint decision");
            int containers=0;
            for(ChunkPos pos:site.chunks()) {
                var chunk=level.getChunkSource().getChunkNow(pos.x,pos.z);
                require(chunk!=null&&ParallelChunkState.state(chunk).getBoolean("complete"),"natural FULL completion");
                if(decision.accepted())require(ParallelChunkState.state(chunk).contains(ParallelNetherRuins.SLICE_DONE),
                    "every accepted natural slice committed");
                for(var be:chunk.getBlockEntities().values())if(ParallelRuinLoot.owns(be))containers++;
            }
            require(containers==(decision.accepted()?2:0),"all-or-nothing natural structure with two containers");
            System.out.println("NETHER_RUIN_NATURAL_PIPELINE_PASS theme="+entry.theme()+" kind="+site.kind()
                +" chunks="+site.chunks().size()+" accepted="+decision.accepted()+" containers="+containers);
        },level.getServer());
    }
    public static void run(ServerLevel level,UniverseCatalog.Entry entry,Path checkpoint)throws Exception{
        require(level.getServer().isSameThread()&&UniverseDimension.of(level)==UniverseDimension.NETHER,"owned Nether server thread");
        require(!entry.traits().isLegacy()&&entry.theme()!=UniverseCatalog.Theme.PRISTINE,"new themed universe");
        Files.createDirectories(checkpoint);
        books();rewards();
        for(var kind:NetherRuinKind.values())if(kind.theme()==entry.theme()){
            var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
            require(registry.containsKey(kind.id()),"native structure registry "+kind);
            Path file=checkpoint.resolve(kind.name()+".dat");
            if(Files.exists(file)){reload(level,NbtIo.readCompressed(file.toFile()));continue;}
            NetherRuinPlanner.Site site=null;
            search:for(int rz=-8;rz<=8;rz++)for(int rx=-8;rx<=8;rx++){
                var candidate=NetherRuinPlanner.site(entry,rx,rz);
                if(candidate!=null&&candidate.kind()==kind){site=candidate;break search;}
            }
            require(site!=null,"bounded candidate "+kind);
            var chunks=new LinkedHashMap<ChunkPos,LevelChunk>();
            var ledger=NetherRuinLedger.get(level);var survey=ledger.survey(site);
            for(var at:site.chunks()){
                var chunk=new LevelChunk(level,at);flat(chunk);chunks.put(at,chunk);
                int loaded=level.getChunkSource().getLoadedChunksCount();
                var sample=NetherRuinPlanner.sample(site,chunk);
                require(sample.equals(NetherRuinPlanner.sample(site,new ImposterProtoChunk(chunk,false))),"mirrored FULL wrapper samples identical sections");
                require(loaded==level.getChunkSource().getLoadedChunksCount(),"survey does not load any chunk");
                survey.submit(at,sample);
            }
            ledger.setDirty();var decision=survey.decision();require(decision.accepted(),"flat full-footprint acceptance");
            var order=new ArrayList<>(chunks.values());Collections.reverse(order);
            for(var chunk:order){
                var state=ParallelChunkState.state(chunk);
                require(ParallelNetherRuins.prepared(level,entry,chunk.getPos()).equals(decision),"prepared decision seam");
                require(ParallelNetherRuins.commit(chunk,entry,state,decision,1)>0,"real slice write");
                var before=inventorySnapshot(chunk);
                require(ParallelNetherRuins.commit(chunk,entry,state,decision,0)==0,"slice retry does not write");
                require(before.equals(inventorySnapshot(chunk)),"retry does not reroll");
                state.putBoolean("complete",true);
                require(ParallelNetherRuins.commit(chunk,entry,state,decision,0)==0,"complete marker forbids refill");
            }
            var structure=registry.getOrThrow(ResourceKey.create(Registries.STRUCTURE,kind.id()));
            int starts=0,containers=0,scrap=0;
            var saved=new CompoundTag();saved.put("survey",survey.save());var savedBoxes=new ListTag();
            for(var chunk:chunks.values()){
                require(chunk.getReferencesForStructure(structure).contains(site.anchor().toLong()),"anchor references in each slice");
                var start=chunk.getStartForStructure(structure);
                if(start!=null&&start.isValid()){
                    starts++;require(chunk.getPos().equals(site.anchor()),"only the anchor owns the native start");
                    require(start.getBoundingBox().equals(site.bounds(decision.floorY())),"actual full footprint, not single chunk");
                    var context=StructurePieceSerializationContext.fromLevel(level);
                    saved.put("start",start.createTag(context,chunk.getPos()));
                }
                for(var blockEntity:chunk.getBlockEntities().values())if(blockEntity instanceof BarrelBlockEntity barrel){
                    containers++;scrap+=scrap(barrel);
                    require(ParallelRuinLoot.owns(barrel),"exclusive ruin provenance");
                    var box=barrel.saveWithFullMetadata();savedBoxes.add(box);
                    var marker=box.getCompound("ForgeData").getCompound(ParallelRuinLoot.KEY);
                    require(marker.getBoolean("complete")&&marker.getBoolean("rare"),"real forced rare gate and completion");
                    require(marker.getLong("structure_seed")==site.seed(),"structure seed persisted");
                    require(marker.getInt("scrap_container")==site.scrapContainer(),"fixed structural winner");
                }
                for(var change:NetherRuinBlueprint.slice(site,decision.floorY(),chunk.getPos()).blocks())
                    require(chunk.getBlockState(change.pos()).equals(change.state()),"actual committed block");
            }
            require(starts==1&&containers==2&&scrap==(site.scrapContainer()<0?0:1),"one start, two containers, at most one scrap");
            saved.put("boxes",savedBoxes);NbtIo.writeCompressed(saved,file.toFile());reload(level,saved);
            System.out.println("NETHER_RUIN_CONTROLLED_PLACEMENT_PASS "+kind+" chunks="+chunks.size()+" containers="+containers+" scrap="+scrap);
        }
    }
    /** Optional real natural-terrain /locate phase, awaited by the parent probe runner.
     * It uses the actual command dispatcher, native tickets and FULL pipeline, and fails
     * unless the returned point belongs to a committed native start in this same Nether. */
    public static CompletableFuture<BlockPos> locate(ServerLevel level,BlockPos origin,NetherRuinKind kind){
        var capture=new LocateCapture();
        var source=level.getServer().createCommandSourceStack().withLevel(level).withSource(capture)
            .withPosition(net.minecraft.world.phys.Vec3.atCenterOf(origin));
        try{level.getServer().getCommands().getDispatcher().execute("locate structure "+kind.id(),source);}
        catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        return capture.result.thenApply(pos->{
            var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
            require(chunk!=null&&ParallelChunkState.state(chunk).getBoolean("complete"),"locate returns a published complete target");
            var structure=level.registryAccess().registryOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE,kind.id()));
            var start=chunk.getStartForStructure(structure);
            require(start!=null&&start.isValid()&&!start.getPieces().isEmpty()
                &&start.getPieces().get(0).getLocatorPosition().equals(pos),"locate returned actual native start, not planned coordinates");
            System.out.println("NETHER_RUIN_NATIVE_LOCATE_PASS "+kind+" "+pos);return pos;
        });
    }
    private static final class LocateCapture implements CommandSource{
        final CompletableFuture<BlockPos> result=new CompletableFuture<>();
        public boolean acceptsSuccess(){return true;}
        public boolean acceptsFailure(){return true;}
        public boolean shouldInformAdmins(){return false;}
        public void sendSystemMessage(Component message){
            for(var sibling:message.getSiblings())sendSystemMessage(sibling);
            if(!(message.getContents() instanceof TranslatableContents text))return;
            if(text.getKey().equals("commands.locate.structure.success")){
                var coordinate=(Component)text.getArgs()[1];
                String[] parts=coordinate.getStyle().getClickEvent().getValue().split(" ");
                result.complete(new BlockPos(Integer.parseInt(parts[2]),Integer.parseInt(parts[3]),Integer.parseInt(parts[4])));
            }else if(text.getKey().startsWith("message.rick_technology_addon.locate.")&&!text.getKey().endsWith(".searching"))
                result.completeExceptionally(new AssertionError(message.getString()));
        }
    }
    private static void books()throws Exception{
        var allowed=Enchantment.class.getMethod("isAllowedOnBooks");
        var pool=RuinEnchantmentBooks.pool();
        var expected=new ArrayList<Enchantment>();
        for(var enchantment:BuiltInRegistries.ENCHANTMENT)
            if(enchantment.isDiscoverable()&&(boolean)allowed.invoke(enchantment)&&enchantment.getMinLevel()<=1&&enchantment.getMaxLevel()>=1)
                expected.add(enchantment);
        expected.sort(Comparator.comparing(e->BuiltInRegistries.ENCHANTMENT.getKey(e).toString()));
        require(pool.equals(expected),"real loaded registry/Forge book veto/stable ID cache");
        if(!pool.isEmpty())for(int i=0;i<512;i++){
            var enchantments=EnchantmentHelper.getEnchantments(RuinEnchantmentBooks.draw(RandomSource.create(i)));
            require(enchantments.size()==1&&enchantments.values().iterator().next()==1,"exactly one legal level-I enchantment");
        }
        require(RuinEnchantmentBooks.pool()==pool,"draws reuse the cache");
        System.out.println("NETHER_RUIN_REGISTERED_BOOKS_PASS candidates="+pool.size());
    }
    @SuppressWarnings("unchecked")
    private static java.util.List<ItemStack> roll(long seed,ParallelRuinLootProfile profile,boolean rewards)throws Exception {
        Class<?>[] types=rewards?new Class<?>[]{int.class,RandomSource.class,boolean.class,ParallelRuinLootProfile.class,ItemStack.class,boolean.class}
            :new Class<?>[]{int.class,RandomSource.class,boolean.class,ParallelRuinLootProfile.class};
        var method=ParallelRuinLoot.class.getDeclaredMethod("contents",types);method.setAccessible(true);
        return (java.util.List<ItemStack>)method.invoke(null,rewards?
            new Object[]{27,RandomSource.create(seed),true,profile,new ItemStack(Items.STICK),true}:
            new Object[]{27,RandomSource.create(seed),true,profile});
    }
    private static void rewards()throws Exception{
        for(var kind:NetherRuinKind.values())for(long seed=0;seed<256;seed++){
            var baseline=roll(seed,kind.profile(),false);
            var rewards=roll(seed,kind.profile(),true);
            int replaced=0;
            for(int i=0;i<27;i++)if(!ItemStack.matches(baseline.get(i),rewards.get(i))){
                var item=baseline.get(i).getItem();
                require(kind.profile().common().stream().anyMatch(s->s.item()==item),"replacement cannot touch a rare slot");
                replaced++;
            }
            require(replaced==2,"gun/scrap replace different ordinary slots");
            // Prepare ordinal 1 before ordinal 0, then simulate saved-but-unopened reload.
            int winner=ParallelRuinLoot.scrapContainer(seed,.30),total=0;
            for(int ordinal:new int[]{1,0}){
                var barrel=new BarrelBlockEntity(new BlockPos(ordinal,64,0),Blocks.BARREL.defaultBlockState());
                ParallelRuinLoot.prepareNether(barrel,seed*2+ordinal,kind.profile(),seed,ordinal,winner);
                var unopened=barrel.saveWithFullMetadata();
                var restored=new BarrelBlockEntity(barrel.getBlockPos(),barrel.getBlockState());restored.load(unopened);
                ParallelRuinLoot.prepareNether(restored,9999,kind.profile(),9999,ordinal,winner==0?1:0);
                require(restored.saveWithFullMetadata().equals(unopened),"prepare never redraws a saved winner");
                require(ParallelRuinLoot.materialize(restored,0),"first materialization");
                total+=scrap(restored);var complete=restored.saveWithFullMetadata();
                require(!ParallelRuinLoot.materialize(restored,1)&&complete.equals(restored.saveWithFullMetadata()),"filled inventory never refreshes");
            }
            require(total==(winner<0?0:1),"exactly one independently awarded fragment across reversed boxes");
        }
        System.out.println("NETHER_RUIN_REWARD_ORDER_RARE_PROTECTION_PASS");
    }
    private static void reload(ServerLevel level,CompoundTag saved){
        var survey=NetherRuinSurvey.load(saved.getCompound("survey"));var decision=survey.decision();
        require(decision.accepted(),"saved accepted survey");
        var context=StructurePieceSerializationContext.fromLevel(level);
        var start=StructureStart.loadStaticStart(context,saved.getCompound("start"),survey.site().seed());
        require(start!=null&&start.isValid()&&start.getBoundingBox().equals(survey.site().bounds(decision.floorY())),"native start codec/restart");
        var boxes=saved.getList("boxes",Tag.TAG_COMPOUND);int total=0;
        require(boxes.size()==2,"two persisted boxes");
        for(int i=0;i<boxes.size();i++){
            var tag=boxes.getCompound(i);
            var pos=new BlockPos(tag.getInt("x"),tag.getInt("y"),tag.getInt("z"));
            var barrel=new BarrelBlockEntity(pos,Blocks.BARREL.defaultBlockState());barrel.load(tag);
            var before=barrel.saveWithFullMetadata();
            require(!ParallelRuinLoot.materialize(barrel,0),"restart never rerolls old inventory");
            require(before.equals(barrel.saveWithFullMetadata()),"restart inventory stable");total+=scrap(barrel);
        }
        require(total==(survey.site().scrapContainer()<0?0:1),"restart fragment winner stable");
        System.out.println("NETHER_RUIN_CONTROLLED_RESTART_PASS "+survey.site().kind());
    }
    private static int scrap(BarrelBlockEntity barrel){
        int count=0;for(int i=0;i<barrel.getContainerSize();i++)if(barrel.getItem(i).is(Items.NETHERITE_SCRAP))count+=barrel.getItem(i).getCount();return count;
    }
    private static CompoundTag inventorySnapshot(LevelChunk chunk){
        var data=new CompoundTag();
        chunk.getBlockEntities().forEach((pos,entity)->data.put(pos.toShortString(),entity.saveWithFullMetadata()));return data;
    }
    private static void flat(LevelChunk chunk){
        for(int y=0;y<=62;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++)
            chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x,y&15,z,Blocks.NETHERRACK.defaultBlockState());
    }
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
