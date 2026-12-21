package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.portal.*;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderSizePacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Real Forge/core methods with FakePlayers; no client rendering or pearl-projectile claim. */
public final class UniverseBorderRuntimeProbe {
    private UniverseBorderRuntimeProbe() {}

    public static CompletableFuture<Void> run(MinecraftServer server) {
        var runtime = UniverseRuntime.get(server);
        UUID ownerId = UUID.randomUUID();
        var entry = runtime.catalog().discover(ownerId, UniverseTravel.discovery(false),
            UniverseCatalog.Kind.SAME_SEED_FRESH, server.overworld().getSeed(),
            UniverseCatalog.Theme.PRISTINE, new ChunkPos(0, 0), 100);
        runtime.catalog().delegate(ownerId, true);
        return runtime.prepare(entry.id(), new ChunkPos(0, 0)).thenComposeAsync(level -> {
            var owner = new DamagePlayer(server.overworld(), ownerId, "BorderOwner");
            var ordinary = new DamagePlayer(level, UUID.randomUUID(), "BorderOrdinary");
            var guest = new DamagePlayer(server.overworld(), UUID.randomUUID(), "BorderGuest");
            try {
                require(level.getWorldBorder().getSize() == UniverseBorders.radius(UniverseRuntime.options()) * 2,
                    "Runtime installs the configured square wall on mount");
                discoveryAdmission(runtime, owner);
                UniverseBorders.configure(level, smallWall());
                mountedAdmission(runtime, owner, level, entry.id());
                for (int x = 0; x <= 5; x++) load(level, x, 0);
                clear(level, 27, 37); clear(level, 44, 53); clear(level, 76, 85); clear(server.overworld(), 3, 14);
                quotaNoLongerHidesTerrain(server, level, entry.id());
                ordinary.moveTo(31.5, 240, 8, 0, 0);
                collision(ordinary, true);
                var gold = new ItemStack(ModItems.EVIL_MORTY_PORTAL_GUN.get());
                ordinary.setItemInHand(InteractionHand.MAIN_HAND, gold);
                require(!UniverseBorders.exempt(ordinary), "Holding a yellow gun grants no permission");
                collision(ordinary, true);
                ordinary.moveTo(48, 240, 8, 0, 0);
                require(!RickTechnologyApi.hasYellowBorderPass(ordinary), "Forced outside arrival has no yellow pass");
                damage(ordinary, true);
                require(!level.mayInteract(ordinary, new BlockPos(48, 240, 8)), "Ordinary outside player cannot use blocks");
                packet(ordinary, 64D);

                PortalEntity[] pair = open(server, level, owner);
                require(PortalHooks.data(pair[0]).getBoolean(UniverseBorders.ROUTE)
                        && PortalHooks.data(pair[1]).getBoolean(UniverseBorders.ROUTE),
                    "Real yellow coordinate opening records its route on both endpoints");
                require(!UniverseBorders.get(server).has(ownerId, entry.id())
                        && !UniverseBorders.get(server).has(guest.getUUID(), entry.id()),
                    "Opening the pair does not grant the shooter or a bystander");
                // Readiness is live in 1.0.3. Reloading NBT clears transmission on both ends.
                pair[1].setTransmissionEnabled(false);
                guest.moveTo(pair[0].getX(), pair[0].getY() - guest.getBbHeight() / 2, pair[0].getZ(), 0, 0);
                require(PortalTeleportService.tryTeleport(guest, pair[0]) == PortalTeleportService.TraversalResult.BLOCKED,
                    "Disabled exit makes the actual core traversal fail");
                require(!UniverseBorders.get(server).has(guest.getUUID(), entry.id()), "Failed traversal grants no permission");
                PortalPairService.refreshTransmissionState(pair[0]);
                require(pair[0].transmissionEnabled() && pair[1].transmissionEnabled(), "Native exit revalidation succeeds");
                var traversal = PortalTeleportService.tryTeleport(guest, pair[0]);
                var border = level.getWorldBorder();
                String arrival = "result=" + traversal + " actualLevel=" + guest.level().dimension().location()
                    + " expectedLevel=" + level.dimension().location() + " actualPos=" + guest.position()
                    + " exitPos=" + pair[1].position() + " border=[" + border.getMinX() + "," + border.getMinZ()
                    + " -> " + border.getMaxX() + "," + border.getMaxZ() + "] box=" + guest.getBoundingBox()
                    + " persistentPass=" + UniverseBorders.get(server).has(guest.getUUID(), entry.id());
                System.out.println("UNIVERSE_BORDER_TRAVERSAL_DIAGNOSTIC " + arrival);
                require(traversal == PortalTeleportService.TraversalResult.TELEPORTED,
                    "Actual yellow traversal reaches the outside destination: " + arrival);
                require(guest.level() == level && !level.getWorldBorder().isWithinBounds(guest.getBoundingBox()),
                    "Native exit really lies outside this parallel wall: " + arrival);
                require(UniverseBorders.exempt(guest) && RickTechnologyApi.hasYellowBorderPass(guest),
                    "Successful guest crossing grants persistent core-compatible permission");
                require(!UniverseBorders.exempt(ordinary) && !UniverseBorders.get(server).has(ownerId, entry.id()),
                    "Guest permission does not affect another player or the shooter");
                guest.moveTo(48, 240, 8, 0, 0);
                damage(guest, false);
                require(level.mayInteract(guest, new BlockPos(48, 240, 8)), "Authorized player can use outside blocks");
                entityInteraction(level, ordinary, guest);
                packet(guest, 2D * Integer.MAX_VALUE);
                guest.moveTo(31.5, 240, 8, 0, 0);
                collision(guest, false);
                require(RickTechnologyApi.hasYellowBorderPass(guest), "Returning inside does not revoke persistent permission");
                ordinary.moveTo(31.5, 240, 8, 0, 0); collision(ordinary, true);
                mixedBoat(level, ordinary, guest, entry.id());
                diskReload(server, guest.getUUID(), entry.id());
                guest.teleportTo(server.overworld(), 8, 240, 8, 0, 0);
                require(!UniverseBorders.exempt(guest), "Permission has no effect in the source dimension");
                guest.teleportTo(level, 31.5, 240, 8, 0, 0);
                require(UniverseBorders.exempt(guest), "Leaving and re-entering preserves this universe's permission");
                collision(guest, false);
                System.out.println("UNIVERSE_BORDER_NATIVE_COLLISION_DAMAGE_TRAVERSAL_PACKETS_PASS");
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            } finally {
                PortalPairService.closeOwned(owner, null);
                UniverseTravel.forget(owner);
                remove(server, ordinary); remove(server, guest);
            }
            var current = runtime.catalog().get(entry.id());
            require(runtime.manage(owner, entry.id(), current.revision(), "DELETE"), "Owner manager can delete the fixture");
            remove(server, owner);
            return awaitDeletion(server, runtime, entry.id(), guest.getUUID());
        }, server);
    }

    private static UniverseOptions smallWall() {
        var d = UniverseRuntime.options();
        return new UniverseOptions(d.maxRetained(), d.maxMounted(), 16, 4096, d.maxDiskGiB(),
            d.minimumFreeGiB(), d.gcGraceMinutes(), d.mirrorChance(), d.ordinaryRetention(), d.baseRetention(),
            d.greenGunChance(), d.extraOres(), d.ordinaryRuinChance(), d.baseRuinChance(), d.decayChance(),
            d.decayLoss(), d.capture());
    }
    /** Exercise the public discovery flow before native opening; rejection must have no identity side effects. */
    private static void discoveryAdmission(UniverseRuntime runtime, DamagePlayer owner) {
        require(UniverseBorders.radius(UniverseRuntime.options()) == 1448D,
            "Discovery regression uses the ordinary default border crossing a chunk midpoint");
        var created = new ArrayList<UUID>();
        try {
            discoveryCase(runtime, owner, 1231, 54513, true, created);
            discoveryCase(runtime, owner, 1231, 5451, true, created);
            discoveryCase(runtime, owner, -123456, -54513, true, created);
            discoveryCase(runtime, owner, 29_999_984, 0, false, created);
            discoveryCase(runtime, owner, 0, -29_999_985, false, created);
            System.out.println("UNIVERSE_BORDER_EXACT_DISCOVERY_ADMISSION_PASS");
        } finally {
            for (UUID id : created) {
                var entry = runtime.catalog().get(id);
                require(runtime.manage(owner, id, entry.revision(), "DELETE"), "Delete unmounted discovery fixture");
            }
            UniverseTravel.forget(owner);
        }
    }
    private static void discoveryCase(UniverseRuntime runtime, DamagePlayer owner, int x, int z,
            boolean allowed, List<UUID> created) {
        var stack = new ItemStack(ModItems.RICK_PORTAL_GUN.get());
        UniverseAsyncTravelRuntimeProbe.installAnchor(stack);
        owner.setItemInHand(InteractionHand.MAIN_HAND, stack);
        // Discovery checks the full opening quote before border admission. This fake opener never pays.
        var tier = ModItems.RICK_PORTAL_GUN.get().tier();
        PortalGunData.setEnergy(stack, Integer.MAX_VALUE, tier);
        PortalGunData.setFluid(stack, 8, tier);
        var requested = new PortalGunData.Target(x, 240, z, UniverseTravel.discovery(false), false);
        PlayerPortalTarget.save(owner, requested, PlayerPortalTarget.distance(owner));
        int before = runtime.catalog().all().size();
        boolean[] called = {false};
        var result = UniverseTravel.open(owner, stack, requested, InteractionHand.MAIN_HAND, ignored -> {},
            (target, callback) -> { called[0] = true; return PortalPairService.OpenResult.OPENED; });
        var entry = runtime.catalog().discovered(requested.dimension());
        if (entry != null) created.add(entry.id());
        String location = " at " + x + "," + z;
        require(called[0] == allowed, "Discovery admits the exact requested coordinate" + location);
        require(result == (allowed ? PortalPairService.OpenResult.OPENED : PortalPairService.OpenResult.FAILED),
            "Discovery result matches border admission" + location);
        require(runtime.catalog().all().size() == before + (allowed ? 1 : 0),
            "Rejected discovery creates no universe identity" + location);
        var actual = PlayerPortalTarget.target(owner, owner.level().dimension().location());
        require(actual.dimension().equals(allowed ? entry.dimension() : requested.dimension()),
            "Rejected discovery leaves the gun's discovery target unchanged" + location);
        if (allowed) {
            require(runtime.catalog().openingUses(entry.id()) == 8 && !runtime.catalog().canShare(entry.id()),
                "A synthetic OPENED result never settles a first portal");
            runtime.validate(owner, entry.id(), x - 1448, z - 1448);
            runtime.validate(owner, entry.id(), x + 1447, z + 1447);
            rejectBorder(() -> runtime.validate(owner, entry.id(), x - 1449, z));
            rejectBorder(() -> runtime.validate(owner, entry.id(), x, z + 1448));
            rejectBorder(() -> runtime.validate(owner, entry.id(), 0, 0));
            // Reusing an already resolved intent must still reject before rewriting the new gun target.
            var replay = new PortalGunData.Target(x + 1448, 240, z, requested.dimension(), false);
            PlayerPortalTarget.save(owner, replay, PlayerPortalTarget.distance(owner));
            called[0] = false;
            var repeated = UniverseTravel.open(owner, stack, replay, InteractionHand.MAIN_HAND, ignored -> {},
                (target, callback) -> { called[0] = true; return PortalPairService.OpenResult.OPENED; });
            require(repeated == PortalPairService.OpenResult.FAILED && !called[0], "Resolved intent still applies exact admission");
            require(PlayerPortalTarget.target(owner, owner.level().dimension().location()).dimension().equals(replay.dimension()),
                "Rejected resolved intent leaves the gun target unchanged");
            require(runtime.catalog().all().size() == before + 1, "Repeated intent never creates another identity");
        }
    }
    /** The live vanilla wall is authoritative even when the config snapshot describes another size. */
    private static void mountedAdmission(UniverseRuntime runtime, DamagePlayer owner, ServerLevel level, UUID id) {
        var border = level.getWorldBorder();
        require(UniverseBorders.inside(48, 0, UniverseRuntime.options()), "Config permits the smaller-wall fixture target");
        rejectBorder(() -> runtime.validate(owner, id, 48, 0));
        border.setCenter(100, 0);
        runtime.validate(owner, id, 100, 0);
        rejectBorder(() -> runtime.validate(owner, id, 0, 0));
        border.setCenter(0, 0);
        border.setSize(4096);
        require(!UniverseBorders.inside(1600, 0, UniverseRuntime.options()), "Config rejects the larger-wall fixture target");
        runtime.validate(owner, id, 1600, 0);
        UniverseBorders.configure(level, smallWall());
        System.out.println("UNIVERSE_BORDER_MOUNTED_NATIVE_ADMISSION_PASS");
    }
    private static void rejectBorder(Runnable operation) {
        try { operation.run(); }
        catch (IllegalArgumentException rejected) {
            require("BORDER".equals(rejected.getMessage()), "Rejection comes from the border policy");
            return;
        }
        throw new AssertionError("Admission must follow the mounted native wall");
    }
    private static void load(ServerLevel level, int x, int z) {
        require(level.getChunk(x, z).getStatus() == ChunkStatus.FULL,
            "Native FULL terrain loads at " + x + "," + z);
    }
    private static void quotaNoLongerHidesTerrain(MinecraftServer server, ServerLevel level, UUID id) {
        long limit = UniverseRuntime.options().maxChunks();
        require(limit <= 100_000, "Use the ordinary finite test-server chunk setting for this fixture");
        var historical = new ArrayList<Long>();
        for (int x = 0; x <= limit; x++) historical.add(ChunkPos.asLong(100_000 + x, 100_000));
        var quota = UniverseQuota.get(server);
        require(quota.reserve(id, historical, Long.MAX_VALUE), "Install old saved reservation ledger fixture");
        require(quota.count(id) > limit, "Fixture really exceeds the configured historical chunk count");
        load(level, 6, 0);
        require(Arrays.stream(level.getChunk(6, 0).getSections()).anyMatch(section -> !section.hasOnlyAir()),
            "Outside terrain contains generated sections after the old limit");
        System.out.println("UNIVERSE_BORDER_EXCEEDED_QUOTA_TERRAIN_PASS reserved=" + quota.count(id));
    }
    private static void clear(ServerLevel level, int fromX, int toX) {
        for (int x = fromX; x <= toX; x++) for (int y = 239; y <= 244; y++) for (int z = 4; z <= 12; z++)
            level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 2);
    }
    private static void collision(DamagePlayer player, boolean expectedWall) {
        AABB box = player.getBoundingBox();
        require(player.level().getWorldBorder().isInsideCloseToBorder(player, box.expandTowards(2, 0, 0)) == expectedWall,
            "Native border-shape selection must respect only this player's permission");
        Vec3 actual = Entity.collideBoundingBox(player, new Vec3(2, 0, 0), box, player.level(), List.of());
        require(expectedWall ? actual.x < .3 : actual.x == 2D,
            "Native horizontal collision " + (expectedWall ? "stops the ordinary player" : "lets the authorized player through") + ": " + actual);
    }
    private static void damage(DamagePlayer player, boolean expectedDamage) throws ReflectiveOperationException {
        // FakePlayer is deliberately invulnerable; this fixture removes only that fake-player shortcut
        // and the initial login grace so vanilla baseTick/hurt plus actual Forge event handlers run.
        var grace = ServerPlayer.class.getDeclaredField("f_8921_"); grace.setAccessible(true); grace.setInt(player, 0);
        player.setHealth(20); player.invulnerableTime = 0; player.baseTick();
        float first = player.getHealth();
        require(expectedDamage ? first < 20 : first == 20, "Outside-border native damage is permission-specific");
        player.invulnerableTime = 0; player.baseTick();
        require(expectedDamage ? player.getHealth() < first : player.getHealth() == first,
            "Forced outside arrival keeps taking native border damage; authorized crossing does not");
    }
    private static void mixedBoat(ServerLevel level, DamagePlayer ordinary, DamagePlayer authorized, UUID universe) {
        var boat = new Boat(level, 31, 240, 8);
        require(level.addFreshEntity(boat), "Mixed-passenger fixture uses a registered native boat");
        try {
            require(authorized.startRiding(boat, true) && ordinary.startRiding(boat, true)
                    && boat.getControllingPassenger() == authorized,
                "Authorized driver and ordinary rear passenger occupy the same native boat");
            AABB box = boat.getBoundingBox();
            require(!UniverseBorders.exempt(boat)
                    && level.getWorldBorder().isInsideCloseToBorder(boat, box.expandTowards(2, 0, 0)),
                "Mixed-passenger boat retains the native border collision shape");
            require(Entity.collideBoundingBox(boat, new Vec3(2, 0, 0), box, level, List.of()).x < 2D,
                "Native border stops a boat carrying any ordinary player");
            ordinary.stopRiding();
            require(UniverseBorders.exempt(boat)
                    && !level.getWorldBorder().isInsideCloseToBorder(boat, box.expandTowards(2, 0, 0)),
                "Authorized driver alone removes only that boat's border collision shape");
            require(Entity.collideBoundingBox(boat, new Vec3(2, 0, 0), box, level, List.of()).x == 2D,
                "Native collision lets the authorized driver's boat pass");
            require(!UniverseBorders.get(level.getServer()).has(ordinary.getUUID(), universe),
                "Riding with an authorized player never grants the ordinary passenger a pass");
        } finally {
            boat.ejectPassengers(); boat.discard();
            ordinary.moveTo(31.5, 240, 8, 0, 0); authorized.moveTo(31.5, 240, 8, 0, 0);
        }
    }
    private static void packet(DamagePlayer player, double size) {
        var original = new ClientboundSetBorderSizePacket(player.server.overworld().getWorldBorder());
        var actual = UniverseBorders.broadcast(player, original);
        require(actual instanceof ClientboundInitializeBorderPacket, "Global overworld edits become this player's complete border snapshot");
        var border = (ClientboundInitializeBorderPacket)actual;
        require(border.getNewSize() == size && border.getNewCenterX() == 0 && border.getNewCenterZ() == 0,
            "Personal packet exposes the correct centered wall size");
        require(border.getWarningBlocks() == 0 && border.getWarningTime() == 0, "No added border warning overlay");
        if (size > 60_000_000) require(border.getNewAbsoluteMaxSize() == Integer.MAX_VALUE,
            "Authorized view also removes the smaller absolute client border clamp");
    }
    private static void entityInteraction(ServerLevel level, DamagePlayer ordinary, DamagePlayer authorized) {
        var pig = new Pig(EntityType.PIG, level); pig.moveTo(49, 240, 8, 0, 0);
        require(level.addFreshEntity(pig), "Outside entity interaction target is registered in the actual level");
        try {
            ordinary.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SADDLE));
            ordinary.connection.handleInteract(ServerboundInteractPacket.createInteractionPacket(pig, false, InteractionHand.MAIN_HAND));
            require(!pig.isSaddled(), "Native entity interaction packet remains blocked for an ordinary outside player");
            authorized.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SADDLE));
            authorized.connection.handleInteract(ServerboundInteractPacket.createInteractionPacket(pig, false, InteractionHand.MAIN_HAND));
            require(pig.isSaddled(), "Authorized outside player reaches the native pig interaction through the actual packet handler");
        } finally { pig.discard(); }
    }
    private static PortalEntity[] open(MinecraftServer server, ServerLevel level, DamagePlayer owner) {
        owner.moveTo(8, 240, 8, 0, 0);
        var gun = ModItems.EVIL_MORTY_PORTAL_GUN.get(); var stack = new ItemStack(gun);
        UniverseAsyncTravelRuntimeProbe.installAnchor(stack);
        owner.setItemInHand(InteractionHand.MAIN_HAND, stack);
        PortalGunData.setEnergy(stack, Integer.MAX_VALUE, gun.tier()); PortalGunData.setFluid(stack, 40, gun.tier());
        var target = new PortalGunData.Target(80, 240, 8, level.dimension().location(), false);
        PlayerPortalTarget.save(owner, target, PlayerPortalTarget.distance(owner));
        var result = UniverseTravel.open(owner, stack, target, InteractionHand.MAIN_HAND, ignored -> {},
            (chosen, callback) -> PortalPairService.open(owner, stack, gun, chosen, InteractionHand.MAIN_HAND, callback));
        require(result == PortalPairService.OpenResult.OPENED, "Native yellow pair opens across the personal wall: " + result);
        var sources = server.overworld().getEntitiesOfClass(PortalEntity.class,
            new AABB(-16, 230, -16, 32, 250, 32), portal -> portal.ownerId().equals(owner.getUUID()));
        require(sources.size() == 1, "Native pair created exactly one source endpoint");
        var source = sources.get(0); var destination = PortalPairService.partner(source);
        require(destination != null, "Registered native partner exists");
        return new PortalEntity[]{source, destination};
    }
    /** Test the shot's actual endpoints, collision checks and traversal at the native ready callback. */
    static void crossOffset(ServerPlayer owner, ServerLevel level, PortalGunData.Target requested) {
        var portals = owner.serverLevel().getEntitiesOfClass(PortalEntity.class,
            owner.getBoundingBox().inflate(24), portal -> portal.ownerId().equals(owner.getUUID()));
        require(portals.size() == 1, "One source endpoint exists for the green shot");
        var source = portals.get(0);
        var exit = PortalPairService.partner(source);
        require(exit != null && exit.level() == level, "Far green destination exists in the resolved universe");
        var guest = new DamagePlayer(owner.serverLevel(), UUID.randomUUID(), "FarTraveller");
        try {
            require(source.transmissionEnabled() && exit.transmissionEnabled(), "Both green endpoints are ready");
            guest.moveTo(source.getX(), source.getY() - guest.getBbHeight() / 2, source.getZ(), 0, 0);
            var result = PortalTeleportService.tryTeleport(guest, source);
            require(result == PortalTeleportService.TraversalResult.TELEPORTED && guest.level() == level,
                "Far green traversal must succeed: " + result);
            require(Math.abs(guest.getX() - requested.x()) < 4 && Math.abs(guest.getZ() - requested.z()) < 4
                && level.getWorldBorder().isWithinBounds(guest.getBoundingBox()) && !UniverseBorders.exempt(guest),
                "Actual arrival inside the shifted border needs no exemption: " + guest.position());
            System.out.println("UNIVERSE_OFFSET_GREEN_TRAVERSED_PASS position=" + guest.position() + " result=" + result);
        } finally {
            remove(owner.server, guest);
        }
    }
    private static void diskReload(MinecraftServer server, UUID player, UUID universe) throws Exception {
        server.overworld().getDataStorage().save();
        var file = server.getWorldPath(LevelResource.ROOT).resolve("data/rick_technology_addon_border_passes.dat");
        var saved = NbtIo.readCompressed(file.toFile());
        require(UniverseBorders.load(saved.getCompound("data")).has(player, universe),
            "Actual compressed SavedData file retains the player/universe permission");
    }
    private static void remove(MinecraftServer server, DamagePlayer player) {
        ((ServerLevel)player.level()).removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        UniverseRuntime.get(server).playerChanged(player, false);
    }
    private static CompletableFuture<Void> awaitDeletion(MinecraftServer server, UniverseRuntime runtime, UUID universe, UUID player) {
        var done = new CompletableFuture<Void>();
        Consumer<TickEvent.ServerTickEvent> listener = new Consumer<>() {
            int ticks;
            @Override public void accept(TickEvent.ServerTickEvent event) {
                if (event.getServer() != server || event.phase != TickEvent.Phase.END) return;
                try {
                    if (runtime.catalog().get(universe).state() == UniverseCatalog.State.DELETED) {
                        require(!UniverseBorders.get(server).has(player, universe), "Actual universe deletion removes its personal permissions");
                        System.out.println("UNIVERSE_BORDER_DELETION_PASS"); done.complete(null);
                    } else if (++ticks > 2400) throw new AssertionError("Border fixture deletion timed out: " + runtime.status(universe));
                } catch (Throwable failure) { done.completeExceptionally(failure); }
                if (done.isDone()) MinecraftForge.EVENT_BUS.unregister(this);
            }
        };
        MinecraftForge.EVENT_BUS.addListener(listener); return done;
    }
    private static final class DamagePlayer extends FakePlayer {
        DamagePlayer(ServerLevel level, UUID id, String name) {
            super(level, new GameProfile(id, name));
            // Forge's FakePlayer handler makes teleport and handleInteract no-ops. Preserve native
            // movement and interaction here; only the absent client's outgoing packets are dropped.
            connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), this) {
                @Override public void send(Packet<?> packet) {}
                @Override public void send(Packet<?> packet, PacketSendListener listener) {}
            };
        }
        @Override public boolean isInvulnerableTo(DamageSource source) { return false; }
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
