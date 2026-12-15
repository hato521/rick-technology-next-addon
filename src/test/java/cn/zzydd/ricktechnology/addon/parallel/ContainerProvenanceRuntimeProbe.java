package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.items.wrapper.InvWrapper;
import net.minecraftforge.items.wrapper.SidedInvWrapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Disposable real-Forge probe. Calls actual GUI, hopper, Forge wrappers, placement and T0/FULL
 * publication; marker/source/edited target inventories also survive a separate JVM restart. */
public final class ContainerProvenanceRuntimeProbe {
    // Explicit historical policy keeps this existing behavior fixture independent of changed defaults.
    private static final UniverseOptions POLICY=new UniverseOptions(16,2,32768,4096,20,2,30,.5,
        .50,.10,.002,java.util.Set.of(),.005,.025,.10,.20,cn.zzydd.ricktechnology.addon.config.MirrorCaptureOptions.DEFAULTS);
    private static final ResourceLocation LOOT=new ResourceLocation("parallel_world_probe","chests/provenance");
    private static final ChunkPos AT=new ChunkPos(46,46);
    private static final int Y=200;
    private static final BlockPos PLAYER=pos(1,1),NATURAL=pos(4,1),UNKNOWN=pos(7,1),LAZY=pos(10,1),
        DIRECT=pos(1,5),SHIFT=pos(4,5),DRAG=pos(7,5),LEFT=pos(10,5),RIGHT=pos(13,5),
        HOPPER=pos(1,9),WRAPPER=pos(4,9),SIDED=pos(7,9),SWAP=pos(10,9);
    private static final List<BlockPos> PLAYERS=List.of(PLAYER,DIRECT,SHIFT,DRAG,RIGHT,HOPPER,WRAPPER,SIDED,SWAP);
    private ContainerProvenanceRuntimeProbe(){}
    public static CompletableFuture<Void> run(MinecraftServer server)throws Exception{
        generatedInventories();
        Path marker=server.getWorldPath(LevelResource.ROOT).resolve(System.getProperty("parallel.provenanceId","container-provenance-probe")+".dat");
        if(Files.isRegularFile(marker))return reopen(server,NbtIo.readCompressed(marker.toFile()),"PROCESS_RESTART");
        ServerLevel source=server.overworld();source.getChunk(AT.x,AT.z);
        actions(source);
        UUID id=UUID.randomUUID();var entry=entry(id,source.getSeed());Path directory=directory(server,id);
        CompoundTag expected=new CompoundTag();expected.putUUID("Universe",id);expected.putLong("Seed",entry.seed());
        var capture=new MirrorSourceCapture(source,directory);
        return capture.freezeInitial(AT).thenComposeAsync(ignored->{
            try{return load(mount(server,entry,capture,true));}
            catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server).thenComposeAsync(chunk->{
            require(ParallelChunkState.state(chunk).getBoolean("complete"),"all provenance reductions finish before FULL publication");
            require(ParallelChunkState.state(chunk).getBoolean("base"),"legacy dense chunk fallback remains true");
            for(BlockPos at:PLAYERS)checkReduction(chunk,at,ContainerProvenance.Origin.PLAYER,.10,entry);
            checkReduction(chunk,NATURAL,ContainerProvenance.Origin.NATURAL,.50,entry);
            checkReduction(chunk,LEFT,ContainerProvenance.Origin.NATURAL,.50,entry);
            checkReduction(chunk,UNKNOWN,ContainerProvenance.Origin.UNKNOWN,.10,entry);
            var lazy=(ChestBlockEntity)chunk.getBlockEntity(LAZY);
            require(lazy.saveWithFullMetadata().contains("LootTable"),"unopened source loot remains deferred through copying");
            int lazyCount=count(lazy);long lazySalt=id.getMostSignificantBits()^id.getLeastSignificantBits()^LAZY.asLong()^0x41C64E6DL;
            double ordinary=AddonConfig.universe().retention(false);var lazyRandom=new Random(lazySalt);
            int lazyExpected=0;
            if(lazyRandom.nextDouble()<AddonConfig.universe().ordinaryContainerChance()){
                double quantity=20*ordinary;lazyExpected=(int)Math.floor(quantity);
                if(quantity-lazyExpected>0&&lazyRandom.nextDouble()<quantity-lazyExpected)lazyExpected++;
                lazyExpected=Math.min(AddonConfig.universe().ordinaryItemCap(),lazyExpected);
            }
            require(lazyCount==lazyExpected,"natural first fill selects configured ordinary retention inside a base chunk: ordinary="+ordinary+" actual="+lazyCount+" expected="+lazyExpected);
            require(ContainerProvenance.origin(lazy)==ContainerProvenance.Origin.NATURAL,"first target fill records natural source");
            lazy.clearContent();new InvWrapper(lazy).insertItem(0,new ItemStack(Items.DIAMOND,17),false);
            require(ContainerProvenance.origin(lazy)==ContainerProvenance.Origin.PLAYER,"post-publication deposit promotes that container only");
            CompoundTag state=ParallelChunkState.state(chunk);
            require(ParallelChunkRules.initialize(chunk,entry,POLICY,true,state).alreadyDone(),"complete chunks never re-run reduction after provenance changes");
            require(count(lazy)==17,"later player stock is not reduced in place");
            try{
                WorldMountAdapter.close(server,id);
                return reopen(server,expected,"REMOUNT").thenRun(()->{
                    try{NbtIo.writeCompressed(expected,marker.toFile());}
                    catch(java.io.IOException failure){throw new java.io.UncheckedIOException(failure);}
                });
            }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server);
    }
    /** Actual transformed save/load must retain the provenance introduced by a generation plan. */
    private static void generatedInventories(){
        for(BlockEntity entity:List.of(new ChestBlockEntity(BlockPos.ZERO,Blocks.CHEST.defaultBlockState()),
                new BarrelBlockEntity(BlockPos.ZERO,Blocks.BARREL.defaultBlockState()))){
            var container=(Container)entity;container.setItem(0,new ItemStack(Items.DIAMOND,18));
            for(boolean chunkBase:new boolean[]{false,true}){
                boolean absent=false,survived=false;
                for(long salt=0;salt<100000&&!(absent&&survived);salt+=1009){
                    CompoundTag saved=plannedInventory(entity,chunkBase,salt);
                    var restored=BlockEntity.loadStatic(entity.getBlockPos(),entity.getBlockState(),saved);
                    require(ContainerProvenance.origin(restored)==ContainerProvenance.Origin.NATURAL,
                        "real transformed save/load retains generated natural evidence despite chunk base="+chunkBase);
                    int count=count((Container)restored);
                    require(count==0||count==9,"generated Items use ordinary 50% quantity despite chunk base="+chunkBase);
                    require(container.getItem(0).getCount()==18&&ContainerProvenance.origin(entity)==ContainerProvenance.Origin.UNKNOWN,
                        "generation plan does not mutate the source inventory or provenance");
                    absent|=count==0;survived|=count==9;
                }
                require(absent&&survived,"generated inventory covers both appearance outcomes");
            }
            ContainerProvenance.player(entity);
            var saved=plannedInventory(entity,false,0);
            var restored=BlockEntity.loadStatic(entity.getBlockPos(),entity.getBlockState(),saved);
            require(ContainerProvenance.origin(restored)==ContainerProvenance.Origin.PLAYER,
                "generation cannot downgrade explicit player provenance");
        }
        System.out.println("CONTAINER_PROVENANCE_GENERATED_ITEMS_PASS");
    }
    /** Probe packaging uses a separate Java package; keep the production planner package-private. */
    private static CompoundTag plannedInventory(BlockEntity entity,boolean base,long salt){
        try{
            var type=Class.forName("cn.zzydd.ricktechnology.addon.parallel.MirrorInventories");
            var method=type.getDeclaredMethod("plan",ServerLevel.class,List.class,boolean.class,UniverseOptions.class,boolean.class,long.class);
            method.setAccessible(true);
            Object plan=method.invoke(null,null,List.of(entity),false,POLICY,base,salt);
            var accessor=plan.getClass().getDeclaredMethod("changes");accessor.setAccessible(true);
            var changes=(List<?>)accessor.invoke(plan);
            require(changes.size()==1,"generated direct Items inventory is eligible");
            Object change=changes.get(0);
            var data=change.getClass().getDeclaredMethod("data");data.setAccessible(true);
            return (CompoundTag)data.invoke(change);
        }catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
    }
    private static void actions(ServerLevel level){
        var player=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"ProvenanceProbe"));
        player.moveTo(PLAYER.getX()+3,Y+1,PLAYER.getZ()+3,0,0);
        for(BlockPos at:List.of(PLAYER,NATURAL,UNKNOWN,LAZY,DIRECT,SHIFT,DRAG,LEFT,RIGHT,HOPPER,WRAPPER,SWAP))chest(level,at);
        level.setBlock(SIDED,Blocks.AIR.defaultBlockState(),3);level.setBlock(SIDED,Blocks.PURPLE_SHULKER_BOX.defaultBlockState(),3);
        var nativeNatural=natural(level,NATURAL);int original=count(nativeNatural);
        var take=menu(player,nativeNatural);int occupied=occupied(nativeNatural);
        take.clicked(occupied,0,ClickType.PICKUP,player);
        require(ContainerProvenance.origin(nativeNatural)==ContainerProvenance.Origin.NATURAL,"actual click withdrawal does not claim natural loot");
        require(count(nativeNatural)<original,"withdrawal really removed source items");take.setCarried(ItemStack.EMPTY);
        nativeNatural.clearContent();nativeNatural.setItem(0,new ItemStack(Items.DIAMOND,20));
        player.getInventory().clearContent();take.clicked(occupied(nativeNatural),0,ClickType.QUICK_MOVE,player);
        require(ContainerProvenance.origin(nativeNatural)==ContainerProvenance.Origin.NATURAL,"actual shift withdrawal also stays natural");

        // ItemStack.useOn goes through Forge's actual placement transaction and EntityPlaceEvent.
        level.setBlock(PLAYER,Blocks.AIR.defaultBlockState(),3);level.setBlock(PLAYER.below(),Blocks.STONE.defaultBlockState(),3);
        player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.CHEST));
        require(player.getMainHandItem().useOn(context(player,PLAYER.below())).consumesAction(),"real block item placement succeeds");
        require(ContainerProvenance.origin(level.getBlockEntity(PLAYER))==ContainerProvenance.Origin.PLAYER,"actual placed single chest has explicit player provenance");

        var direct=natural(level,DIRECT);var directMenu=menu(player,direct);
        directMenu.setCarried(new ItemStack(Items.ARROW,3));directMenu.clicked(empty(direct),0,ClickType.PICKUP,player);
        require(ContainerProvenance.origin(direct)==ContainerProvenance.Origin.PLAYER,"actual ordinary cursor deposit claims natural chest");
        var shift=natural(level,SHIFT);player.getInventory().clearContent();player.getInventory().setItem(9,new ItemStack(Items.ARROW,3));
        menu(player,shift).clicked(27,0,ClickType.QUICK_MOVE,player);
        require(ContainerProvenance.origin(shift)==ContainerProvenance.Origin.PLAYER,"actual shift insertion is observed");
        var drag=natural(level,DRAG);var dragMenu=menu(player,drag);dragMenu.setCarried(new ItemStack(Items.ARROW,4));
        List<Integer> empty=new ArrayList<>();for(int slot=0;slot<27&&empty.size()<2;slot++)if(drag.getItem(slot).isEmpty())empty.add(slot);
        require(empty.size()==2,"drag fixture has two free container slots");
        dragMenu.clicked(-999,0,ClickType.QUICK_CRAFT,player);
        for(int slot:empty)dragMenu.clicked(slot,1,ClickType.QUICK_CRAFT,player);
        dragMenu.clicked(-999,2,ClickType.QUICK_CRAFT,player);
        require(ContainerProvenance.origin(drag)==ContainerProvenance.Origin.PLAYER,"actual multi-slot drag deposit is observed");

        var left=natural(level,LEFT);var right=natural(level,RIGHT);
        var doubleChest=new CompoundContainer(left,right);var doubleMenu=ChestMenu.sixRows(2,player.getInventory(),doubleChest);
        doubleMenu.setCarried(new ItemStack(Items.ARROW,1));doubleMenu.clicked(27+empty(right),0,ClickType.PICKUP,player);
        require(ContainerProvenance.origin(left)==ContainerProvenance.Origin.NATURAL&&ContainerProvenance.origin(right)==ContainerProvenance.Origin.PLAYER,
            "double-container insertion marks only the actual physical half");
        var hopper=natural(level,HOPPER);HopperBlockEntity.addItem(null,hopper,new ItemStack(Items.ARROW,2),Direction.UP);
        require(ContainerProvenance.origin(hopper)==ContainerProvenance.Origin.PLAYER,"actual native hopper insertion claims destination");
        var wrapper=natural(level,WRAPPER);var handler=new InvWrapper(wrapper);int free=empty(wrapper);
        handler.insertItem(free,new ItemStack(Items.ARROW,2),true);
        require(ContainerProvenance.origin(wrapper)==ContainerProvenance.Origin.NATURAL,"simulated Forge insertion does not claim");
        handler.insertItem(free,new ItemStack(Items.ARROW,2),false);
        require(ContainerProvenance.origin(wrapper)==ContainerProvenance.Origin.PLAYER,"real Forge insertion claims destination");
        var sided=(ShulkerBoxBlockEntity)level.getBlockEntity(SIDED);ContainerProvenance.natural(sided);
        require(ContainerProvenance.origin(sided)==ContainerProvenance.Origin.NATURAL,"fresh sided fixture starts natural before insertion");
        new SidedInvWrapper(sided,Direction.UP).insertItem(0,new ItemStack(Items.ARROW,2),false);
        require(ContainerProvenance.origin(sided)==ContainerProvenance.Origin.PLAYER,"sided Forge handler maps physical slot correctly");
        var swap=natural(level,SWAP);swap.clearContent();swap.setItem(0,new ItemStack(Items.DIAMOND,20));
        player.getInventory().setItem(0,new ItemStack(Items.DIAMOND,20));menu(player,swap).clicked(0,0,ClickType.SWAP,player);
        require(ContainerProvenance.origin(swap)==ContainerProvenance.Origin.PLAYER,"identical-count hotbar exchange is still a real deposit");
        carts(level,player);

        // Stable known quantities for independent, per-physical-container mirror expectations.
        for(BlockPos at:PLAYERS){var container=(net.minecraft.world.Container)level.getBlockEntity(at);container.clearContent();container.setItem(0,new ItemStack(Items.DIAMOND,20));}
        for(BlockPos at:List.of(NATURAL,LEFT,UNKNOWN)){var container=(ChestBlockEntity)level.getBlockEntity(at);container.clearContent();container.setItem(0,new ItemStack(Items.DIAMOND,20));}
        ((ChestBlockEntity)level.getBlockEntity(LAZY)).setLootTable(LOOT,17);
        require(ContainerProvenance.origin(level.getBlockEntity(UNKNOWN))==ContainerProvenance.Origin.UNKNOWN,"programmatic legacy fixture has no fabricated player origin");
        for(BlockPos at:List.of(PLAYER,NATURAL,UNKNOWN)){
            BlockEntity entity=level.getBlockEntity(at);CompoundTag data=entity.saveWithFullMetadata();
            var restored=BlockEntity.loadStatic(at,entity.getBlockState(),data);
            require(ContainerProvenance.origin(restored)==ContainerProvenance.origin(entity),"actual BlockEntity.save/loadStatic persists marker");
        }
        System.out.println("CONTAINER_PROVENANCE_NATIVE_ACTIONS_PASS");
    }
    private static void carts(ServerLevel level,FakePlayer player){
        BlockPos rail=pos(13,13);level.setBlock(rail.below(),Blocks.STONE.defaultBlockState(),3);level.setBlock(rail,Blocks.RAIL.defaultBlockState(),3);
        player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.CHEST_MINECART));
        // This far-away FULL fixture need not be an entity-ticking/visible chunk yet.
        // Capture the actual entity accepted by Forge, rather than querying the visible index.
        var carts=new ArrayList<MinecartChest>();
        Consumer<EntityJoinLevelEvent> capture=event->{if(event.getLevel()==level&&event.getEntity() instanceof MinecartChest cart)carts.add(cart);};
        MinecraftForge.EVENT_BUS.addListener(capture);
        try{require(player.getMainHandItem().useOn(context(player,rail)).consumesAction(),"actual player minecart item use succeeds");}
        finally{MinecraftForge.EVENT_BUS.unregister(capture);}
        require(carts.stream().anyMatch(cart->ContainerProvenance.originContainer(cart)==ContainerProvenance.Origin.PLAYER),"actual successful native useOn marks chest minecart");
        for(var cart:carts)cart.discard();
        var natural=new MinecartChest(level,rail.getX()+.5,Y+1,rail.getZ()+.5);natural.setLootTable(LOOT,17);natural.getItem(0);
        require(ContainerProvenance.originContainer(natural)==ContainerProvenance.Origin.NATURAL,"native minecart table fill records natural source");
        natural.removeItem(occupied(natural),1);
        require(ContainerProvenance.originContainer(natural)==ContainerProvenance.Origin.NATURAL,"minecart withdrawal does not claim");
        new InvWrapper(natural).insertItem(empty(natural),new ItemStack(Items.ARROW,1),false);
        require(ContainerProvenance.originContainer(natural)==ContainerProvenance.Origin.PLAYER,"minecart insertion claims only that entity");
        CompoundTag saved=natural.saveWithoutId(new CompoundTag());var restored=new MinecartChest(level,0,Y,0);restored.load(saved);
        require(ContainerProvenance.originContainer(restored)==ContainerProvenance.Origin.PLAYER,"real Forge entity persistent data survives chest-minecart NBT round trip");
    }
    private static ChestBlockEntity chest(ServerLevel level,BlockPos pos){
        level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);level.setBlock(pos,Blocks.CHEST.defaultBlockState(),3);
        return (ChestBlockEntity)level.getBlockEntity(pos);
    }
    private static ChestBlockEntity natural(ServerLevel level,BlockPos pos){
        var chest=(ChestBlockEntity)level.getBlockEntity(pos);chest.setLootTable(LOOT,17);chest.getItem(0);
        require(count(chest)==20,"native ordinary table supplies exactly 20 fixture items");
        require(ContainerProvenance.origin(chest)==ContainerProvenance.Origin.NATURAL,"normal native loot fill marks natural provenance");return chest;
    }
    private static ChestMenu menu(FakePlayer player,net.minecraft.world.Container container){return ChestMenu.threeRows(1,player.getInventory(),container);}
    private static UseOnContext context(FakePlayer player,BlockPos pos){return new UseOnContext(player,InteractionHand.MAIN_HAND,
        new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));}
    private static int occupied(net.minecraft.world.Container container){for(int slot=0;slot<container.getContainerSize();slot++)if(!container.getItem(slot).isEmpty())return slot;throw new AssertionError("occupied fixture slot");}
    private static int empty(net.minecraft.world.Container container){for(int slot=0;slot<container.getContainerSize();slot++)if(container.getItem(slot).isEmpty())return slot;throw new AssertionError("empty fixture slot");}
    private static int count(net.minecraft.world.Container container){int count=0;for(int slot=0;slot<container.getContainerSize();slot++)if(container.getItem(slot).is(Items.DIAMOND))count+=container.getItem(slot).getCount();return count;}
    private static void checkReduction(LevelChunk chunk,BlockPos pos,ContainerProvenance.Origin origin,double retain,UniverseCatalog.Entry entry){
        BlockEntity entity=chunk.getBlockEntity(pos);require(ContainerProvenance.origin(entity)==origin,"mirror preserves physical origin at "+pos);
        long salt=entry.id().getMostSignificantBits()^entry.id().getLeastSignificantBits()^AT.toLong()^pos.asLong()^0x41C64E6DL;
        boolean base=origin!=ContainerProvenance.Origin.NATURAL;
        int expected=base||new Random(salt).nextDouble()<POLICY.ordinaryContainerChance()?(int)(20*retain):0;
        require(count((net.minecraft.world.Container)entity)==expected,"independent per-container gate and quantity at "+pos+" origin="+origin+" expected="+expected);
    }
    private static CompletableFuture<Void> reopen(MinecraftServer server,CompoundTag expected,String stage)throws Exception{
        UUID id=expected.getUUID("Universe");var entry=entry(id,expected.getLong("Seed"));
        var capture=new MirrorSourceCapture(server.overworld(),directory(server,id));
        return load(mount(server,entry,capture,false)).thenAcceptAsync(chunk->{
            var edited=(ChestBlockEntity)chunk.getBlockEntity(LAZY);
            require(ContainerProvenance.origin(edited)==ContainerProvenance.Origin.PLAYER&&count(edited)==17,"saved completed target retains source and later player items");
            require(ParallelChunkState.state(chunk).getBoolean("complete"),"completed target remains complete after reload");
            require(ContainerProvenance.origin(server.overworld().getBlockEntity(NATURAL))==ContainerProvenance.Origin.NATURAL,"native source origin survives normal world saving");
            require(count((net.minecraft.world.Container)server.overworld().getBlockEntity(NATURAL))==20,"mirror never changed native source stock");
            try{WorldMountAdapter.close(server,id);}catch(Exception failure){throw new RuntimeException(failure);}
            System.out.println("CONTAINER_PROVENANCE_"+stage+"_PASS");
        },server);
    }
    private static ServerLevel mount(MinecraftServer server,UniverseCatalog.Entry entry,MirrorSourceCapture capture,boolean create)throws Exception{
        Path root=directory(server,entry.id());return WorldMountAdapter.mount(server,entry.id(),entry.seed(),root,create,
            level->MirrorChunkPipeline.attach(level,entry,POLICY,root,capture,(pos,radius)->true));
    }
    private static CompletableFuture<LevelChunk> load(ServerLevel level){return level.getChunkSource().getChunkFuture(AT.x,AT.z,ChunkStatus.FULL,true)
        .thenApplyAsync(value->(LevelChunk)value.left().orElseThrow(),level.getServer());}
    private static UniverseCatalog.Entry entry(UUID id,long seed){return new UniverseCatalog.Entry(id,"PROVENANCE",id,UniverseCatalog.Kind.MIRROR,seed,UniverseCatalog.Theme.PRISTINE,UniverseCatalog.State.READY,false,false,0);}
    private static Path directory(MinecraftServer server,UUID id){return server.getWorldPath(LevelResource.ROOT).resolve("provenance-probe").resolve(id.toString());}
    private static BlockPos pos(int x,int z){return new BlockPos(AT.getMinBlockX()+x,Y,AT.getMinBlockZ()+z);}
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
