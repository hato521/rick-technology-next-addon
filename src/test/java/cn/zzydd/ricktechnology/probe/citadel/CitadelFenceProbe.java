package cn.zzydd.ricktechnology.probe.citadel;

import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelResident;
import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelResidents;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import cn.zzydd.ricktechnology.addon.parallel.UniverseRuntime;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.TicketType;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.concurrent.CompletableFuture;

public final class CitadelFenceProbe {
    private final ServerLevel level;
    private final UUID universe;
    private final BlockPos feet;
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private CitadelResident trapped, idle;
    private CitadelRuntimeProbe.ProbePlayer observer;
    private int firstTick = -1, drew = -1, fired = -1, doors, elapsed;

    private CitadelFenceProbe(ServerLevel level, BlockPos feet) {
        this.level = level;
        this.feet = feet;
        universe = WorldMountAdapter.mountedId(level);
    }

    public static CompletableFuture<Void> run(MinecraftServer server) {
        return start(new CitadelFenceProbe(server.getLevel(CitadelAccess.KEY), CitadelAccess.HOME));
    }

    public static CompletableFuture<Void> runField(MinecraftServer server) {
        if (server.getPlayerList().getPlayerCount() != 0) throw new AssertionError("Requires empty disposable server");
        var runtime = UniverseRuntime.get(server);
        UUID owner = UUID.randomUUID();
        var entry = runtime.catalog().discover(owner, new ResourceLocation("rick_technology_addon", "probe/fence/" + owner),
            UniverseCatalog.Kind.SAME_SEED_FRESH, server.overworld().getSeed(), UniverseCatalog.Theme.PRISTINE, new ChunkPos(0, 0), 100);
        return runtime.prepare(entry.id(), new ChunkPos(0, 0)).thenComposeAsync(level -> {
            if (!entry.id().equals(WorldMountAdapter.mountedId(level))) throw new AssertionError("Expected a mounted numbered universe");
            return start(new CitadelFenceProbe(level, new BlockPos(0, 240, 0)));
        }, server);
    }

    private static CompletableFuture<Void> start(CitadelFenceProbe probe) {
        MinecraftForge.EVENT_BUS.register(probe);
        var chunk = new ChunkPos(probe.feet);
        probe.forceArea(chunk, true);
        if (probe.universe != null) {
            // Loaded pathfinding chunks alone do not supply an occupant for a parallel world's
            // natural entity ticks. Match the player-present condition of the field encounter.
            probe.observer = new CitadelRuntimeProbe.ProbePlayer(probe.level);
            probe.observer.setNoGravity(true);
            probe.observer.moveTo(probe.feet.getX() + 8.5, probe.feet.getY(), probe.feet.getZ() + .5, 0, 0);
            probe.level.addNewPlayer(probe.observer);
        }
        return probe.done.whenCompleteAsync((ok, failure) -> {
            MinecraftForge.EVENT_BUS.unregister(probe);
            if (probe.idle != null) probe.idle.discard();
            if (probe.trapped != null) probe.trapped.discard();
            if (probe.observer != null) probe.level.removePlayerImmediately(probe.observer, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            probe.forceArea(chunk, false);
        }, probe.level.getServer());
    }

    private void forceArea(ChunkPos center, boolean forced) {
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            var chunk = new ChunkPos(center.x + dx, center.z + dz);
            if (universe == null) level.setChunkForced(chunk.x, chunk.z, forced);
            else if (forced) level.getChunkSource().addRegionTicket(TicketType.FORCED, chunk, 2, chunk);
            else level.getChunkSource().removeRegionTicket(TicketType.FORCED, chunk, 2, chunk);
        }
    }

    @SubscribeEvent public void join(EntityJoinLevelEvent event) {
        if (event.getLevel() != level || trapped == null) return;
        var key = ForgeRegistries.ENTITY_TYPES.getKey(event.getEntity().getType());
        if (key == null || !key.toString().equals("rick_technology_addon:citadel_resident_door")) return;
        doors++;
        fired = trapped.tickCount;
        if (drew - firstTick != 100 || fired - drew != 4 || !trapped.getMainHandItem().is(ModItems.RICK_PORTAL_GUN.get())
                || !"resident".equals(trapped.getMainHandItem().getOrCreateTag().getString("probe_identity"))
                || event.getEntity().position().distanceToSqr(trapped.position()) > .02)
            done.completeExceptionally(new AssertionError("Wrong tick, gun or floor door: " + trapped.tickCount + "/" + firstTick));
    }

    @SubscribeEvent public void tick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.level != level || done.isDone()) return;
        try {
            if (++elapsed > 900) throw new AssertionError("Trapped resident never completed retirement, doors=" + doors
                + " tick=" + (trapped == null ? -1 : trapped.tickCount) + " position=" + (trapped == null ? null : trapped.position()));
            if (!level.isPositionEntityTicking(feet)) return;
            if (universe != null && (!level.isPositionEntityTicking(feet.offset(-40, 0, -40))
                || !level.isPositionEntityTicking(feet.offset(40, 0, 40)))) return;
            if (trapped == null) {
                for (int xx = -3; xx <= 3; xx++) for (int zz = -3; zz <= 3; zz++)
                    level.getChunk(feet.getX() / 16 + xx, (feet.getZ() >> 4) + zz);
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    BlockPos pos = feet.offset(dx, 0, dz);
                    level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(pos, dx == 0 && dz == 0 ? Blocks.AIR.defaultBlockState() : Blocks.OAK_FENCE.defaultBlockState());
                    level.setBlockAndUpdate(pos.above(), Blocks.AIR.defaultBlockState());
                }
                trapped = spawn(feet);
                if (!trapped.getMainHandItem().is(ModItems.RICK_PORTAL_GUN.get())) throw new AssertionError("No entry gun");
                Object gear = field(trapped, "gear").get(trapped);
                var gun = trapped.getMainHandItem();
                gun.getOrCreateTag().putString("probe_identity", "resident");
                if (universe != null) {
                    var equip = gear.getClass().getDeclaredMethod("equip", CitadelResident.class, int.class);
                    equip.setAccessible(true);
                    equip.invoke(gear, trapped, -1);
                    // Provide the idle control its own safe floor at the same height as the fence.
                    level.setBlockAndUpdate(feet.offset(4, -1, 0), Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(feet.offset(4, 0, 0), Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(feet.offset(4, 1, 0), Blocks.AIR.defaultBlockState());
                } else {
                    var idleHand = gear.getClass().getDeclaredMethod("idleHand", CitadelResident.class);
                    var combatHand = gear.getClass().getDeclaredMethod("resume", CitadelResident.class);
                    idleHand.setAccessible(true);
                    combatHand.setAccessible(true);
                    int hands = 0;
                    for (int attempt = 0; attempt < 128 && hands != 7; attempt++) {
                        idleHand.invoke(gear, trapped);
                        var item = trapped.getMainHandItem();
                        hands |= item.isEmpty() ? 1 : item == gun ? 2 : 4;
                    }
                    combatHand.invoke(gear, trapped);
                    if (hands != 7 || trapped.getMainHandItem() != gun || !trapped.getInventory().getItem(0).isEmpty())
                        throw new AssertionError("Idle/combat selection lost item identity (fixture requires rangedChance=1)");
                    PortalGunData.setFluid(gun, 0, ModItems.RICK_PORTAL_GUN.get().tier());
                    Object mind = field(trapped, "mind").get(trapped);
                    Object combat = field(mind, "combat").get(mind);
                    var ranged = combat.getClass().getDeclaredMethod("ranged", CitadelResident.class, ServerLevel.class,
                        net.minecraft.world.entity.LivingEntity.class, long.class);
                    ranged.setAccessible(true);
                    if ((boolean)ranged.invoke(combat, trapped, level, trapped, level.getGameTime())) throw new AssertionError("Empty gun fired");
                    if (trapped.getMainHandItem().isEmpty() || trapped.getMainHandItem().is(ModItems.RICK_PORTAL_GUN.get())
                        || !trapped.getInventory().getItem(0).is(ModItems.RICK_PORTAL_GUN.get())) throw new AssertionError("Bad melee fallback inventory");
                }
                idle = spawn(feet.offset(4, 0, 0));
                Object idleMind = field(idle, "mind").get(idle);
                field(idleMind, "nextWander").setLong(idleMind, Long.MAX_VALUE);
            } else {
                if (firstTick < 0 && trapped.tickCount > 0) firstTick = trapped.tickCount;
                if (drew < 0 && trapped.getMainHandItem().is(ModItems.RICK_PORTAL_GUN.get())) drew = trapped.tickCount;
                if (idle.isRemoved()) throw new AssertionError("Idle resident was retired");
                if (trapped.isRemoved()) {
                    if (doors != 1 || trapped.tickCount - fired < cn.zzydd.mcmod.rick_technology.config.ServerConfig.portalOpenTicks() + 6)
                        throw new AssertionError("Wrong door count or premature exit: " + doors);
                    if (universe != null) System.out.println("FIELD_FENCE_PASS universe=" + universe + " home=" + level.dimension().location()
                        + " blocked=" + (drew - firstTick) + " draw=" + (fired - drew) + " floorDoors=" + doors
                        + " entered=" + (trapped.tickCount - fired) + " idleAlive=" + idle.isAlive());
                    else System.out.println("CITADEL_FENCE_PASS idle hands x3, empty gun to melee, 100 intent ticks, original gun drawn 4 ticks before shot, full opening + entry, idle control alive");
                    done.complete(null);
                }
            }
        } catch (Throwable failure) { done.completeExceptionally(failure); }
    }

    private CitadelResident spawn(BlockPos pos) throws ReflectiveOperationException {
        var resident = CitadelResidents.RICK.get().create(level);
        if (universe != null) field(resident, "fieldOrigin").set(resident, universe);
        resident.moveTo(pos.getX()+.5, pos.getY(), pos.getZ()+.5, 0, 0);
        if (!level.addFreshEntity(resident)) throw new AssertionError("Resident not added");
        return resident;
    }
    private static java.lang.reflect.Field field(Object owner, String name) throws ReflectiveOperationException {
        var field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
