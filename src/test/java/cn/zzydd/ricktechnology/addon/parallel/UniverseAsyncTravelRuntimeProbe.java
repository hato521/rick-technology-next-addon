package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Requested;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import com.mojang.authlib.GameProfile;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.common.util.FakePlayer;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Actual private-core asynchronous path, with an explicitly registered in-memory player fixture. */
public final class UniverseAsyncTravelRuntimeProbe {
    public static CompletableFuture<Void> run(MinecraftServer server) {
        UniverseRuntime runtime = UniverseRuntime.get(server);
        UUID id = UUID.randomUUID();
        var fixture = runtime.catalog().discover(id, UniverseTravel.discovery(false),
            UniverseCatalog.Kind.SAME_SEED_FRESH, server.overworld().getSeed(),
            UniverseCatalog.Theme.PRISTINE, new ChunkPos(0, 0), 100);
        // Mount completion also waits for the initial disk sample, avoiding an unrelated WAITING_STORAGE result.
        return runtime.prepare(fixture.id(), new ChunkPos(0, 0)).thenComposeAsync(level -> {
            missingAnchor(server,level.dimension().location());
            tierAdmission(server,fixture);
            residentAnchor(server,level,fixture);
            return closeFixture(server,level,fixture.id()).thenComposeAsync(ignored -> opening(server, 0),server)
                .thenComposeAsync(ignored -> opening(server, 1), server)
                .thenComposeAsync(ignored -> opening(server, 2), server)
                .thenComposeAsync(ignored -> opening(server, 3), server);
        }, server).thenRun(() -> System.out.println("UNIVERSE_ASYNC_TRAVEL_PASS"));
    }

    /** Native player arrival schedules neighbouring chunks; cleanup must wait for their publication. */
    private static CompletableFuture<Void> closeFixture(MinecraftServer server,net.minecraft.server.level.ServerLevel level,UUID id) {
        var done=new CompletableFuture<Void>();
        java.util.function.Consumer<net.minecraftforge.event.TickEvent.ServerTickEvent> listener=new java.util.function.Consumer<>() {
            int ticks;
            @Override public void accept(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
                if(event.getServer()!=server||event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
                try {
                    if(MirrorChunkPipeline.busy(level)) {
                        if(++ticks>1200)throw new AssertionError("Resident fixture did not finish its chunk work");
                        return;
                    }
                    WorldMountAdapter.close(server,id);
                    UniverseRuntime.get(server).catalog().state(id,UniverseCatalog.State.SLEEPING);
                    net.minecraftforge.common.MinecraftForge.EVENT_BUS.unregister(this);
                    done.complete(null);
                } catch(Throwable failure) {
                    net.minecraftforge.common.MinecraftForge.EVENT_BUS.unregister(this);
                    done.completeExceptionally(failure);
                }
            }
        };
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(listener);
        return done;
    }

    private static CompletableFuture<Void> opening(MinecraftServer server, int cancellation) {
        return opening(server, cancellation, new PortalGunData.Target(8, 150, 8, UniverseTravel.discovery(cancellation == 3), false), false);
    }

    /** Run twice on one disposable save. The same discovery intent must reopen the original UUID. */
    static CompletableFuture<Void> borderOrigin(MinecraftServer server) {
        var runtime = UniverseRuntime.get(server);
        var intent = new net.minecraft.resources.ResourceLocation("rick_technology_addon",
            "discover/same/b89c3b0f-4674-42c4-94b3-fe80cdf99412");
        var prior = runtime.catalog().discovered(intent);
        int x = 1231, z = 54513;
        var requested = new PortalGunData.Target(prior == null ? x : x + 32, 99, z, intent, false);
        return runtime.storage().sample(server).thenComposeAsync(ignored -> opening(server, 0, requested, true), server)
            .thenComposeAsync(ignored -> {
                var entry = runtime.catalog().discovered(intent);
                require(prior == null || prior.id().equals(entry.id()), "Restart reused the first UUID");
                var level = runtime.level(entry.id());
                var wall = level.getWorldBorder();
                require(wall.getCenterX() == x && wall.getCenterZ() == z && wall.getSize() == 2896,
                    "First destination, not the current shot or its chunk, anchors the live wall");
                require(!wall.isWithinBounds(net.minecraft.core.BlockPos.ZERO), "Origin lies outside the wall");
                System.out.println("UNIVERSE_FIRST_PORTAL_PASS restart=" + (prior != null) + " uuid=" + entry.id()
                    + " center=" + wall.getCenterX() + "," + wall.getCenterZ() + " shot=" + requested);
                return runtime.prepare(entry.id(), UniverseDimension.NETHER, new ChunkPos(x >> 7, z >> 7));
            }, server).thenAcceptAsync(nether -> {
                var border = nether.getWorldBorder();
                require(border.getCenterX() == x / 8D && border.getCenterZ() == z / 8D && border.getSize() == 2896,
                    "Nether scales the center exactly once but keeps the radius");
                var viewer = new FakePlayer(nether, new GameProfile(UUID.randomUUID(), "BorderViewer"));
                var packet = (net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket)
                    UniverseBorders.broadcast(viewer, new net.minecraft.network.protocol.game.ClientboundSetBorderSizePacket(border));
                require(packet.getNewCenterX() == x && packet.getNewCenterZ() == z, "Client receives an unscaled center");
                viewer.moveTo(x / 8D, 75, z / 8D, 0, 0);
                var target = UniversePortals.targetPosition(viewer, runtime.level(runtime.catalog().discovered(intent).id()),
                    UniverseDimension.OVERWORLD, false);
                require(target.getX() == x && target.getZ() == z, "Nether return targets the original portal area");
                System.out.println("UNIVERSE_OFFSET_NETHER_PASS center=" + border.getCenterX() + "," + border.getCenterZ()
                    + " packet=" + packet.getNewCenterX() + "," + packet.getNewCenterZ() + " return=" + target);
            }, server);
    }

    private static CompletableFuture<Void> opening(MinecraftServer server, int cancellation, PortalGunData.Target requested,
                                                   boolean cross) {
        boolean cancel=cancellation!=0;
        var player = new FakePlayer(server.overworld(), new GameProfile(UUID.randomUUID(), "AsyncProbe")) {
            @Override public void displayClientMessage(net.minecraft.network.chat.Component message,boolean overlay) {
                System.out.println("ASYNC_TRAVEL_MESSAGE "+message.getString());
            }
        };
        player.moveTo(8, 150, 8, 0, 0);
        Map<UUID, ServerPlayer> players;
        try { players = playerMap(server); }
        catch (ReflectiveOperationException failure) { return CompletableFuture.failedFuture(failure); }
        players.put(player.getUUID(), player);
        var gun = cancellation==3?ModItems.EVIL_MORTY_PORTAL_GUN.get():ModItems.RICK_PORTAL_GUN.get();
        var stack = new ItemStack(gun);
        installAnchor(stack);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        PortalGunData.setEnergy(stack, Integer.MAX_VALUE, gun.tier());
        PortalGunData.setFluid(stack, 40, gun.tier());
        int energy = PortalGunData.energy(stack), fluid = PortalGunData.fluid(stack);
        var intent = requested.dimension();
        var catalog=UniverseCatalog.get(server);
        var existing=catalog.discovered(intent);
        int price=cancel ? 0 : existing == null ? 8 : catalog.openingUses(existing.id());
        PlayerPortalTarget.save(player, requested, PlayerPortalTarget.distance(player));
        var blockers = cancel ? occupyMounts(server) : java.util.List.<UUID>of();
        var done = new CompletableFuture<Void>();
        var result = UniverseTravel.open(player, stack, requested, InteractionHand.MAIN_HAND, opened -> {
            try {
                require(opened != cancel, cancel ? "Superseded intent or removed anchor must cancel preparation" : "Cold universe opens asynchronously");
                require(PortalGunData.energy(stack) == energy - price * gun.tier().defaultOpenEnergyCost(), "One native energy charge at the full quote");
                require(PortalGunData.fluid(stack) == fluid - price, "One native fluid charge at the full quote");
                var resolved = UniverseRuntime.get(server).catalog().discovered(intent);
                require(resolved != null && resolved.dimension().equals(PlayerPortalTarget.target(player, player.level().dimension().location()).dimension()),
                    "Preparation and cancellation retain the first resolved identity");
                if (cross) UniverseBorderRuntimeProbe.crossOffset(player, UniverseRuntime.get(server).level(resolved.id()), requested);
                if(cancellation==2)System.out.println("UNIVERSE_ANCHOR_REMOVAL_CANCEL_PASS");
                if(cancellation==3)System.out.println("UNIVERSE_YELLOW_TO_GREEN_SWAP_CANCEL_PASS");
                done.complete(null);
            } catch (Throwable failure) { done.completeExceptionally(failure); }
        }, (target, callback) -> PortalPairService.open(player, stack, gun, target, InteractionHand.MAIN_HAND, callback));
        if (result != PortalPairService.OpenResult.PREPARING)
            done.completeExceptionally(new AssertionError("Cold discovery must enter preparation: " + result));
        if (cancel) {
            require(!done.isDone(), "Cancellation fixture must still be waiting before changing intent");
            if(cancellation==1)UniverseTravel.newIntent(player);
            else if(cancellation==2)stack.getTagElement(cn.zzydd.ricktechnology.addon.upgrade.ModuleStore.KEY).remove("Items");
            else {
                var replacement=new ItemStack(ModItems.RICK_PORTAL_GUN.get());installAnchor(replacement);
                PortalGunData.setEnergy(replacement,Integer.MAX_VALUE,ModItems.RICK_PORTAL_GUN.get().tier());
                PortalGunData.setFluid(replacement,40,ModItems.RICK_PORTAL_GUN.get().tier());
                player.setItemInHand(InteractionHand.MAIN_HAND,replacement);
            }
            for (UUID blocker : blockers) {
                try { WorldMountAdapter.close(server, blocker); }
                catch (Exception failure) { done.completeExceptionally(failure); }
                UniverseRuntime.get(server).catalog().state(blocker, UniverseCatalog.State.SLEEPING);
            }
            for (int i = 0; i < 20; i++) UniverseRuntime.get(server).tick();
        }
        return done.orTimeout(90, java.util.concurrent.TimeUnit.SECONDS).whenCompleteAsync((ignored, failure) -> {
            PortalPairService.closeOwned(player, null);
            UniverseTravel.forget(player);
            players.remove(player.getUUID(), player);
        }, server);
    }

    static void installAnchor(ItemStack stack) {
        var modules=net.minecraft.core.NonNullList.withSize(cn.zzydd.ricktechnology.addon.upgrade.ModuleStore.SLOT_COUNT,ItemStack.EMPTY);
        modules.set(0,new ItemStack(cn.zzydd.ricktechnology.addon.upgrade.UpgradeRegistry.INTERDIMENSIONAL_ANCHOR.get()));
        net.minecraft.world.ContainerHelper.saveAllItems(stack.getOrCreateTagElement(cn.zzydd.ricktechnology.addon.upgrade.ModuleStore.KEY),modules);
    }

    private static void tierAdmission(MinecraftServer server,UniverseCatalog.Entry same) {
        var runtime=UniverseRuntime.get(server);
        var different=runtime.catalog().create(UUID.randomUUID(),UniverseCatalog.Kind.DIFFERENT_SEED,987654321L,
            UniverseCatalog.Theme.PRISTINE,100);
        var player=new FakePlayer(server.overworld(),new GameProfile(UUID.randomUUID(),"TierGateProbe"));
        var green=new ItemStack(ModItems.RICK_PORTAL_GUN.get());installAnchor(green);
        var yellow=new ItemStack(ModItems.EVIL_MORTY_PORTAL_GUN.get());installAnchor(yellow);
        PortalGunData.setEnergy(green,Integer.MAX_VALUE,ModItems.RICK_PORTAL_GUN.get().tier());
        PortalGunData.setFluid(green,40,ModItems.RICK_PORTAL_GUN.get().tier());
        int energy=PortalGunData.energy(green),fluid=PortalGunData.fluid(green);
        int entries=runtime.catalog().all().size();
        for(var destination:java.util.List.of(UniverseTravel.discovery(true),different.dimension())) {
            var target=new PortalGunData.Target(8,150,8,destination,false);
            require(UniverseTravel.open(player,green,target,InteractionHand.MAIN_HAND,ignored->{},(chosen,callback)->{
                throw new AssertionError("Green gun cannot reach native open for different-seed discovery or revisit");
            })==PortalPairService.OpenResult.FAILED,"Green tier rejects different-seed targets before mounting or native charging");
        }
        for(var pair:java.util.List.of(new Object[]{green,same.dimension()},new Object[]{yellow,different.dimension()})) {
            var target=new PortalGunData.Target(8,150,8,(net.minecraft.resources.ResourceLocation)pair[1],false);
            require(UniverseTravel.open(player,(ItemStack)pair[0],target,InteractionHand.MAIN_HAND,ignored->{},(chosen,callback)->PortalPairService.OpenResult.OPENED)
                ==PortalPairService.OpenResult.OPENED,"Green same-seed and yellow known different-seed targets pass admission");
        }
        require(!WorldMountAdapter.isMounted(server,different.id())&&runtime.catalog().all().size()==entries,
            "Tier admission reads catalog metadata without creating or mounting worlds");
        require(PortalGunData.energy(green)==energy&&PortalGunData.fluid(green)==fluid,"Denied green different-seed targets cost no resources");
        UniverseTravel.forget(player);
        System.out.println("UNIVERSE_TIER_ADMISSION_PASS");
    }

    private static void residentAnchor(MinecraftServer server,net.minecraft.server.level.ServerLevel parallel,UniverseCatalog.Entry entry) {
        var profile=new GameProfile(UUID.randomUUID(),"ResidentAnchorProbe");
        var player=new FakePlayer(server.overworld(),profile);
        var stack=new ItemStack(ModItems.RICK_PORTAL_GUN.get());installAnchor(stack);
        player.setItemInHand(InteractionHand.MAIN_HAND,stack);player.moveTo(8,150,8,0,0);
        player.teleportTo(parallel,8,150,8,0,0);
        try {
            require(player.level()==parallel,"Resident fixture must actually enter the mounted parallel world; actual="+player.level().dimension().location());
            stack.getTagElement(cn.zzydd.ricktechnology.addon.upgrade.ModuleStore.KEY).remove("Items");
            require(!UniverseTravel.capable(stack),"Resident fixture must remove the physical anchor");
            require(UniverseTravel.capable(player,stack),
                "Removing a physical anchor leaves the resident in place with effective parallel ability");
            var target=new PortalGunData.Target(8,150,8,entry.dimension(),false);
            require(UniverseTravel.select(player,stack,target.dimension()),"Resident can still locate a same-origin destination without the module");
            var request=new Requested(player,stack,ModItems.RICK_PORTAL_GUN.get(),target,InteractionHand.MAIN_HAND);
            require(UniverseTravel.open(player,stack,target,InteractionHand.MAIN_HAND,ignored->{},(chosen,callback)->{
                require(UniverseTravel.reserveOpening(request,new PortalHooks.Scope(player,stack,new net.minecraft.nbt.CompoundTag())),
                    "Resident fixture must attach the exact request used for revalidation");
                return PortalPairService.OpenResult.PREPARING;
            })==PortalPairService.OpenResult.PREPARING,"Resident request passes admission after physical removal");
            require(UniverseTravel.asyncTarget(request,target).equals(target),"Resident async admission retains effective ability after removal");
            var resumed=new FakePlayer(parallel,profile);
            require(UniverseTravel.capable(resumed,new ItemStack(ModItems.RICK_PORTAL_GUN.get())),
                "A reconstructed resident derives ability from current registered dimension without session state");
            require(NativeReturnPoints.returnNow(player)&&player.level()==server.overworld(),"Physical module removal never prevents actual native return");
            require(!UniverseTravel.capable(player,stack),"Effective resident ability ends on actual return to the native world");
            require(UniverseTravel.asyncTarget(request,target)==null,"Returning home revokes pending module-free admission");
            require("MODULE_REQUIRED".equals(UniverseTravel.accessError(player,stack,target.dimension(),UniverseRuntime.get(server).catalog())),
                "Native-world location requests again require the physical anchor");
            require(UniverseTravel.open(player,stack,target,InteractionHand.MAIN_HAND,ignored->{},(chosen,callback)->{
                throw new AssertionError("Returned bare gun cannot enter native parallel opening");
            })==PortalPairService.OpenResult.FAILED,"Parallel requests are rejected again after returning home");
            System.out.println("UNIVERSE_RESIDENT_ANCHOR_PASS");
        } finally {
            UniverseTravel.forget(player);
            if(player.level()!=server.overworld())NativeReturnPoints.returnNow(player);
            player.discard();UniverseRuntime.get(server).playerChanged(player,false);
        }
    }

    private static void missingAnchor(MinecraftServer server,net.minecraft.resources.ResourceLocation mounted) {
        var player=new FakePlayer(server.overworld(),new GameProfile(UUID.randomUUID(),"AnchorGateProbe"));
        var gun=ModItems.RICK_PORTAL_GUN.get();var stack=new ItemStack(gun);
        player.setItemInHand(InteractionHand.MAIN_HAND,stack);
        PortalGunData.setEnergy(stack,Integer.MAX_VALUE,gun.tier());PortalGunData.setFluid(stack,40,gun.tier());
        int energy=PortalGunData.energy(stack),fluid=PortalGunData.fluid(stack);
        int entries=UniverseRuntime.get(server).catalog().all().size();
        for(var dimension:java.util.List.of(UniverseTravel.discovery(false),mounted)) {
            var target=new PortalGunData.Target(8,150,8,dimension,false);
            var result=UniverseTravel.open(player,stack,target,InteractionHand.MAIN_HAND,ignored->{throw new AssertionError("Rejected attempt cannot invoke native callback");},
                (chosen,callback)->{throw new AssertionError("Missing module cannot fall through to mounted native target");});
            require(result==PortalPairService.OpenResult.FAILED,"Missing anchor rejects discovery and revisiting a mounted universe");
        }
        require(PortalGunData.energy(stack)==energy&&PortalGunData.fluid(stack)==fluid,"Module rejection is free");
        require(UniverseRuntime.get(server).catalog().all().size()==entries,"Module rejection creates no universe");
        var home=new PortalGunData.Target(8,150,8,net.minecraft.world.level.Level.OVERWORLD.location(),false);
        require(UniverseTravel.open(player,stack,home,InteractionHand.MAIN_HAND,ignored->{},(chosen,callback)->{
            require(chosen==home,"Native destination passes through unchanged");return PortalPairService.OpenResult.OPENED;
        })==PortalPairService.OpenResult.OPENED,"Ordinary native destination remains available without an anchor");
        System.out.println("UNIVERSE_ANCHOR_GATE_PASS");
    }

    private static java.util.List<UUID> occupyMounts(MinecraftServer server) {
        var runtime = UniverseRuntime.get(server);
        var blockers = new java.util.ArrayList<UUID>();
        long mounted = runtime.catalog().all().stream().filter(entry -> WorldMountAdapter.isMounted(server, entry.id())).count();
        for (long i = mounted; i < UniverseRuntime.options().maxMounted(); i++) {
            UUID owner = UUID.randomUUID();
            var entry = runtime.catalog().discover(owner, UniverseTravel.discovery(false), UniverseCatalog.Kind.SAME_SEED_FRESH,
                server.overworld().getSeed(), UniverseCatalog.Theme.PRISTINE, new ChunkPos(0, 0), 100);
            try { WorldMountAdapter.mount(server, entry.id(), entry.seed(), runtime.storage().universe(entry.id()), true); }
            catch (Exception failure) { throw new RuntimeException(failure); }
            runtime.catalog().state(entry.id(), UniverseCatalog.State.READY);
            blockers.add(entry.id());
        }
        return blockers;
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, ServerPlayer> playerMap(MinecraftServer server) throws ReflectiveOperationException {
        var field = net.minecraft.server.players.PlayerList.class.getDeclaredField("f_11197_");
        field.setAccessible(true);
        return (Map<UUID, ServerPlayer>) field.get(server.getPlayerList());
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
