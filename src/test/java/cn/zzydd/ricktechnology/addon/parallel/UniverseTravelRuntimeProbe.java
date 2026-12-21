package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.mixin.ParallelRespawnAccess;
import cn.zzydd.ricktechnology.addon.network.UniversePackets;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Disposable Forge-only probe. Real player migration/PlayerList/packet handling, no socket or visual claim. */
public final class UniverseTravelRuntimeProbe {
    private UniverseTravelRuntimeProbe() { }
    public static CompletableFuture<Void> run(MinecraftServer server) {
        UniverseRuntime runtime = UniverseRuntime.get(server);
        UUID owner = UUID.randomUUID();
        var kind = UniverseCatalog.Kind.valueOf(System.getProperty("parallel.travelKind", "SAME_SEED_FRESH"));
        var entry = runtime.catalog().discover(owner, UniverseTravel.discovery(false), kind,
            server.overworld().getSeed(), UniverseCatalog.Theme.PRISTINE, new ChunkPos(0, 0), 100);
        Fixture fixture;
        try { fixture = new Fixture(server, entry.id(), owner); }
        catch (ReflectiveOperationException failure) { return CompletableFuture.failedFuture(failure); }
        return runtime.prepare(entry.id(), UniverseDimension.OVERWORLD, new ChunkPos(0, 0))
            .thenComposeAsync(overworld -> UniversePortals.load(overworld, new BlockPos(8, 180, 8), 32, () -> true)
                .thenAccept(area -> {
                    try (area) {
                        fixture.overworld = overworld;
                        fixture.player.setRespawnPosition(Level.OVERWORLD, new BlockPos(3, 80, 5), 17, true, false);
                        fixture.player.teleportTo(overworld, 8.125, 180.75, 8.875, 137, -24);
                        fixture.player.setNoGravity(true);
                        require(ExpeditionService.active(fixture.player), "Native departure starts expedition");
                        fixture.first = UniverseRespawns.fallback(EntityIdentity.data(fixture.player), entry.id()).orElseThrow();
                        require(fixture.first.x() == 8.125 && fixture.first.y() == 180.75 && fixture.first.pitch() == -24, "Actual first arrival is exact");
                        require(!runtime.catalog().hasVisited(owner, entry.id(), UniverseDimension.NETHER), "Preparation is not a visit");
                        require("UNVISITED".equals(UniverseTravel.accessError(fixture.player, fixture.gun,
                            entry.dimension(UniverseDimension.NETHER), runtime.catalog())), "Unknown child cannot be gun-targeted");
                    }
                }), server)
            .thenComposeAsync(ignored -> runtime.prepare(entry.id(), UniverseDimension.NETHER, new ChunkPos(0, 0)), server)
            .thenComposeAsync(nether -> {
                fixture.nether = nether;
                require(!runtime.catalog().hasVisited(owner, entry.id(), UniverseDimension.NETHER), "Mounted child still unvisited");
                var attempt = UniverseTransitions.before(fixture.player, nether);
                UniverseTransitions.after(fixture.player, fixture.player, attempt);
                require(!runtime.catalog().hasVisited(owner, entry.id(), UniverseDimension.NETHER), "Rejected movement cannot grant visit");
                return UniversePortals.load(fixture.overworld, new BlockPos(80, 100, 80), 32, () -> true);
            }, server)
            .thenComposeAsync(area -> nativeNether(fixture, area), server)
            .thenComposeAsync(ignored -> await(server, () -> fixture.connection.waits.size() >= 2,
                "Nether preparation completion packet"), server)
            .thenComposeAsync(ignored -> nativeNetherReturn(fixture), server)
            .thenComposeAsync(ignored -> {
                require(fixture.connection.waits.get(0).waiting() && !fixture.connection.waits.get(1).waiting()
                    && fixture.connection.waits.get(0).request() == fixture.connection.waits.get(1).request(),
                    "Nether loading screen spans the actual request");
                require(runtime.catalog().hasVisited(owner, entry.id(), UniverseDimension.NETHER), "Real native door grants child visit");
                require(UniverseTravel.accessError(fixture.player, fixture.gun, entry.dimension(UniverseDimension.NETHER), runtime.catalog()) == null,
                    "Visited child becomes gun-targetable");
                require(ExpeditionService.active(fixture.player), "Child transfer does not settle expedition");
                require(UniverseRespawns.fallback(EntityIdentity.data(fixture.player), entry.id()).orElseThrow().equals(fixture.first),
                    "Subsequent portal cannot change fallback");
                require(fixture.nether.getWorldBorder().getSize() == fixture.overworld.getWorldBorder().getSize(), "Nether border numerical radius");
                return UniversePortals.load(fixture.nether, fixture.anchor, 32, () -> true);
            }, server)
            .thenComposeAsync(area -> {
                try (area) {
                    anchor(fixture.nether, fixture.anchor);
                    fixture.player.setRespawnPosition(fixture.nether.dimension(), fixture.anchor, 22, false, false);
                    require(UniverseRespawns.retainedUniverses(EntityIdentity.data(fixture.player)).equals(Set.of(entry.id())),
                        "Independent anchor retains universe");
                }
                return nativeEnd(fixture);
            }, server)
            .thenComposeAsync(end -> {
                fixture.end = end;
                return UniversePortals.load(end, ServerLevel.END_SPAWN_POINT, 32, () -> true);
            }, server)
            .thenComposeAsync(area -> {
                try (area) {
                    require(fixture.player.level() == fixture.end, "Real EndPortalBlock committed same-universe entry");
                    require(!cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement.CHANNELS.pending(fixture.player),
                        "Real third arrival awarded the expedition advancement");
                    require(fixture.player.getRespawnDimension().equals(fixture.nether.dimension()), "End keeps this universe's anchor");
                    UniverseRespawns.endExit(fixture.player);
                }
                return await(server, () -> fixture.player.wonGame, "Parallel End credits");
            }, server)
            .thenComposeAsync(ignored -> {
                require(fixture.connection.credits.equals(List.of(1F)), "First exit requests shared vanilla credits");
                require(((ParallelRespawnAccess) fixture.player).rtaddon$seenCredits(), "Native global seenCredits updated");
                fixture.player.connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                return await(server, () -> fixture.players.get(owner) != fixture.player, "Credits close returns through native packet respawn");
            }, server)
            .thenComposeAsync(ignored -> {
                fixture.player = fixture.players.get(owner);
                fixture.player.setNoGravity(true);
                require(fixture.player.level() == fixture.nether, "End exit returns to local Nether anchor, not native overworld");
                require(fixture.nether.getBlockState(fixture.anchor).getValue(RespawnAnchorBlock.CHARGE) == 2, "End exit does not consume charge");
                require(ExpeditionService.active(fixture.player), "Credits do not settle parallel expedition");
                require(((ParallelRespawnAccess) fixture.player).rtaddon$seenCredits(), "Seen credits survives replacement");
                fixture.player.setHealth(0);
                return UniverseRespawns.requestRespawn(fixture.player, false);
            }, server)
            .thenCompose(replacement -> {
                fixture.player = replacement; replacement.setNoGravity(true);
                require(replacement.level() == fixture.nether, "Death returns to own anchor");
                require(fixture.nether.getBlockState(fixture.anchor).getValue(RespawnAnchorBlock.CHARGE) == 1, "Death consumes exactly one native charge");
                fixture.nether.setBlock(fixture.anchor, Blocks.AIR.defaultBlockState(), 3);
                replacement.setHealth(0);
                return UniverseRespawns.requestRespawn(replacement, false);
            })
            .thenAccept(replacement -> {
                fixture.player = replacement; replacement.setNoGravity(true);
                require(replacement.level() == fixture.overworld, "Missing anchor uses personal fallback dimension");
                require(replacement.getX() == fixture.first.x() && replacement.getY() == fixture.first.y()
                    && replacement.getZ() == fixture.first.z() && replacement.getYRot() == fixture.first.yaw()
                    && replacement.getXRot() == fixture.first.pitch(), "Fallback is exact, not shared spawn or safe surface");
                require(UniverseRespawns.retainedUniverses(EntityIdentity.data(replacement)).isEmpty(), "Invalid anchor releases GC reference, fallback does not retain");
                replacement.teleportTo(server.overworld(), 3.5, 80, 5.5, 17, 0);
                require(replacement.getRespawnDimension().equals(Level.OVERWORLD) && replacement.getRespawnPosition().equals(new BlockPos(3, 80, 5)),
                    "Native bed restored after parallel death/credits");
                require(!ExpeditionService.active(replacement), "Actual native return settles expedition");
                require(!cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement.RETURN.pending(replacement),
                    "Actual successful native settlement awarded the return advancement");
                System.out.println("ADVANCEMENT_EXPEDITION_PASS completed three dimensions and native settlement");
                System.out.println("UNIVERSE_TRAVEL_RESPAWN_PASS: portal/search/create, visits, fallback, anchor, credits packet, clone, native restoration, GC");
            }).whenCompleteAsync((ignored, failure) -> fixture.close(), server);
    }
    private static CompletableFuture<Void> nativeNetherReturn(Fixture fixture) {
        ProbePlayer player = (ProbePlayer)fixture.player;
        int before = fixture.connection.waits.size();
        BlockPos portal = null;
        for (BlockPos pos : BlockPos.betweenClosed(player.blockPosition().offset(-2, -1, -2),
                player.blockPosition().offset(2, 2, 2))) {
            var chunk = fixture.nether.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk != null && chunk.getBlockState(pos).is(Blocks.NETHER_PORTAL)) { portal = pos.immutable(); break; }
        }
        require(portal != null, "Actual arrival portal found");
        final BlockPos entrance = portal;
        // Standing inside a vanilla portal refreshes its cooldown. Step away like a real player.
        BlockPos waiting = entrance.offset(6, 6, 6);
        anchor(fixture.nether, waiting); // Disposable safe waiting pad, outside the real portal frame.
        player.teleportTo(fixture.nether, waiting.getX() + .5, waiting.getY() + 1, waiting.getZ() + .5, 0, 0);
        return await(fixture.server, new BooleanSupplier() {
            long returnRequest;
            int contacts;
            boolean reentered;
            long nanos;
            int observations;
            @Override public boolean getAsBoolean() {
                fixture.connection.acknowledgeTeleport();
                // Native portal time can survive the outward trip. Count the actual wait packets,
                // not our simulated contacts, and allow both packets between two observations.
                var waits = fixture.connection.waits;
                require(waits.size() <= before + 2, "Unexpected extra return loading packet");
                if (returnRequest == 0 && waits.size() > before) {
                    var begin = waits.get(before);
                    require(reentered && begin.waiting(), "Return preparation starts its own loading screen");
                    returnRequest = begin.request();
                    nanos = System.nanoTime();
                    System.out.println("BETA8_NETHER_RETURN_BEGIN request=" + returnRequest + " contacts=" + contacts);
                }
                if (++observations % 200 == 0) System.out.println("BETA8_RETURN_STATE cooldown=" +
                    player.getPortalCooldown() + " contacts=" + contacts + " request=" + returnRequest + " pos=" + player.position());
                if (returnRequest != 0 && player.level() == fixture.overworld) {
                    if (waits.size() < before + 2) return false;
                    var end = waits.get(before + 1);
                    require(!end.waiting() && end.request() == returnRequest, "Return request closes its own loading screen");
                    require(ExpeditionService.active(player), "Same-universe Nether return does not settle expedition");
                    System.out.println("BETA8_NETHER_RETURN_PASS elapsedMs=" + (System.nanoTime() - nanos) / 1_000_000
                            + " request=" + returnRequest);
                    return true;
                }
                require(player.level() == fixture.nether, "Return stays in source until actual transfer");
                if (returnRequest != 0) return false;
                if (player.isOnPortalCooldown()) { player.cooldownTick(); return false; }
                if (!reentered) {
                    player.teleportTo(fixture.nether, entrance.getX() + .5, entrance.getY(), entrance.getZ() + .5, 0, 0);
                    reentered = true;
                }
                player.portalTick(entrance);
                contacts++;
                return false;
            }
        }, "Real Nether-to-Overworld return").orTimeout(120, java.util.concurrent.TimeUnit.SECONDS);
    }
    private static CompletableFuture<ServerLevel> nativeEnd(Fixture fixture) {
        ServerPlayer player = fixture.player;
        BlockPos entrance = fixture.anchor.offset(4, 1, 0);
        fixture.nether.setBlock(entrance, Blocks.END_PORTAL.defaultBlockState(), 3);
        player.teleportTo(fixture.nether, entrance.getX() + .5, entrance.getY() + .4, entrance.getZ() + .5, 0, 0);
        int before = fixture.connection.waits.size();
        fixture.nether.getBlockState(entrance).entityInside(fixture.nether, entrance, player);
        require(fixture.connection.waits.size() == before + 1, "End waiting packet sent before arena preparation");
        long request = fixture.connection.waits.get(before).request();
        UniversePortals.cancel(player, request + 1);
        require(fixture.connection.waits.size() == before + 1, "Wrong token cannot cancel current request");
        UniversePortals.cancel(player, request);
        require(!fixture.connection.waits.get(before + 1).waiting() && player.level() == fixture.nether,
            "Cancel closes preparation without a fake dimension change");
        fixture.nether.getBlockState(entrance).entityInside(fixture.nether, entrance, player);
        require(fixture.connection.waits.size() == before + 2, "Standing in canceled End portal cannot immediately reopen screen");
        player.teleportTo(fixture.nether, entrance.getX() + 10, entrance.getY(), entrance.getZ(), 0, 0);
        return await(fixture.server, () -> true, "Leave canceled portal").thenComposeAsync(ignored -> {
            player.teleportTo(fixture.nether, entrance.getX() + .5, entrance.getY() + .4, entrance.getZ() + .5, 0, 0);
            fixture.nether.getBlockState(entrance).entityInside(fixture.nether, entrance, player);
            require(fixture.connection.waits.size() == before + 3, "Reenter starts a new generation");
            return await(fixture.server, () -> UniverseDimension.of(player.level()) == UniverseDimension.END
                && fixture.connection.waits.size() >= before + 4, "Actual End portal admission");
        }, fixture.server).thenComposeAsync(ignored -> {
            require(!fixture.connection.waits.get(before + 3).waiting(), "End preparation completion packet");
            ServerLevel end = player.serverLevel();
            require(!UniversePortals.canIgnite(end), "Parallel End does not gain Nether ignition permission");
            long started = System.nanoTime();
            player.teleportTo(fixture.nether, entrance.getX() + .5, entrance.getY() + .4, entrance.getZ() + .5, 0, 0);
            fixture.nether.getBlockState(entrance).entityInside(fixture.nether, entrance, player);
            return await(fixture.server, () -> player.level() == end && fixture.connection.waits.size() >= before + 6,
                "Warm End portal").thenApply(done -> {
                    System.out.println("BETA7_PORTAL_WAIT_PASS: early start, token validation, cancel/reenter, actual End block, paired finish; warmMs="
                        + (System.nanoTime() - started) / 1_000_000);
                    return end;
                });
        }, fixture.server);
    }
    static void portal(net.minecraft.world.level.LevelAccessor level, BlockPos inside) {
        frame(level, inside);
        net.minecraft.world.level.portal.PortalShape.findEmptyPortalShape(level, inside, Direction.Axis.X)
            .orElseThrow(() -> new AssertionError("Fixture Nether frame is invalid")).createPortalBlocks();
        require(new net.minecraft.world.level.portal.PortalShape(level, inside, Direction.Axis.X).isComplete(),
            "Fixture Nether portal survived construction");
    }
    static void frame(net.minecraft.world.level.LevelAccessor level, BlockPos inside) {
        // Finish the frame and clear its interior before igniting. Interleaving portal blocks
        // and frame updates destroys the incomplete portal through native updateShape.
        for (int x = -1; x <= 2; x++) for (int y = -1; y <= 3; y++) {
            boolean frame = x == -1 || x == 2 || y == -1 || y == 3;
            level.setBlock(inside.offset(x, y, 0), frame ? Blocks.OBSIDIAN.defaultBlockState()
                : Blocks.AIR.defaultBlockState(), 3);
        }
    }
    private static CompletableFuture<Void> nativeNether(Fixture fixture, UniversePortals.Area area) {
        BlockPos entrance = new BlockPos(80, 100, 80);
        ProbePlayer player = (ProbePlayer) fixture.player;
        try {
            frame(fixture.overworld, entrance);
            player.teleportTo(fixture.overworld, 80.5, 100, 80.5, 0, 0);
            ignite(player, entrance);
            require(fixture.overworld.getBlockState(entrance).is(Blocks.NETHER_PORTAL),
                "Real FlintAndSteelItem must ignite owned parallel frame, not only direct createPortalBlocks");
            System.out.println("BETA7_FLINT_IGNITION_PASS kind=" + System.getProperty("parallel.travelKind", "SAME_SEED_FRESH"));
            require(player.getPortalWaitTime() == 80 && !player.isOnPortalCooldown(), "Native survival portal wait");
        } catch (Throwable failure) {
            area.close();
            return CompletableFuture.failedFuture(failure);
        }
        return await(fixture.server, new BooleanSupplier() {
            int contacts;
            @Override public boolean getAsBoolean() {
                if (player.level() == fixture.nether) return true;
                require(player.level() == fixture.overworld && !player.isRemoved() && player.isAlive(), "Portal source player remains valid");
                require(fixture.server.getPlayerList().getPlayer(player.getUUID()) == player
                    && player.connection.isAcceptingMessages(), "Portal player is registered and connected");
                var chunk = fixture.overworld.getChunkSource().getChunkNow(entrance.getX() >> 4, entrance.getZ() >> 4);
                require(chunk != null && chunk.getBlockState(entrance).is(Blocks.NETHER_PORTAL), "Portal entrance remains FULL and live");
                if (contacts <= player.getPortalWaitTime()) {
                    player.portalTick(entrance);
                    contacts++;
                    if (contacts <= player.getPortalWaitTime())
                        require(!player.isOnPortalCooldown() && player.level() == fixture.overworld, "Native portal wait is not bypassed");
                    else {
                        require(player.isOnPortalCooldown(), "Native wait reached the dimension-change hook");
                        System.out.println("BETA6_TRAVEL_NETHER_WAIT_PASS contacts=" + contacts
                            + " registered=true sourceFull=true entrance=" + entrance
                            + " target=" + UniversePortals.targetPosition(player, fixture.nether, UniverseDimension.NETHER, false));
                    }
                }
                return player.level() == fixture.nether;
            }
        }, "Same-universe native Nether portal").whenComplete((ignored, failure) -> area.close());
    }
    private static void ignite(ServerPlayer player, BlockPos inside) {
        var previous = player.getMainHandItem();
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.FLINT_AND_STEEL));
        try {
            var hit = new net.minecraft.world.phys.BlockHitResult(
                net.minecraft.world.phys.Vec3.atBottomCenterOf(inside), Direction.UP, inside.below(), false);
            var context = new net.minecraft.world.item.context.UseOnContext(player, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
            require(net.minecraft.world.item.Items.FLINT_AND_STEEL.useOn(context).consumesAction(), "Actual ignition use accepted");
        } finally { player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, previous); }
    }
    private static void anchor(ServerLevel level, BlockPos pos) {
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++)
            for (int y = -1; y <= 3; y++) level.setBlock(pos.offset(x, y, z),
                y == -1 ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(pos, Blocks.RESPAWN_ANCHOR.defaultBlockState().setValue(RespawnAnchorBlock.CHARGE, 2), 3);
    }
    private static CompletableFuture<Void> await(MinecraftServer server, BooleanSupplier condition, String name) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        Consumer<TickEvent.ServerTickEvent> listener = new Consumer<>() {
            int ticks;
            @Override public void accept(TickEvent.ServerTickEvent event) {
                if (event.getServer() != server || event.phase != TickEvent.Phase.END) return;
                try {
                    if (condition.getAsBoolean()) done.complete(null);
                    else if (++ticks > 12000) done.completeExceptionally(new AssertionError(name + " timed out"));
                } catch (Throwable failure) { done.completeExceptionally(failure); }
                if (done.isDone()) MinecraftForge.EVENT_BUS.unregister(this);
            }
        };
        MinecraftForge.EVENT_BUS.addListener(listener);
        return done;
    }
    private static final class Fixture implements AutoCloseable {
        final MinecraftServer server;
        final UUID universe, owner;
        final Map<UUID, ServerPlayer> players;
        final ProbeConnection connection;
        final ItemStack gun;
        final BlockPos anchor = new BlockPos(16, 90, 16);
        ServerPlayer player;
        ServerLevel overworld, nether, end;
        UniverseRespawns.Point first;
        @SuppressWarnings("unchecked")
        Fixture(MinecraftServer server, UUID universe, UUID owner) throws ReflectiveOperationException {
            this.server = server; this.universe = universe; this.owner = owner;
            var field = net.minecraft.server.players.PlayerList.class.getDeclaredField("f_11197_");
            field.setAccessible(true); players = (Map<UUID, ServerPlayer>) field.get(server.getPlayerList());
            player = new ProbePlayer(server, new GameProfile(owner, "TravelRespawn"));
            connection = new ProbeConnection(server, player); player.connection = connection;
            players.put(owner, player);
            gun = new ItemStack(ModItems.RICK_PORTAL_GUN.get());
            UniverseAsyncTravelRuntimeProbe.installAnchor(gun);
            player.setNoGravity(true);
        }
        @Override public void close() {
            ServerPlayer current = players.get(owner);
            if (current != null) {
                // PlayerList owns both collections; getPlayers() is an unmodifiable view.
                // Its native removal also runs Forge logout, addon cleanup and the save hooks.
                server.getPlayerList().remove(current);
                require(server.getPlayerList().getPlayer(owner) == null
                    && server.getPlayerList().getPlayers().stream().noneMatch(p -> p.getUUID().equals(owner)),
                    "Fixture cleanup removed both native player indexes");
            }
        }
    }
    /** Only supplies the missing socket-driven portal tick; no player/transfer/online overrides. */
    private static final class ProbePlayer extends ServerPlayer {
        ProbePlayer(MinecraftServer server, GameProfile profile) { super(server, server.overworld(), profile); }
        void portalTick(BlockPos entrance) {
            level().getBlockState(entrance).entityInside(level(), entrance, this);
            handleNetherPortal();
        }
        void cooldownTick() { handleNetherPortal(); }
    }
    private static final class ProbeConnection extends ServerGamePacketListenerImpl {
        final List<Float> credits = new ArrayList<>();
        final List<UniversePackets.PortalWait> waits = new ArrayList<>();
        int pendingTeleport = -1;
        ProbeConnection(MinecraftServer server, ServerPlayer player) { this(server, player, new ProbeWire()); }
        private ProbeConnection(MinecraftServer server, ServerPlayer player, ProbeWire wire) {
            super(server, wire, player);
            wire.receiver = this::send;
        }
        @Override public boolean isAcceptingMessages() { return true; }
        @Override public void send(Packet<?> packet) {
            if (packet instanceof net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket position)
                pendingTeleport = position.getId();
            if (packet instanceof ClientboundGameEventPacket event && event.getEvent() == ClientboundGameEventPacket.WIN_GAME)
                credits.add(event.getParam());
            if (packet instanceof ClientboundCustomPayloadPacket payload
                    && payload.getIdentifier().toString().equals("rick_technology_addon:universes")) {
                var data = new net.minecraft.network.FriendlyByteBuf(payload.getData().duplicate());
                if (data.readVarInt() == 6) waits.add(UniversePackets.readPortalWait(data));
            }
        }
        @Override public void send(Packet<?> packet, PacketSendListener listener) { send(packet); }
        void acknowledgeTeleport() {
            if (pendingTeleport < 0) return;
            int id = pendingTeleport; pendingTeleport = -1;
            handleAcceptTeleportPacket(new net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket(id));
        }
        @Override public void tick() { }
    }
    /** Forge PacketDistributor.PLAYER sends straight to Connection, not the listener's send override. */
    private static final class ProbeWire extends Connection {
        Consumer<Packet<?>> receiver = ignored -> {};
        ProbeWire() { super(PacketFlow.SERVERBOUND); }
        @Override public void send(Packet<?> packet) { receiver.accept(packet); }
        @Override public void send(Packet<?> packet, PacketSendListener listener) { send(packet); }
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
