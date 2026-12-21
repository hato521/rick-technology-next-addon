package cn.zzydd.ricktechnology.probe.citadel;

import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelResident;
import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelResidents;
import cn.zzydd.ricktechnology.addon.citadel.resident.FieldResidents;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import cn.zzydd.ricktechnology.addon.parallel.UniverseRuntime;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Disposable server only. Accelerates the number of calls to the production online clock, keeps real spawn,
 * transfer, combat and unload paths, and registers player fixtures solely for the duration of the checks. */
public final class FieldRickProbe {
    private static final int HEIGHT = 180;
    private final MinecraftServer server;
    private final ServerLevel world, nether, otherEnd;
    private final List<ServerPlayer> players = new ArrayList<>();
    private final List<CitadelResident> births = new ArrayList<>();
    private boolean cancelSpawn;
    private int canceled;
    private int simulatedTick;
    private int notices;

    private FieldRickProbe(ServerLevel world, ServerLevel nether, ServerLevel otherEnd) {
        this.world = world;
        this.nether = nether;
        this.otherEnd = otherEnd;
        this.server = world.getServer();
    }

    public static CompletableFuture<Void> run(MinecraftServer server) {
        check(server.getPlayerList().getPlayerCount() == 0, "requires disposable server with no real players");
        UniverseRuntime runtime = UniverseRuntime.get(server);
        UUID owner = UUID.randomUUID();
        var entry = runtime.catalog().discover(owner, new ResourceLocation("rick_technology_addon", "probe/field/" + owner),
            UniverseCatalog.Kind.SAME_SEED_FRESH, server.overworld().getSeed(), UniverseCatalog.Theme.PRISTINE, new ChunkPos(0, 0), 100);
        return runtime.prepare(entry.id(), new ChunkPos(0, 0)).thenComposeAsync(world -> {
            try {
                // Only the Overworld needs a generated play area. Mount the actual alternate identities for clock/transfer.
                var storage = server.getWorldPath(LevelResource.ROOT).resolve("field_probe_dimensions");
                var nether = WorldMountAdapter.mount(server, entry.id(), UniverseDimension.NETHER, entry.seed(),
                    storage.resolve(entry.id().toString()), true, ignored -> {});
                UUID other = UUID.randomUUID();
                var end = WorldMountAdapter.mount(server, other, UniverseDimension.END, entry.seed(),
                    storage.resolve(other.toString()), true, ignored -> {});
                var probe = new FieldRickProbe(world, nether, end);
                probe.tickets(true);
                return probe.ready(900).thenRun(probe::verify).whenComplete((ignored, error) -> probe.tickets(false));
            } catch (Exception error) {
                throw new IllegalStateException(error);
            }
        }, server);
    }

    private void tickets(boolean forced) {
        // A single radius-40 checked navigation area around either spawn pad.
        for (int x = -3; x <= 4; x++)
            for (int z = -3; z <= 3; z++) ticket(world, x, z, forced);
        ticket(nether, 0, 0, forced);
        ticket(server.overworld(), 0, 0, forced);
    }

    private static void ticket(ServerLevel level, int x, int z, boolean add) {
        ChunkPos chunk = new ChunkPos(x, z);
        if (add) level.getChunkSource().addRegionTicket(TicketType.FORCED, chunk, 2, chunk);
        else level.getChunkSource().removeRegionTicket(TicketType.FORCED, chunk, 2, chunk);
    }

    private CompletableFuture<Void> ready(int remaining) {
        if (world.isPositionEntityTicking(new BlockPos(-45, HEIGHT, -45))
            && world.isPositionEntityTicking(new BlockPos(70, HEIGHT, 52))
            && nether.isPositionEntityTicking(new BlockPos(7, 70, 0))
            && server.overworld().isPositionEntityTicking(new BlockPos(7, 100, 0))) return CompletableFuture.completedFuture(null);
        if (remaining == 0) return CompletableFuture.failedFuture(new AssertionError("field fixture chunks never ticked"));
        return CompletableFuture.completedFuture(null).thenComposeAsync(ignored -> ready(remaining - 1),
            CompletableFuture.delayedExecutor(100, TimeUnit.MILLISECONDS, server));
    }

    private void verify() {
        Difficulty old = server.getWorldData().getDifficulty();
        MinecraftForge.EVENT_BUS.register(this);
        try {
            server.setDifficulty(Difficulty.NORMAL, true);
            for (int x = -13; x <= 48; x++) for (int z = -13; z <= 13; z++) {
                BlockPos floor = new BlockPos(x, HEIGHT - 1, z);
                world.setBlock(floor, Blocks.STONE.defaultBlockState(), 2);
                for (int dy = 1; dy <= 3; dy++) world.setBlock(floor.above(dy), Blocks.AIR.defaultBlockState(), 2);
            }
            ServerPlayer first = player(0), second = player(16), third = player(36);
            FieldResidents state = (FieldResidents)method(FieldResidents.class, "get", MinecraftServer.class).invoke(null, server);
            Method advance = method(FieldResidents.class, "advance", ServerPlayer.class, int.class);
            // Same UUID observed online in A Overworld, A Nether, B End. Fixture actors avoid generating a play area in B.
            var child = new CitadelRuntimeProbe.ProbePlayer(nether);
            var end = new CitadelRuntimeProbe.ProbePlayer(otherEnd);
            Connection wire = new Connection(PacketFlow.SERVERBOUND) {
                @Override public void send(Packet<?> packet) { captureNotice(packet); }
                @Override public void send(Packet<?> packet, PacketSendListener listener) { send(packet); }
            };
            end.connection = new ServerGamePacketListenerImpl(server, wire, end);
            child.setUUID(first.getUUID());
            end.setUUID(first.getUUID());
            end.setPos(0, otherEnd.getMaxBuildHeight() + 30, 0);
            step(state, advance, first, 24_000);
            step(state, advance, child, 24_000);
            step(state, advance, end, 23_999);
            check(row(state, first).getInt("Remaining") == 1 && births.isEmpty(), "71,999 across three dimensions");
            long before = otherEnd.getDayTime();
            otherEnd.setDayTime(before + 96_000);
            check(row(state, first).getInt("Remaining") == 1, "time command does not advance clock");
            step(state, advance, end, 1);
            check(row(state, first).getInt("Remaining") == 18_000, "72,000 attempts in B End");
            int[] minutes = {15, 11, 7, 3, 1, 1, 1, 1};
            for (int i = 0; i < minutes.length; i++) {
                int remaining = minutes[i] * 1_200;
                check(row(state, first).getInt("Remaining") == remaining, "retry delay " + i);
                step(state, advance, end, remaining - 1);
                check(row(state, first).getInt("Remaining") == 1, "early retry " + i);
                step(state, advance, end, 1);
            }
            check(row(state, first).getInt("Remaining") == 18_000 && row(state, first).getInt("NextDelay") == 1, "exhaustion restarts at 15 minutes");
            check(notices == (AddonConfig.settings().moreDebugInfo() ? 1 : 0), "only moreDebugInfo sends a red exhaustion toast");
            var saved = state.save(new CompoundTag());
            var restored = (FieldResidents)method(FieldResidents.class, "load", CompoundTag.class).invoke(null, saved);
            check(row(restored, first).equals(row(state, first)), "saved/reloaded clock");

            cancelSpawn = true;
            step(state, advance, first, 18_000);
            cancelSpawn = false;
            check(canceled == 1 && row(state, first).getInt("Remaining") == 13_200, "real Forge spawn cancellation");
            step(state, advance, first, 13_200);
            check(births.size() == 1 && births.get(0).isFieldResident(), "field resident spawned");
            CitadelResident actor = births.get(0);
            double distance = first.distanceToSqr(actor);
            check(distance >= 25 && distance <= 100, "5-10 block arrival");
            step(state, advance, second, 72_000);
            check(births.size() == 1 && row(state, second).getInt("Remaining") == 18_000, "two qualified players share at exactly 16");
            step(state, advance, third, 72_000);
            check(births.size() == 2, "third distant player receives a separate resident");
            second.moveTo(58, HEIGHT, 0, 0, 0);
            step(state, advance, first, 1);
            step(state, advance, second, 1);
            check(row(state, second).getInt("Remaining") == 17_999, "distant party member detaches and starts 15-minute delay");

            combat(actor, first);
            var offers = actor.getOffers().createTag();
            var equipment = equipment(actor);
            var identity = actor.getUUID();
            actor.teleportTo(7, HEIGHT, 0);
            check(actor.isAlive() && actor.getOffers().createTag().equals(offers), "same world relocation keeps goods");
            check(actor.teleportTo(nether, 7, 70, 0, Set.of(), 0, 0), "transfer to same-number Nether");
            var carried = (CitadelResident)nether.getEntity(identity);
            check(carried != null, "same-number transfer missing from entity-ticking destination by original UUID " + identity);
            check(carried.isFieldResident(), "same-number transfer lost field origin");
            check(carried.getOffers().createTag().equals(offers), "transfer changed shared goods, prices or uses");
            check(equipment(carried).equals(equipment), "transfer changed equipped and stored stacks, enchantments or gun resources");
            check((boolean)method(CitadelResident.class,"atHome",ServerLevel.class).invoke(carried,nether), "resident may remain in same-number child");
            check(carried.teleportTo(server.overworld(), 7, 100, 0, Set.of(), 0, 0), "transfer to native world");
            var foreign = (CitadelResident)server.overworld().getEntity(identity);
            check(foreign != null, "foreign copy survived");
            Object journey = field(CitadelResident.class, "journey").get(foreign);
            Method tick = method(journey.getClass(), "tick", CitadelResident.class, ServerLevel.class);
            tick.invoke(journey, foreign, server.overworld());
            for (int i=0; i<59; i++) tick.invoke(journey, foreign, server.overworld());
            check(field(journey.getClass(), "stage").get(journey).toString().equals("OBSERVING"), "observes through tick 59");
            tick.invoke(journey, foreign, server.overworld());
            check(field(journey.getClass(), "stage").get(journey).toString().equals("DRAWING"), "draws at tick 60");
            foreign.discard();
            step(state, advance, first, 1);
            check(row(state, first).getInt("Remaining") == 17_999, "disappearance releases first owner");
            CitadelResident right = births.stream().filter(r -> r.isAlive() && r.level() == world).findFirst().orElseThrow();
            MinecraftForge.EVENT_BUS.post(new ChunkEvent.Unload(world.getChunkAt(right.blockPosition())));
            check(right.isRemoved(), "actual chunk-unload listener removes actor");
            step(state, advance, third, 1);
            check(row(state, third).getInt("Remaining") == 17_999, "unload releases owner");
            var nativePlayer = new CitadelRuntimeProbe.ProbePlayer(server.overworld());
            nativePlayer.setUUID(first.getUUID());
            step(state, advance, nativePlayer, 1);
            step(state, advance, first, 1);
            check(row(state, first).getInt("Remaining") == 71_999, "new residence starts over");
            System.out.println("BETA5_FIELD_RICK_PASS moreDebugInfo=" + AddonConfig.settings().moreDebugInfo() + " redToasts=" + notices + "; 71999/72000 across A/A-nether/B-end; all eight retry intervals, Forge cancellation, NBT resume, three players, 16-block sharing/separation, unload, same/foreign transfers, 60-tick departure, skeleton/player arrows, tamed wolf and owned reputation.");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        } finally {
            MinecraftForge.EVENT_BUS.unregister(this);
            server.setDifficulty(old, true);
            for (CitadelResident resident : births) if (resident.isAlive()) resident.discard();
            for (ServerPlayer player : players) {
                index().remove(player.getUUID());
                world.removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            }
        }
    }

    private static CompoundTag equipment(CitadelResident resident) {
        CompoundTag contents = new CompoundTag();
        for (EquipmentSlot slot : EquipmentSlot.values())
            contents.put(slot.getName(), resident.getItemBySlot(slot).save(new CompoundTag()));
        for (int i = 0; i < resident.getInventory().getContainerSize(); i++)
            contents.put("stored" + i, resident.getInventory().getItem(i).save(new CompoundTag()));
        return contents;
    }

    private void captureNotice(Packet<?> packet) {
        if (!(packet instanceof ClientboundCustomPayloadPacket payload)
            || !payload.getIdentifier().toString().equals("rick_technology_addon:universes")) return;
        var data = payload.getData();
        try {
            if (data.readVarInt() != 2) return;
            if (data.readComponent().getContents() instanceof TranslatableContents text
                && text.getKey().equals("message.rick_technology_addon.field_retry")) {
                check(!data.readBoolean(), "retry toast must select error color");
                notices++;
            }
        } finally {
            data.release();
        }
    }

    private void combat(CitadelResident resident, ServerPlayer player) throws ReflectiveOperationException {
        var skeleton = EntityType.SKELETON.create(world);
        var wolf = EntityType.WOLF.create(world);
        var peer = births.get(1);
        skeleton.setPos(resident.position().add(3, 0, 0));
        wolf.setPos(resident.position().add(-2, 0, 0));
        wolf.tame(player);
        world.addFreshEntity(skeleton);
        world.addFreshEntity(wolf);
        try {
            Object mind = field(CitadelResident.class,"mind").get(resident);
            Object other = field(CitadelResident.class,"mind").get(peer);
            Field target = field(mind.getClass(),"target");
            Method select = method(mind.getClass(),"select",CitadelResident.class,ServerLevel.class,long.class);
            check(select.invoke(mind,resident,world,world.getGameTime()) == null,"field resident initially ignores visible hostile");
            resident.hurt(world.damageSources().arrow(new Arrow(world,skeleton),skeleton),1);
            check(target.get(mind) == skeleton && target.get(other) == null,"skeleton arrow targets only shooter on victim");
            resident.invulnerableTime = 0;
            resident.hurt(world.damageSources().mobAttack(wolf),1);
            check(target.get(mind) == wolf && target.get(other) == null,"tamed wolf is the attacker");
            target.set(mind,null);
            player.setPos(resident.position().add(2,0,0));
            for (int i=0;i<4;i++) {
                resident.invulnerableTime = 0;
                resident.hurt(world.damageSources().arrow(new Arrow(world,player),player),1);
                Object selected = select.invoke(mind,resident,world,world.getServer().overworld().getGameTime());
                check((selected == player) == (resident.reputation(player.getUUID()) <= -100), "player arrows respect personal threshold");
            }
            check(resident.reputation(player.getUUID()) <= -100,"four player hits reach threshold");
        } finally {
            skeleton.discard();
            wolf.discard();
        }
    }

    private ServerPlayer player(int x) {
        var player = new CitadelRuntimeProbe.ProbePlayer(world);
        player.moveTo(x + .5, HEIGHT, .5, 0, 0);
        world.addNewPlayer(player);
        players.add(player);
        index().put(player.getUUID(), player);
        return player;
    }

    @SuppressWarnings("unchecked")
    private Map<UUID,ServerPlayer> index() {
        try { return (Map<UUID,ServerPlayer>)field(PlayerList.class, "f_11197_").get(server.getPlayerList()); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    @SubscribeEvent public void joined(EntityJoinLevelEvent event) {
        if (event.getLevel() != world || !(event.getEntity() instanceof CitadelResident resident)) return;
        if (cancelSpawn) { event.setCanceled(true); canceled++; }
        else births.add(resident);
    }

    private void step(FieldResidents state, Method advance, ServerPlayer player, int ticks) throws ReflectiveOperationException {
        for (int i = 0; i < ticks; i++) advance.invoke(state, player, ++simulatedTick);
    }

    private static CompoundTag row(FieldResidents state, ServerPlayer player) {
        for (var item : state.save(new CompoundTag()).getList("Visits", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag)item;
            if (row.getUUID("Player").equals(player.getUUID())) return row;
        }
        throw new AssertionError("Missing residence");
    }

    private static Method method(Class<?> type, String name, Class<?>... arguments) throws ReflectiveOperationException {
        Method method = type.getDeclaredMethod(name, arguments);
        method.setAccessible(true);
        return method;
    }

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void check(boolean condition, String detail) {
        if (!condition) throw new AssertionError(detail);
    }
}
