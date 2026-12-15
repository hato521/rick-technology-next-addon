package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.compat.CarriedEquipment;
import cn.zzydd.ricktechnology.addon.config.*;
import cn.zzydd.ricktechnology.addon.upgrade.*;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.items.*;
import net.minecraftforge.registries.RegistryObject;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Real optional-mod NBT, equipment capability, saved copies and normal server-tick deadlines. */
public final class PortableContainersRuntimeProbe {
    private PortableContainersRuntimeProbe() {}
    /** The historical resource fixture requires its stated natural defaults. Change only the
     * disposable process snapshot, not any existing config file or its other policy values. */
    public static CompletableFuture<Void> resources(MinecraftServer server)throws Exception {
        Field config=AddonConfig.class.getDeclaredField("current");config.setAccessible(true);
        Object previous=config.get(null);
        Object policy=replace(AddonConfig.universe(),Map.of("ordinaryRetention",.80,"ordinaryContainerChance",.90));
        config.set(null,replace(previous,Map.of("universe",policy)));
        try {
            return Beta5ResourcesRuntimeProbe.run(server).whenCompleteAsync((ignored,failure)->{
                try{config.set(null,previous);}catch(IllegalAccessException error){throw new IllegalStateException(error);}
            },server);
        } catch(Throwable failure) {
            config.set(null,previous);
            if(failure instanceof Exception error)throw error;
            throw (Error)failure;
        }
    }
    public static void placeMirrorFixture(net.minecraft.server.level.ServerLevel level,BlockPos pos)throws Exception {
        if(!net.minecraftforge.fml.ModList.get().isLoaded("travelersbackpack"))return;
        var item=(Item)((RegistryObject<?>)Class.forName("com.tiviacz.travelersbackpack.init.ModItems")
            .getField("STANDARD_TRAVELERS_BACKPACK").get(null)).get();
        var block=(net.minecraft.world.level.block.Block)((RegistryObject<?>)Class.forName("com.tiviacz.travelersbackpack.init.ModBlocks")
            .getField("STANDARD_TRAVELERS_BACKPACK").get(null)).get();
        ItemStack bag=new ItemStack(item);var storage=new ItemStackHandler(27);
        storage.setStackInSlot(1,new ItemStack(Items.IRON_INGOT,64));
        bag.getOrCreateTag().put("Inventory",storage.serializeNBT());
        level.setBlock(pos,block.defaultBlockState(),3);
        var entity=level.getBlockEntity(pos);entity.getClass().getMethod("setBackpack",ItemStack.class).invoke(entity,bag);
        entity.setChanged();
    }
    public static void verifyMirrorFixture(net.minecraft.world.level.chunk.LevelChunk target,
            net.minecraft.server.level.ServerLevel source,BlockPos pos) {
        if(!net.minecraftforge.fml.ModList.get().isLoaded("travelersbackpack"))return;
        var entity=target.getBlockEntity(pos);
        require(entity!=null&&entity.getClass().getName().contains("BackpackBlockEntity"),"Actual placed backpack survives FULL publication");
        var capability=net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER;
        var copied=((net.minecraftforge.common.capabilities.ICapabilityProvider)entity).getCapability(capability).orElseThrow(IllegalStateException::new);
        var original=((net.minecraftforge.common.capabilities.ICapabilityProvider)source.getBlockEntity(pos)).getCapability(capability).orElseThrow(IllegalStateException::new);
        int count=copied.getStackInSlot(1).getCount();
        require((count==19||count==20)&&original.getStackInSlot(1).getCount()==64,
            "Published mirror handlers are reduced once and the actual source is unchanged");
        System.out.println("PORTABLE_BACKPACK_FULL_MIRROR_PASS count="+count);
    }
    public static CompletableFuture<Void> run(MinecraftServer server)throws Exception {
        require(server.getPlayerList().getPlayers().isEmpty(),"Disposable probe requires no real players");
        if(Boolean.getBoolean("parallel.bigStacks")) {
            try {
                bigStacks(server);
                System.out.println("PORTABLE_BIG_STACKS_PASS");
                return CompletableFuture.completedFuture(null);
            } catch(Throwable failure) {
                System.out.println("PORTABLE_BIG_STACKS_FAIL "+failure);
                return CompletableFuture.failedFuture(failure);
            }
        }
        Item item=(Item)((RegistryObject<?>)Class.forName("com.tiviacz.travelersbackpack.init.ModItems")
            .getField("STANDARD_TRAVELERS_BACKPACK").get(null)).get();
        var gun=new ItemStack(cn.zzydd.mcmod.rick_technology.registry.ModItems.RICK_PORTAL_GUN.get());
        var modules=net.minecraft.core.NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY);
        modules.set(0,new ItemStack(UpgradeRegistry.GREEN.get()));
        net.minecraft.world.ContainerHelper.saveAllItems(gun.getOrCreateTagElement(ModuleStore.KEY),modules);
        PortalGunData.setFluid(gun,0,PortalGunTier.RICK);
        CompoundTag timer=ModuleStore.data(gun);
        for(String key:List.of("refillVersion","refillProgress","refillPositionTick","refillPositionPeriod"))timer.remove(key);
        timer.putLong("refillPeriod",120);timer.putLong("refillRemainingTicks",120);timer.putLong("refillDelayTicks",4);
        timer.putInt("refillAmount",1);timer.putBoolean("refillPending",true);
        ItemStack bag=new ItemStack(item);var inventory=new ItemStackHandler(27);
        inventory.setStackInSlot(0,gun);inventory.setStackInSlot(1,new ItemStack(Items.IRON_INGOT,20));
        bag.getOrCreateTag().put("Inventory",inventory.serializeNBT());
        var original=bag.save(new CompoundTag());
        var reduced=InventorySnapshot.capture(List.of(bag)).decay(InventorySnapshot.capture(List.of()),37,1,.5);
        if(iron(reduced.items().get(0))!=10) {
            var storage=((net.minecraftforge.common.capabilities.ICapabilityProvider)(Object)bag.copy())
                .getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER).orElse(null);
            System.out.println("PORTABLE_FIXTURE_CAPABILITY type="+(storage==null?"null":storage.getClass().getName())
                +" slots="+(storage==null?-1:storage.getSlots())+" data="+bag.save(new CompoundTag())
                +" actual0="+(storage==null?"null":storage.getStackInSlot(0).save(new CompoundTag()))
                +" actual1="+(storage==null?"null":storage.getStackInSlot(1).save(new CompoundTag())));
        }
        require(iron(reduced.items().get(0))==10&&bag.save(new CompoundTag()).equals(original),"Actual backpack contents decay on a copy");
        Object block=((RegistryObject<?>)Class.forName("com.tiviacz.travelersbackpack.init.ModBlocks")
            .getField("STANDARD_TRAVELERS_BACKPACK").get(null)).get();
        var state=((net.minecraft.world.level.block.Block)block).defaultBlockState();
        var entity=((EntityBlock)block).newBlockEntity(BlockPos.ZERO,state);
        entity.getClass().getMethod("setBackpack",ItemStack.class).invoke(entity,bag.copy());
        var planner=Class.forName("cn.zzydd.ricktechnology.addon.parallel.MirrorInventories")
            .getDeclaredMethod("plan",net.minecraft.server.level.ServerLevel.class,List.class,boolean.class,
                UniverseOptions.class,boolean.class,long.class);planner.setAccessible(true);
        Object plan=planner.invoke(null,null,List.of(entity),true,UniverseOptions.DEFAULTS,true,37L);
        var changes=(List<?>)value(plan,"changes");
        if(changes.size()!=1) {
            CompoundTag encoded=entity.saveWithFullMetadata();
            System.out.println("PORTABLE_FIXTURE_PRESERVED data="+encoded);
            var views=cn.zzydd.ricktechnology.addon.inventory.LocalInventories.block(encoded,false);
            var items=new ArrayList<ItemStack>();for(var view:views)items.addAll(view.items());
            System.out.println("PORTABLE_FIXTURE_VIEWS count="+views.size()+" slots="+items.size());
            ParallelLoot.reduce(items,UniverseOptions.DEFAULTS,true,new Random(37),false,()->ItemStack.EMPTY);
        }
        require(changes.size()==1,"A placed actual backpack is processed without querying its block capability");
        CompoundTag changed=(CompoundTag)value(changes.get(0),"data");
        require(iron(ItemStack.of(changed.getCompound("Backpack")))==6,"Placed PLAYER backpack keeps exactly 30% local stock");
        var restored=net.minecraft.world.level.block.entity.BlockEntity.loadStatic(BlockPos.ZERO,state,changed);
        var restoredInventory=((net.minecraftforge.common.capabilities.ICapabilityProvider)restored)
            .getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER).orElseThrow(IllegalStateException::new);
        require(restoredInventory.getStackInSlot(1).getCount()==6,"A fresh detached machine has reduced live handlers, not just reduced saved NBT");

        var player=new FakePlayer(server.overworld(),new GameProfile(UUID.randomUUID(),"PortableProbe"));
        equip(player,bag);
        require(CarriedEquipment.contains(player,bag),"Actual worn backpack is a physically carried root");
        var departure=ExpeditionService.prepare(player);ExpeditionService.confirm(player,departure);
        setIron(bag,27);CarriedEquipment.changed(player,bag);
        player.getEnderChestInventory().setItem(0,new ItemStack(Items.IRON_INGOT,64));
        var policy=(UniverseOptions)replace(UniverseOptions.DEFAULTS,Map.of("decayChance",1.0,"decayLoss",.5));
        var settlement=ExpeditionService.settle(player,policy);
        ItemStack worn=CarriedEquipment.slots(player).stream().map(CarriedEquipment.Slot::get)
            .filter(stack->stack.getItem()==item).findFirst().orElseThrow();
        require(!settlement.skipped()&&iron(worn)==23,"Worn contents use the same global departure allowance");
        require(player.getEnderChestInventory().getItem(0).getCount()==64,"Ender storage is not counted or reduced");
        System.out.println("PORTABLE_BACKPACK_NBT_AND_EQUIPMENT_PASS");

        Field config=AddonConfig.class.getDeclaredField("current");config.setAccessible(true);
        Object previous=config.get(null);
        config.set(null,replace(previous,Map.of("modules",new ModuleOptions(.1,.1,1,1,.2,false))));
        var done=new CompletableFuture<Void>();ItemStack active=worn;
        active.getOrCreateTag().putInt("ExternalMetadataProbe",0);CompoundTag initialTimer=gunTimer(active);
        java.util.function.Consumer<TickEvent.ServerTickEvent> listener=new java.util.function.Consumer<>() {
            int ticks;
            public void accept(TickEvent.ServerTickEvent event) {
                if(event.getServer()!=server||event.phase!=TickEvent.Phase.END)return;
                try {
                    if(ticks>0)require(active.getTag().getInt("ExternalMetadataProbe")==ticks-1,
                        "Refill/serialization preserves another mod's latest non-inventory metadata");
                    active.getTag().putInt("ExternalMetadataProbe",ticks);
                    CarriedContainers.observeEquipment(player);
                    if(++ticks==2) {
                        CompoundTag liveBefore=active.getTag().copy(),timerBefore=gunTimer(active);
                        var saved=player.saveWithoutId(new CompoundTag());
                        CompoundTag timerAfter=gunTimer(active),savedTimer=findGunTimer(saved.getCompound("ForgeCaps"));
                        if(!timerBefore.equals(initialTimer)||!liveBefore.equals(active.getTag()))
                            System.out.println("PORTABLE_SAVE_TIMERS initial="+initialTimer+" before="+timerBefore+" after="+timerAfter);
                        require(timerBefore.equals(initialTimer),"Carried observation does not write live countdown NBT");
                        require(liveBefore.equals(active.getTag()),"Player capability autosave does not write live countdown NBT");
                        require(savedTimer!=null&&savedTimer.getLong("refillRemainingTicks")==119,
                            "Equipment save contains the current nested timer, not its old live-NBT snapshot: "+savedTimer);
                    }
                    if(ticks==3) {
                        setIron(active,iron(active)+1);
                        CarriedEquipment.changed(player,active);
                    }
                    if(ticks==4) {
                        var continued=gunTimer(ModuleClock.forSave(active));
                        require(continued.getLong("refillRemainingTicks")==117
                            &&continued.getLong("refillDelayTicks")==1,
                            "Changing another bag slot retains elapsed time and the original pending refill point");
                    }
                    if(ticks==6) {
                        var contents=new ItemStackHandler();contents.deserializeNBT(active.getTagElement("Inventory"));
                        require(PortalGunData.fluid(contents.getStackInSlot(0))==1,"Contents notification cannot delay the original refill deadline");
                    }
                    if(ticks>7) {
                        var contents=new ItemStackHandler();contents.deserializeNBT(active.getTagElement("Inventory"));
                        require(PortalGunData.fluid(contents.getStackInSlot(0))==1,"Normal server ticks refill a gun inside the actual worn backpack");
                        CarriedContainers.beforeMenu(player);
                        MinecraftForge.EVENT_BUS.unregister(this);config.set(null,previous);
                        player.discard();ModuleClock.loggedOut(player);
                        System.out.println("PORTABLE_BACKPACK_REFILL_AND_SAVE_PASS");done.complete(null);
                    }
                } catch(Throwable failure) {
                    MinecraftForge.EVENT_BUS.unregister(this);
                    try{config.set(null,previous);}catch(Exception ignored){}
                    ModuleClock.loggedOut(player);player.discard();done.completeExceptionally(failure);
                }
            }
        };
        // START precedes vanilla's tick-counter increment; END matches actual PlayerTick.END
        // observations and must run before ModuleClock's normal-priority END processing.
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST,listener);
        return done;
    }
    private static ItemStack dragonBag()throws ReflectiveOperationException {
        Item dragon=(Item)((RegistryObject<?>)Class.forName("com.tiviacz.travelersbackpack.init.ModItems")
            .getField("DRAGON_TRAVELERS_BACKPACK").get(null)).get();
        ItemStack bag=new ItemStack(dragon);
        var tag=bag.getOrCreateTag();
        tag.putInt("Tier",4);tag.putInt("StorageSlots",99);tag.putInt("UpgradeSlots",6);tag.putInt("ToolSlots",6);
        tag.putString("ExternalMetadataProbe","preserve");
        var storage=new ItemStackHandler(99);
        storage.setStackInSlot(85,new ItemStack(Items.ENDER_PEARL,195));
        storage.setStackInSlot(83,new ItemStack(Items.IRON_INGOT,126));
        var tools=new ItemStackHandler(6);
        tools.setStackInSlot(2,new ItemStack(Items.DIAMOND_PICKAXE));
        var serializer=Class.forName("com.tiviacz.travelersbackpack.util.NbtHelper")
            .getMethod("serializeHandler",ItemStackHandler.class);
        tag.put("Inventory",(CompoundTag)serializer.invoke(null,storage));
        tag.put("ToolsInventory",(CompoundTag)serializer.invoke(null,tools));
        tag.put("Upgrades",(CompoundTag)serializer.invoke(null,new ItemStackHandler(6)));
        checkStorageCount(bag,85,195);
        return bag;
    }
    static ItemStack equipDragon(FakePlayer player)throws ReflectiveOperationException {
        ItemStack bag=dragonBag();
        equip(player,bag);
        require(CarriedEquipment.contains(player,bag),"Dragon backpack is equipped");
        return bag;
    }
    /** Real portal crossings, a fresh traveller per position, no forced roll or inventory snapshot. */
    static void maxStacks(MinecraftServer server,java.util.function.Consumer<FakePlayer> out,
                          java.util.function.Consumer<FakePlayer> back)throws ReflectiveOperationException {
        int max=Integer.getInteger("parallel.stackLimit",1_073_741_823);
        require(UniverseRuntime.options().decayChance()==1&&UniverseRuntime.options().decayLoss()==.5,
            "Use disposable server chance=1 and loss=0.5");
        require(new ItemStack(Items.STONE).getMaxStackSize()==max,"Rules must allow the tested stack size "+max);
        for(int slot:new int[]{12,0,40,-1}) {
            var player=new FakePlayer(server.overworld(),new GameProfile(UUID.randomUUID(),"StackTraveller"));
            try {
                var inventory=player.getInventory();inventory.selected=0;
                var bag=slot<0?equipDragon(player):dragonBag();
                if(slot>=0)inventory.setItem(slot,bag);
                require(slot!=0||player.getMainHandItem()==bag,"Selected main hand");
                require(slot!=40||player.getOffhandItem()==bag,"Selected off hand");
                require(slot!=12||player.getMainHandItem().isEmpty()&&player.getOffhandItem().isEmpty(),"Inventory only");
                out.accept(player);
                require(ExpeditionService.active(player)&&player.level()!=server.overworld(),"Entered with backpack");
                var store=slot<0?wornStorage(player):storage(inventory.getItem(slot));
                // One enormous group, a single full stack and a distinct 9999-item stack.
                // The original pearls and iron must survive unchanged.
                for(int i=0;i<99;i++) {
                    if(i==83||i==85)continue;
                    var item=i==98?Items.GOLD_INGOT:i==97?Items.REDSTONE:Items.STONE;
                    int size=i==97?Math.min(9999,max):max;
                    var left=store.insertItem(i,new ItemStack(item,size),false);
                    require(left.isEmpty()&&store.getStackInSlot(i).getCount()==size,
                        "Backpack insert slot="+i+" limit="+store.getSlotLimit(i)+" remaining="+left.getCount());
                }
                inventory.setItem(2,new ItemStack(Items.STONE,max));
                back.accept(player);
                require(player.level()==server.overworld()&&!ExpeditionService.active(player),"Returned from expedition");
                var result=slot<0?CarriedEquipment.slots(player).stream().map(CarriedEquipment.Slot::get)
                    .filter(s->s.getItem()==bag.getItem()).findFirst().orElseThrow():inventory.getItem(slot);
                require(result.getItem()==bag.getItem(),"Backpack stayed in the same slot");
                checkStorageCount(result,85,195);checkStorageCount(result,83,126);
                checkStorageCount(result,98,max/2);checkStorageCount(result,97,Math.min(9999,max)/2);
                var reloaded=storage(ItemStack.of(result.save(new CompoundTag())));
                var actual=slot<0?wornStorage(player):storage(result);
                long total=inventory.getItem(2).getCount();
                for(int i=0;i<99;i++) {
                    var item=reloaded.getStackInSlot(i);
                    require(ItemStack.matches(item,actual.getStackInSlot(i)),"Handler reload disagreed at "+i);
                    if(item.is(Items.STONE))total+=item.getCount();
                }
                require(total==48L*max,"96 full stacks must leave half after return, got "+total);
                verifySavedReturn(server,slot,result,inventory.getItem(2),max);
                System.out.println("PORTABLE_POSITION_PASS slot="+slot+" max="+max+" retained="+total+" gold="+max/2+" redstone="+Math.min(9999,max)/2);
            } finally {
                ModuleClock.loggedOut(player);
                player.serverLevel().removePlayerImmediately(player,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
                UniverseRuntime.get(server).playerChanged(player,false);
            }
        }
    }
    /** Only for the disposable maxStacks fixture. A second process must be able to reopen
     * the previous run's exact stored rows before it can report restart success. */
    private static void verifySavedReturn(MinecraftServer server,int slot,ItemStack bag,ItemStack loose,int max)
            throws ReflectiveOperationException {
        var path=server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
            .resolve("probe-return-"+max+"-"+slot+".dat");
        try {
            boolean restart=java.nio.file.Files.exists(path);
            if(!restart) {
                var snapshot=new CompoundTag();
                snapshot.put("Bag",bag.save(new CompoundTag()));
                snapshot.put("Loose",loose.save(new CompoundTag()));
                net.minecraft.nbt.NbtIo.writeCompressed(snapshot,path.toFile());
            }
            var saved=net.minecraft.nbt.NbtIo.readCompressed(path.toFile());
            var restored=ItemStack.of(saved.getCompound("Bag"));
            var contents=storage(restored);
            long total=ItemStack.of(saved.getCompound("Loose")).getCount();
            for(int i=0;i<contents.getSlots();i++) {
                var item=contents.getStackInSlot(i);
                if(item.is(Items.STONE))total+=item.getCount();
            }
            require(total==48L*max,"Saved full stacks after reload");
            checkStorageCount(restored,85,195);
            checkStorageCount(restored,98,max/2);
            checkStorageCount(restored,97,Math.min(9999,max)/2);
            System.out.println("PORTABLE_SAVED_RETURN_PASS slot="+slot+" previousProcess="+restart+" stone="+total);
        } catch(java.io.IOException failure) {throw new java.io.UncheckedIOException(failure);}
    }
    private static ItemStackHandler storage(ItemStack bag)throws ReflectiveOperationException {
        var wrapper=Class.forName("com.tiviacz.travelersbackpack.inventory.BackpackWrapper")
            .getMethod("fromStack",ItemStack.class).invoke(null,bag);
        return (ItemStackHandler)wrapper.getClass().getMethod("getStorage").invoke(wrapper);
    }
    /** -Dparallel.probe=portable-containers -Dparallel.bigStacks=true in an isolated Forge process.
     * Exercise the real wearable, its cached handler and the live ItemStack codec, not a mock bag. */
    private static void bigStacks(MinecraftServer server)throws Exception {
        var policy=(UniverseOptions)replace(UniverseOptions.DEFAULTS,Map.of("decayChance",1.0,"decayLoss",.5));
        var player=new FakePlayer(server.overworld(),new GameProfile(UUID.randomUUID(),"BigStacksProbe"));
        try {
            ItemStack bag=equipDragon(player);
            // Older BiggerStacks versions used an integer Count. Read the whole departure
            // allowance and let today's codec write the new large stack after reduction.
            var old=new ItemStack(Items.APPLE,1).save(new CompoundTag());
            old.putInt("Count",195);
            var baseline=new CompoundTag();var rows=new net.minecraft.nbt.ListTag();rows.add(old);baseline.put("Items",rows);
            var gain=InventorySnapshot.capture(List.of(new ItemStack(Items.APPLE,256)))
                .decay(InventorySnapshot.load(baseline),37,1,.5);
            require(gain.items().get(0).getCount()==225,"Legacy integer Count retains its full allowance");
            var large=InventorySnapshot.capture(gain.items()).save();
            require(InventorySnapshot.load(large).save().equals(large),"Large root persisted without truncation");
            player.getInventory().setItem(0,new ItemStack(Items.WHEAT,20));
            var departure=ExpeditionService.prepare(player);
            require(!departure.state().contains("Failure"),"Departure failed: "+departure.state().getString("Failure"));
            require(ExpeditionService.confirm(player,departure),"Prepared expedition accepted");

            var live=wornStorage(player);
            require(live.getSlots()==99&&live.getStackInSlot(85).getCount()==195,"Worn slot 85 loaded 195 pearls");
            live.setStackInSlot(85,new ItemStack(Items.ENDER_PEARL,256));
            live.setStackInSlot(83,new ItemStack(Items.IRON_INGOT,128));
            live.setStackInSlot(82,new ItemStack(Items.COBBLESTONE,195));
            live.setStackInSlot(81,new ItemStack(Items.GOLD_INGOT,256));
            live.setStackInSlot(98,new ItemStack(Items.DIAMOND,1));
            checkStorageCount(bag,85,256);
            player.getInventory().setItem(0,new ItemStack(Items.WHEAT,32));
            var previous=bag.getTag().copy();
            var settlement=ExpeditionService.settle(player,policy);
            require(!settlement.skipped()&&settlement.receipts().size()==6,
                "All six groups must be settled exactly once: "+settlement);
            require(settlement.receipts().stream().mapToLong(InventorySnapshot.Receipt::count).sum()==31+1+98+128+1+6,
                "Receipts account for all net losses");
            require(player.getInventory().getItem(0).getCount()==26,"Ordinary inventory also settles its net gain");
            ItemStack worn=CarriedEquipment.slots(player).stream().map(CarriedEquipment.Slot::get)
                .filter(stack->stack.getItem()==bag.getItem()).findFirst().orElseThrow();
            for(String key:List.of("ExternalMetadataProbe","ToolsInventory","Upgrades","Tier","StorageSlots","UpgradeSlots","ToolSlots"))
                require(Objects.equals(previous.get(key),worn.getTag().get(key)),"Unrelated backpack data changed: "+key);
            // The native equipment wrapper can otherwise keep the old handler after an NBT-only rewrite.
            var settled=wornStorage(player);
            var restored=ItemStack.of(worn.save(new CompoundTag()));
            var detached=((net.minecraftforge.common.capabilities.ICapabilityProvider)(Object)restored)
                .getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER)
                .orElseThrow(IllegalStateException::new);
            for(int[] row:new int[][]{{85,225},{83,127},{82,97},{81,128},{98,0}}) {
                int slot=row[0],expected=row[1];
                checkStorageCount(worn,slot,expected);
                require(settled.getStackInSlot(slot).getCount()==expected&&detached.getStackInSlot(slot).getCount()==expected,
                    "Worn and reloaded handlers must agree for slot "+slot);
            }
            require(!ExpeditionService.active(player)&&ExpeditionService.settle(player,policy).receipts().isEmpty(),
                "No second settlement on a completed expedition");
            // NbtHelper.update replaces the list element by physical index. A sparse rewrite can
            // look correct on initial load but silently discard this later high-slot edit.
            settled.setStackInSlot(98,new ItemStack(Items.DIAMOND,195));
            checkStorageCount(worn,98,195);
            var reloaded=new ItemStackHandler();
            reloaded.deserializeNBT(ItemStack.of(worn.save(new CompoundTag())).getTagElement("Inventory"));
            require(reloaded.getStackInSlot(98).getCount()==195&&reloaded.getStackInSlot(85).getCount()==225,
                "High-slot write after settlement survives a second reload");
            System.out.println("PORTABLE_BIG_STACKS_WORN_PASS pearls=195->256->225 iron=126->128->127 cobble=195->97 gold=256->128 wheat=20->32->26");
        } finally {ModuleClock.loggedOut(player);player.discard();}
    }
    private static ItemStackHandler wornStorage(FakePlayer player)throws ReflectiveOperationException {
        var wrapper=Class.forName("com.tiviacz.travelersbackpack.capability.CapabilityUtils")
            .getMethod("getBackpackWrapper",Player.class).invoke(null,player);
        return (ItemStackHandler)wrapper.getClass().getMethod("getStorage").invoke(wrapper);
    }
    private static void checkStorageCount(ItemStack bag,int slot,int expected) {
        var contents=bag.getTagElement("Inventory");
        var rows=contents.getList("Items",10);
        require(contents.getInt("Size")==99&&rows.size()==99,"Travelers Backpack requires all 99 slot records");
        for(int i=0;i<rows.size();i++)require(rows.getCompound(i).getInt("Slot")==i,"Misaligned slot "+i);
        var entry=rows.getCompound(slot);
        require(entry.getByte("Count")==Math.min(expected,127)
                &&(expected>127?entry.getInt("BigCount")==expected:!entry.contains("BigCount"))
                &&ItemStack.of(entry.copy()).getCount()==expected,
            "Slot "+slot+" expected "+expected+" with canonical BiggerStacks data, got "+entry);
    }
    private static int iron(ItemStack bag) {
        var handler=new ItemStackHandler();handler.deserializeNBT(bag.getTagElement("Inventory"));
        return handler.getStackInSlot(1).getCount();
    }
    private static CompoundTag gunTimer(ItemStack bag) {
        for(var item:bag.getTagElement("Inventory").getList("Items",10)) {
            CompoundTag entry=(CompoundTag)item;
            if(entry.getInt("Slot")==0)return entry.getCompound("tag").getCompound(ModuleStore.KEY).copy();
        }
        throw new AssertionError("Missing nested timer fixture");
    }
    private static CompoundTag findGunTimer(net.minecraft.nbt.Tag data) {
        if(data instanceof CompoundTag compound) {
            if(compound.getString("id").equals("rick_technology:green_portal_gun"))
                return compound.getCompound("tag").getCompound(ModuleStore.KEY);
            for(String key:compound.getAllKeys()) {
                var found=findGunTimer(compound.get(key));if(found!=null)return found;
            }
        } else if(data instanceof net.minecraft.nbt.ListTag list)for(var item:list) {
            var found=findGunTimer(item);if(found!=null)return found;
        }
        return null;
    }
    private static void setIron(ItemStack bag,int count) {
        var handler=new ItemStackHandler();handler.deserializeNBT(bag.getTagElement("Inventory"));
        handler.setStackInSlot(1,new ItemStack(Items.IRON_INGOT,count));bag.getOrCreateTag().put("Inventory",handler.serializeNBT());
    }
    private static void equip(FakePlayer player,ItemStack bag)throws ReflectiveOperationException {
        boolean curios=(Boolean)Class.forName("com.tiviacz.travelersbackpack.TravelersBackpack")
            .getMethod("enableCurios").invoke(null);
        if(curios) {
            var api=Class.forName("top.theillusivec4.curios.api.CuriosApi");
            Object attachment=((LazyOptional<?>)api.getMethod("getCuriosInventory",net.minecraft.world.entity.LivingEntity.class).invoke(null,player)).orElseThrow(IllegalStateException::new);
            var type=Class.forName("top.theillusivec4.curios.api.type.capability.ICuriosItemHandler");
            var slots=(Map<?,?>)type.getMethod("getCurios").invoke(attachment);
            Object back=slots.get("back");require(back!=null,"Actual Curios back slot is registered");
            var stacks=Class.forName("top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler");
            ((IItemHandlerModifiable)stacks.getMethod("getStacks").invoke(back)).setStackInSlot(0,bag);
            System.out.println("PORTABLE_EQUIPMENT_MODE curios");
        } else {
            var api=Class.forName("com.tiviacz.travelersbackpack.capability.CapabilityUtils");
            Object attachment=((LazyOptional<?>)api.getMethod("getCapability",Player.class).invoke(null,player)).orElseThrow(IllegalStateException::new);
            Class.forName("com.tiviacz.travelersbackpack.capability.ITravelersBackpack")
                .getMethod("equipBackpack",ItemStack.class).invoke(attachment,bag);
            System.out.println("PORTABLE_EQUIPMENT_MODE backpack");
        }
    }
    private static Object value(Object object,String name)throws Exception {
        Method method=object.getClass().getDeclaredMethod(name);method.setAccessible(true);return method.invoke(object);
    }
    private static Object replace(Object record,Map<String,Object> values)throws Exception {
        var components=record.getClass().getRecordComponents();Object[] args=new Object[components.length];Class<?>[] types=new Class<?>[components.length];
        for(int i=0;i<components.length;i++){types[i]=components[i].getType();args[i]=values.containsKey(components[i].getName())
            ?values.get(components[i].getName()):components[i].getAccessor().invoke(record);}
        return record.getClass().getConstructor(types).newInstance(args);
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
