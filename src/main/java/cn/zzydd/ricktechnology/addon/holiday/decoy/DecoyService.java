package cn.zzydd.ricktechnology.addon.holiday.decoy;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.holiday.Holiday;
import cn.zzydd.ricktechnology.addon.holiday.Holidays;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** The shooter's slot covers both flight and deployment. A gun swap cannot buy a second decoy. */
public final class DecoyService {
    public static final int COOLDOWN_TICKS = 400;
    private static final DeferredRegister<EntityType<?>> TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, RickTechnologyAddon.ID);
    public static final RegistryObject<EntityType<Decoy>> DECOY = TYPES.register("morty_decoy", () ->
            EntityType.Builder.of(Decoy::new, MobCategory.MISC).sized(.6F, 1.8F)
                    .noSave().noSummon().clientTrackingRange(8).updateInterval(2)
                    .build(RickTechnologyAddon.ID + ":morty_decoy"));
    public static final RegistryObject<EntityType<DecoyShell>> SHELL = TYPES.register("decoy_shell", () ->
            EntityType.Builder.of(DecoyShell::new, MobCategory.MISC).sized(.5F, .5F)
                    .noSave().noSummon().clientTrackingRange(8).updateInterval(1)
                    .build(RickTechnologyAddon.ID + ":decoy_shell"));

    private static final Map<UUID, Entity> ACTIVE = new HashMap<>();
    private static final Map<UUID, Long> READY = new HashMap<>();
    private DecoyService() {}

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener(DecoyService::attributes);
        MinecraftForge.EVENT_BUS.addListener(DecoyService::removed);
        MinecraftForge.EVENT_BUS.addListener(DecoyTargeting::targetChanged);
    }

    private static void attributes(EntityAttributeCreationEvent event) {
        event.put(DECOY.get(), Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 40)
                .add(Attributes.MOVEMENT_SPEED, 0).add(Attributes.ARMOR, 0).build());
    }

    public static int remaining(ServerPlayer owner) {
        Long deadline = READY.get(owner.getUUID());
        return deadline == null ? 0 : (int)Math.max(0, deadline - owner.server.overworld().getGameTime());
    }

    public static boolean canFire(ServerPlayer owner) {
        return owner.isAlive() && !owner.isSpectator() && !VoidState.active(owner)
                && Holidays.active(owner.server, Holiday.APRIL) && remaining(owner) == 0
                && !ACTIVE.containsKey(owner.getUUID()) && nearbyQuerySafe(owner.position());
    }

    /** WeaponService quotes first. A rejected entity spawn must not charge or roll a dice reward. */
    public static boolean fire(ServerPlayer owner, InteractionHand hand, java.util.function.BooleanSupplier pay) {
        if (!canFire(owner)) return false;
        ServerLevel level = owner.serverLevel();
        DecoyShell shell = new DecoyShell(SHELL.get(), level);
        shell.launch(owner, hand);
        if (!level.addFreshEntity(shell) || shell.isRemoved()) return false;
        if (ACTIVE.putIfAbsent(owner.getUUID(), shell) != null) {
            shell.discard();
            return false;
        }
        boolean paid = false;
        try {
            paid = pay.getAsBoolean();
            if (!paid) return false;
        } finally {
            if (!paid) clear(owner.getUUID(), shell);
        }
        READY.put(owner.getUUID(), owner.server.overworld().getGameTime() + COOLDOWN_TICKS);
        Diagnostics.debug("DECOY_FIRED", "owner", owner.getUUID(), "hand", hand);
        return true;
    }

    static void land(DecoyShell shell, Vec3 point) {
        if (!(shell.level() instanceof ServerLevel level)) return;
        UUID id = shell.shooter();
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(id);
        if (ACTIVE.get(id) != shell || owner == null || owner.level() != level || !owner.isAlive()
                || !Holidays.active(level.getServer(), Holiday.APRIL) || !nearbyQuerySafe(point)) return;
        Decoy decoy = new Decoy(DECOY.get(), level);
        // A side hit often leaves the capsule touching a wall. Only try nearby clear, supported feet.
        for (int i = 0; i < 9; i++) {
            double angle = (i - 1) * Math.PI / 4;
            double r = i == 0 ? 0 : .44;
            Vec3 feet = point.add(r * Math.cos(angle), .005, r * Math.sin(angle));
            AABB body = decoy.getDimensions(decoy.getPose()).makeBoundingBox(feet);
            if (!level.getWorldBorder().isWithinBounds(body) || !DecoyShell.loaded(level, body)
                    || !level.noCollision(decoy, body) || level.noCollision(decoy, body.move(0, -.06, 0))) continue;
            decoy.place(owner, feet);
            if (level.addFreshEntity(decoy) && !decoy.isRemoved()) {
                if (!ACTIVE.replace(id, shell, decoy)) decoy.discard();
                else Diagnostics.debug("DECOY_LANDED", "owner", id, "at", decoy.blockPosition(), "hp", decoy.getHealth());
            }
            return;
        }
        Diagnostics.debug("DECOY_NO_ROOM", "owner", id, "at", point);
    }

    // Avoid the extreme-coordinate all-entity fallback also excluded by MuzzleAim.
    static boolean nearbyQuerySafe(Vec3 center) {
        return Math.abs(center.x) < 33_554_400 && Math.abs(center.z) < 33_554_400;
    }

    public static void tick(MinecraftServer server) {
        if (ACTIVE.isEmpty() && READY.isEmpty()) return;
        if (!Holidays.active(server, Holiday.APRIL)) {
            stop(server);
            return;
        }
        long now = server.overworld().getGameTime();
        READY.values().removeIf(deadline -> deadline <= now);
        if (ACTIVE.isEmpty()) return;
        ArrayList<Decoy> live = new ArrayList<>();
        for (var entry : new ArrayList<>(ACTIVE.entrySet())) {
            Entity entity = entry.getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (entity.isRemoved() || player == null || player.level() != entity.level() || !player.isAlive()) {
                clear(entry.getKey(), entity);
            } else if (entity instanceof Decoy decoy) {
                decoy.checkLifetime();
                if (!decoy.deflating() && decoy.isAlive()) live.add(decoy);
            } else if (entity instanceof DecoyShell shell && shell.tooOld()) {
                clear(entry.getKey(), shell);
            }
        }
        DecoyTargeting.tick(live, now);
    }

    private static void removed(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel)) return;
        if (event.getEntity() instanceof Decoy decoy) clear(decoy.shooter(), decoy);
        else if (event.getEntity() instanceof DecoyShell shell) clear(shell.shooter(), shell);
    }

    private static void clear(UUID owner, Entity entity) {
        ACTIVE.remove(owner, entity);
        if (entity instanceof Decoy decoy) DecoyTargeting.release(decoy);
        if (!entity.isRemoved()) entity.discard();
    }

    public static void leave(ServerPlayer player) {
        Entity active = ACTIVE.get(player.getUUID());
        if (active != null) clear(player.getUUID(), active);
        // Hold the short cooldown across reconnects and dimension changes.
    }

    public static void stop(MinecraftServer server) {
        for (var entry : new ArrayList<>(ACTIVE.entrySet())) clear(entry.getKey(), entry.getValue());
        READY.clear();
        DecoyTargeting.stop();
    }
}
