package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Actual Forge migration methods and lifecycle with a FakePlayer; no socket/client rendering claim. */
public final class UniverseLifecycleRuntimeProbe {
    private UniverseLifecycleRuntimeProbe() {}
    public static CompletableFuture<Void> run(MinecraftServer server) {
        UniverseRuntime runtime=UniverseRuntime.get(server);
        UUID owner=UUID.randomUUID();
        var kind=Boolean.getBoolean("parallel.advancementTest")?UniverseCatalog.Kind.MIRROR:UniverseCatalog.Kind.SAME_SEED_FRESH;
        var entry=runtime.catalog().discover(owner,new ResourceLocation("rick_technology_addon","probe/"+owner),
            kind,server.overworld().getSeed(),UniverseCatalog.Theme.PRISTINE,new ChunkPos(0,0),100);
        runtime.catalog().delegate(owner,true);
        return runtime.prepare(entry.id(),new ChunkPos(0,0)).thenComposeAsync(level->{
            level.getChunkSource().getChunkFuture(0,0,ChunkStatus.FULL,true).join().left().orElseThrow();
            naturalCartLoot(level);
            nativeOpening(server,level);
            if(Boolean.getBoolean("parallel.advancementTest"))return CompletableFuture.completedFuture(null);
            require(runtime.catalog().list(owner,false).get(0).theme()==null,"theme must be hidden before entry");
            var player=new FakePlayer(server.overworld(),new GameProfile(owner,"ParallelProbe"));
            player.moveTo(2.125,150.75,2.875,71.5F,-12.25F);
            player.getInventory().setItem(0,new ItemStack(Items.IRON_INGOT,20));
            player.getEnderChestInventory().setItem(0,new ItemStack(Items.GOLD_INGOT,13));
            player.containerMenu.setCarried(new ItemStack(Items.EMERALD,3));
            player.teleportTo(level,2.125,150.75,2.875,71.5F,-12.25F);
            require(player.level()==level&&ExpeditionService.active(player),"actual migration starts expedition");
            require(runtime.catalog().list(owner,false).get(0).theme()!=null,"actual arrival reveals theme");
            player.getInventory().setItem(0,ItemStack.EMPTY);
            player.getEnderChestInventory().setItem(1,new ItemStack(Items.IRON_INGOT,20));
            require(NativeReturnPoints.returnNow(player),"recorded native return exists");
            require(player.level()==server.overworld()&&!ExpeditionService.active(player),"actual return completes expedition");
            require(player.getX()==2.125&&player.getY()==150.75&&player.getZ()==2.875,"native return coordinates are exact");
            require(player.getEnderChestInventory().getItem(1).getCount()==20,"moving baseline items does not cause decay");
            require(player.containerMenu.getCarried().isEmpty(),"cursor returned after settlement");
            player.getInventory().setItem(3,new ItemStack(Items.DIAMOND,17));
            player.teleportTo(level,2.125,150.75,2.875,0,0);
            require(ExpeditionService.active(player),"next departure starts fresh snapshot");
            var current=runtime.catalog().get(entry.id());
            require(runtime.manage(player,entry.id(),current.revision(),"LOCK"),"manager lock accepted");
            current=runtime.catalog().get(entry.id());
            require(!runtime.manage(player,entry.id(),current.revision(),"DELETE"),"lock blocks manual deletion");
            require(runtime.manage(player,entry.id(),current.revision(),"UNLOCK"),"separate unlock accepted");
            current=runtime.catalog().get(entry.id());
            require(runtime.manage(player,entry.id(),current.revision(),"DELETE"),"manual deletion begins with resident");
            require(player.level()==server.overworld(),"manual drain relocates resident before deletion");
            require(player.getInventory().getItem(3).getCount()==17,"next native baseline remains exempt from net-gain decay");
            player.discard();runtime.playerChanged(player,false);
            return awaitDeletion(server,runtime,entry.id());
        },server).thenComposeAsync(ignored->Boolean.getBoolean("parallel.advancementTest")
            ?CompletableFuture.completedFuture(null):gcPause(server,runtime),server);
    }
    /** A controlled online-list fixture drives the actual runtime and its management countdown. */
    private static CompletableFuture<Void> gcPause(MinecraftServer server,UniverseRuntime runtime) {
        require(server.getPlayerList().getPlayerCount()==0,"Disposable GC probe requires no real players");
        UUID owner=UUID.randomUUID();
        var entry=runtime.catalog().discover(owner,new ResourceLocation("rick_technology_addon","probe/gc/"+owner),
            UniverseCatalog.Kind.SAME_SEED_FRESH,server.overworld().getSeed(),UniverseCatalog.Theme.PRISTINE,new ChunkPos(0,0),100);
        var online=new FakePlayer(server.overworld(),new GameProfile(owner,"GcClockProbe"));
        var players=onlinePlayers(server);
        try {
            for(int i=0;i<40;i++)runtime.tick();
            long initial=runtime.details(entry.id()).getLong("graceTicks");
            for(int i=0;i<120;i++)runtime.tick();
            require(runtime.details(entry.id()).getLong("graceTicks")==initial,"Empty server must not consume GC grace");
            players.add(online);
            for(int i=0;i<120;i++)runtime.tick();
            long progressed=runtime.details(entry.id()).getLong("graceTicks");
            require(progressed==initial-120,"Any online player advances GC grace by server ticks");
            players.remove(online);
            for(int i=0;i<120;i++)runtime.tick();
            require(runtime.details(entry.id()).getLong("graceTicks")==progressed,"Last logout pauses rather than resets GC grace");
            players.add(online);
            for(int i=0;i<40;i++)runtime.tick();
            require(runtime.details(entry.id()).getLong("graceTicks")==progressed-40,"Next login resumes the remaining grace");
            System.out.println("UNIVERSE_GC_EMPTY_PAUSE_RESUME_PASS");
        } finally {
            players.remove(online);
            var current=runtime.catalog().get(entry.id());
            runtime.catalog().manage(entry.id(),current.revision(),"DELETE");
            for(int i=0;i<40;i++)runtime.tick();
        }
        return awaitDeletion(server,runtime,entry.id());
    }
    @SuppressWarnings("unchecked")
    private static java.util.List<net.minecraft.server.level.ServerPlayer> onlinePlayers(MinecraftServer server) {
        // Forge 1.20.1 getPlayers() returns playersView; getPlayerCount() reads the verified SRG backing field.
        // This is a real-Forge-only fixture, not a simulated network login or a production accessor.
        try {
            var field=net.minecraft.server.players.PlayerList.class.getDeclaredField("f_11196_");field.setAccessible(true);
            return (java.util.List<net.minecraft.server.level.ServerPlayer>)field.get(server.getPlayerList());
        } catch(ReflectiveOperationException failure) {throw new IllegalStateException("Cannot arrange GC online fixture",failure);}
    }
    private static void naturalCartLoot(net.minecraft.server.level.ServerLevel level) {
        var cart=new net.minecraft.world.entity.vehicle.MinecartChest(level,8,150,8);
        var table=net.minecraft.world.level.storage.loot.LootTable.lootTable().withPool(
            net.minecraft.world.level.storage.loot.LootPool.lootPool()
                .setRolls(net.minecraft.world.level.storage.loot.providers.number.ConstantValue.exactly(1))
                .add(net.minecraft.world.level.storage.loot.entries.LootItem.lootTableItem(Items.DIAMOND)
                    .apply(net.minecraft.world.level.storage.loot.functions.SetItemCountFunction.setCount(
                        net.minecraft.world.level.storage.loot.providers.number.ConstantValue.exactly(64))))).build();
        var params=new net.minecraft.world.level.storage.loot.LootParams.Builder(level)
            .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN,cart.position())
            .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.CHEST);
        table.fill(cart,params,47L);
        int diamonds=0;for(int i=0;i<cart.getContainerSize();i++)if(cart.getItem(i).is(Items.DIAMOND))diamonds+=cart.getItem(i).getCount();
        require(diamonds<=UniverseRuntime.options().ordinaryItemCap()&&diamonds<64,
            "Actual LootTable fill applies the configured natural cap before access");
        var data=cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(cart);
        require(data.getCompound(ParallelChunkRules.LOOT_DONE).getBoolean("complete"),"Minecart persists one-time completion");
        cart.setItem(0,new ItemStack(Items.DIAMOND,23));require(cart.getItem(0).getCount()==23,"Later player stock is not reduced");
    }
    private static void nativeOpening(MinecraftServer server,net.minecraft.server.level.ServerLevel level) {
        var player=new FakePlayer(server.overworld(),new GameProfile(UUID.randomUUID(),"OpenProbe"));
        player.moveTo(8,150,8,0,0);
        var gun=cn.zzydd.mcmod.rick_technology.registry.ModItems.RICK_PORTAL_GUN.get();
        var stack=new ItemStack(gun);var hand=net.minecraft.world.InteractionHand.MAIN_HAND;
        UniverseAsyncTravelRuntimeProbe.installAnchor(stack);
        player.setItemInHand(hand,stack);
        cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData.setEnergy(stack,Integer.MAX_VALUE,gun.tier());
        cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData.setFluid(stack,40,gun.tier());
        var target=new cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData.Target(8,150,8,level.dimension().location(),false);
        PlayerPortalTarget.save(player,target,PlayerPortalTarget.distance(player));
        int energy=cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData.energy(stack);
        int fluid=cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData.fluid(stack);
        var result=UniverseTravel.open(player,stack,target,hand,ignored->{},(chosen,callback)->
            cn.zzydd.mcmod.rick_technology.portal.PortalPairService.open(player,stack,gun,chosen,hand,callback));
        require(result==cn.zzydd.mcmod.rick_technology.portal.PortalPairService.OpenResult.OPENED,"Real native portal pair opens into prepared parallel world");
        require(cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData.energy(stack)==energy-gun.tier().defaultOpenEnergyCost(),"Native energy charged exactly once");
        require(cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData.fluid(stack)==fluid-1,"Native fluid charged exactly once");
        portalDecay(server,level,player.getUUID());
        cn.zzydd.mcmod.rick_technology.portal.PortalPairService.closeOwned(player,null);
        UniverseTravel.forget(player);
    }
    private static void portalDecay(MinecraftServer server,net.minecraft.server.level.ServerLevel level,UUID owner) {
        var source=server.overworld().getEntitiesOfClass(cn.zzydd.mcmod.rick_technology.portal.PortalEntity.class,
            new net.minecraft.world.phys.AABB(-16,128,-16,32,180,32),portal->portal.ownerId().equals(owner)).get(0);
        var target=cn.zzydd.mcmod.rick_technology.portal.PortalPairService.partner(source);
        // Transmission is recomputed for the live pair and cannot be armed via legacy NBT.
        for(int tick=0;tick<cn.zzydd.mcmod.rick_technology.config.ServerConfig.portalOpenTicks();tick++) {
            source.tickServerLifecycle();
            target.tickServerLifecycle();
        }
        if(!Boolean.getBoolean("parallel.advancementTest"))
            declaredSamples(server,source,target);
        if(Boolean.getBoolean("parallel.maxStacks")) {
            try {PortableContainersRuntimeProbe.maxStacks(server,p->cross(p,source),p->cross(p,target));}
            catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
        }
        net.minecraft.server.level.ServerPlayer guest=Boolean.getBoolean("parallel.advancementTest")
            ?new PortalWeaponRuntimeProbe.ProbePlayer(server.overworld())
            :new FakePlayer(server.overworld(),new GameProfile(UUID.randomUUID(),"DecayGuest"));
        try {
            if(Boolean.getBoolean("parallel.bigStacks")&&guest instanceof FakePlayer wearer) {
                try {PortableContainersRuntimeProbe.equipDragon(wearer);}
                catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
            }
            cross(guest,source);
            if(Boolean.getBoolean("parallel.advancementTest")) {
                require(!cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement.MIRROR.pending(guest),
                    "Native mirror portal credits the guest who actually crossed");
                graveAdvancement(level,guest);
                return;
            }
            guest.getInventory().setItem(0,new ItemStack(Items.DIAMOND,64));
            forceDiamondDraw(guest);
            cross(guest,target);
            int retained=(int)Math.floor(64*(1-UniverseRuntime.options().decayLoss()));
            require(guest.getInventory().getItem(0).getCount()==retained,"Actual guest return settles the first diamond batch");
            cross(guest,source);
            guest.getInventory().setItem(0,new ItemStack(Items.DIAMOND,64));
            forceDiamondDraw(guest);
            cross(guest,target);
            require(guest.getInventory().getItem(0).getCount()==64,"Same maintained pair does not draw the guest's diamond group again");
            var key="rick_technology_addon:portal_decay";
            require(cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(source).getCompound(key).equals(
                cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(target).getCompound(key)),"Both directions persist the same traveller ledger");
            require(PortalDecaySessions.exemptions(guest).isEmpty(),"Native traversal always clears its temporary context");
            System.out.println("PORTAL_DECAY_GUEST_ROUNDTRIP_PASS first="+retained+" repeat=64");
        }finally {
            ((net.minecraft.server.level.ServerLevel)guest.level()).removePlayerImmediately(guest,Entity.RemovalReason.DISCARDED);
            UniverseRuntime.get(server).playerChanged(guest,false);
        }
    }
    /** Exercise real registered seals, including the detached item edited inside a shulker.
     * The vanilla unit host has no Forge item registry and cannot cover that path. */
    private static void declaredSamples(MinecraftServer server,
            cn.zzydd.mcmod.rick_technology.portal.PortalEntity source,
            cn.zzydd.mcmod.rick_technology.portal.PortalEntity target) {
        var seal=cn.zzydd.ricktechnology.addon.upgrade.CustomsSeal.ITEM.get();
        int off=net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND;
        for(String mode:java.util.List.of("offhand","inventory","box","missing","withdrawn","unfiled")){
            var player=new FakePlayer(server.overworld(),new GameProfile(UUID.randomUUID(),"CustomsGuest"));
            try {
                var inv=player.getInventory();
                cross(player,source);
                inv.selected=0;
                inv.setItem(0,new ItemStack(Items.DIAMOND));
                inv.setItem(off,new ItemStack(seal));
                forceDiamondDraw(player);
                var first=ExpeditionService.manifest(player);
                require(first.offer()!=null&&!first.offer().withdraw(),"Declare from the actual main hand");
                boolean filed=!mode.equals("unfiled");
                if(filed){
                    var accepted=ExpeditionService.inspect(player,first.offer());
                    require(accepted.mode().equals("declared")&&accepted.offer().withdraw(),"Single declaration per player");
                    if(mode.equals("withdrawn")){
                        require(ExpeditionService.inspect(player,accepted.offer()).mode().equals("ready"),"Withdraw");
                        filed=false;
                    }
                }
                boolean hand=mode.equals("offhand"),empty=mode.equals("missing"),boxOnly=mode.equals("box");
                if(!hand)inv.setItem(off,new ItemStack(Items.SHIELD));
                var box=new ItemStack(Items.SHULKER_BOX);
                var slots=net.minecraft.core.NonNullList.withSize(27,ItemStack.EMPTY);
                slots.set(1,inv.removeItem(0,1));
                if(!empty)slots.set(23,new ItemStack(seal));
                net.minecraft.world.ContainerHelper.saveAllItems(box.getOrCreateTagElement("BlockEntityTag"),slots);
                inv.setItem(0,new ItemStack(Items.IRON_SWORD));
                inv.setItem(2,box);
                boolean loose=!empty&&!boxOnly;
                if(loose){inv.setItem(12,new ItemStack(seal));inv.setItem(20,new ItemStack(seal));}
                player.getEnderChestInventory().setItem(0,new ItemStack(seal));
                var preview=ExpeditionService.manifest(player);
                boolean protectedSample=filed&&!empty;
                require(preview.rows().size()==1&&preview.rows().get(0).selected()==protectedSample,"Preview "+mode);
                if(empty)require(preview.mode().equals("unarmed"),"Missing physical seal");
                cross(player,target);
                require(!ExpeditionService.active(player)&&player.level()==server.overworld(),"Completed "+mode);
                var restored=net.minecraft.core.NonNullList.withSize(27,ItemStack.EMPTY);
                net.minecraft.world.ContainerHelper.loadAllItems(inv.getItem(2).getTagElement("BlockEntityTag"),restored);
                require(restored.get(1).is(Items.DIAMOND)==protectedSample,"Sample "+mode);
                require(restored.get(23).is(seal)==(!empty&&!boxOnly),"Nested payment "+mode);
                require(inv.getItem(12).is(seal)==(loose&&!mode.equals("inventory"))&&inv.getItem(20).is(seal)==loose,
                        "Never consume a second seal "+mode);
                require(hand?inv.getItem(off).isEmpty():inv.getItem(off).is(Items.SHIELD),"Offhand "+mode);
                require(player.getEnderChestInventory().getItem(0).is(seal),"Never spend remote storage");
                System.out.println("CUSTOMS_PORTAL mode="+mode+" saved="+protectedSample+" loose="+inv.countItem(seal)
                        +" nested="+restored.get(23).getCount());
            } finally {
                player.serverLevel().removePlayerImmediately(player,Entity.RemovalReason.DISCARDED);
                UniverseRuntime.get(server).playerChanged(player,false);
            }
        }
    }
    private static void graveAdvancement(net.minecraft.server.level.ServerLevel level,net.minecraft.server.level.ServerPlayer guest) {
        var pos=new BlockPos(8,148,10);
        level.setBlockAndUpdate(pos,net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
        var chest=(net.minecraft.world.level.block.entity.ChestBlockEntity)level.getBlockEntity(pos);
        var advancement=cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement.GRAVE;
        require(guest.openMenu(chest).isPresent()&&advancement.pending(guest),"Ordinary opened chest never awards grave");
        guest.closeContainer();
        ParallelRuinLoot.prepare(chest,1,ParallelRuinLootProfile.WAR_GRAVE);
        ParallelRuinLoot.materialize(chest);
        require(advancement.pending(guest),"Worldgen loot materialization alone never awards grave");
        require(guest.openMenu(chest).isPresent()&&!advancement.pending(guest),"Opening generated grave supply awards progress");
        guest.closeContainer();
        level.removeBlock(pos,false);
        System.out.println("ADVANCEMENT_MIRROR_GRAVE_PASS native guest crossing and actual chest menu");
    }
    private static void cross(net.minecraft.server.level.ServerPlayer player,cn.zzydd.mcmod.rick_technology.portal.PortalEntity portal) {
        player.moveTo(portal.getX(),portal.getY()-player.getBbHeight()/2,portal.getZ(),0,0);
        player.xo=player.getX();player.yo=player.getY();player.zo=player.getZ();
        cn.zzydd.mcmod.rick_technology.portal.PortalPairService.refreshTransmissionState(portal);
        var result=cn.zzydd.mcmod.rick_technology.portal.PortalTeleportService.tryTeleport(player,portal);
        require(result==cn.zzydd.mcmod.rick_technology.portal.PortalTeleportService.TraversalResult.TELEPORTED,"Actual native portal traversal succeeds: "+result);
    }
    private static void forceDiamondDraw(net.minecraft.server.level.ServerPlayer player) {
        var data=cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(player);
        var state=data.getCompound("rick_technology_addon_expedition");
        var ledger=new ExpeditionRecord(data);
        for(long seed=0;seed<10000;seed++) {
            state.putLong("Seed",seed);
            if(!ledger.plan(java.util.List.of(player.getInventory().getItem(0)),UniverseRuntime.options()).receipts().isEmpty())return;
        }
        throw new AssertionError("Could not select a deterministic positive decay draw");
    }
    private static CompletableFuture<Void> awaitDeletion(MinecraftServer server,UniverseRuntime runtime,UUID id) {
        CompletableFuture<Void> done=new CompletableFuture<>();
        Consumer<TickEvent.ServerTickEvent> listener=new Consumer<>() {
            int ticks;
            @Override public void accept(TickEvent.ServerTickEvent event) {
                if(event.getServer()!=server||event.phase!=TickEvent.Phase.END)return;
                try {
                    if(runtime.catalog().get(id).state()==UniverseCatalog.State.DELETED) {
                        require(!WorldMountAdapter.isMounted(server,id),"deleted world has no mounted runtime");
                        require(!Files.exists(runtime.storage().universe(id)),"owned storage deleted after close");
                        System.out.println("UNIVERSE_LIFECYCLE_MIGRATION_DRAIN_PASS");done.complete(null);
                    } else if(++ticks>2400)throw new AssertionError("Drain did not finish: "+runtime.status(id));
                } catch(Throwable failure){done.completeExceptionally(failure);}
                if(done.isDone())MinecraftForge.EVENT_BUS.unregister(this);
            }
        };
        MinecraftForge.EVENT_BUS.addListener(listener);return done;
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
