package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.registry.ModEntities;
import cn.zzydd.mcmod.rick_technology.registry.ModSoundEvents;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

/** Performance door shared by residents, Prime and the TNT drop. */
public final class ResidentDoor extends Entity {
    private static final EntityDataAccessor<Long> OPEN_AT = SynchedEntityData.defineId(ResidentDoor.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> CLOSE_AT = SynchedEntityData.defineId(ResidentDoor.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> OPEN_TICKS = SynchedEntityData.defineId(ResidentDoor.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CLOSE_TICKS = SynchedEntityData.defineId(ResidentDoor.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> FLAT = SynchedEntityData.defineId(ResidentDoor.class, EntityDataSerializers.BOOLEAN);
    private long closeAfter = -1;
    private PortalEntity visual;

    ResidentDoor(EntityType<? extends ResidentDoor> type, Level level) {
        super(type, level);
        noPhysics = true;
        noCulling = true;
        setNoGravity(true);
    }

    public static ResidentDoor open(ServerLevel level, Vec3 center, float yaw, boolean flat) {
        return open(level, center, yaw, flat, false);
    }

    private static ResidentDoor open(ServerLevel level, Vec3 center, float yaw, boolean flat, boolean down) {
        ResidentDoor door = CitadelResidents.DOOR.get().create(level);
        if (door == null) return null;
        door.moveTo(center.x, center.y, center.z, yaw, down ? 180 : 0);
        door.entityData.set(OPEN_AT, level.getGameTime());
        door.entityData.set(OPEN_TICKS, ServerConfig.portalOpenTicks());
        door.entityData.set(CLOSE_TICKS, ServerConfig.portalCloseTicks());
        door.entityData.set(FLAT, flat);
        if (!level.addFreshEntity(door)) return null;
        level.playSound(null, door.blockPosition(), ModSoundEvents.PORTAL_OPEN.get(), SoundSource.BLOCKS, 1, 1);
        Diagnostics.debug("CITADEL_RESIDENT_DOOR_OPEN", "door", door.getUUID(), "tick", level.getGameTime(), "flat", flat,
            "openTicks", door.entityData.get(OPEN_TICKS), "closeTicks", door.entityData.get(CLOSE_TICKS));
        return door;
    }

    @Override protected void defineSynchedData() {
        entityData.define(OPEN_AT, -1L);
        entityData.define(CLOSE_AT, -1L);
        entityData.define(OPEN_TICKS, 0);
        entityData.define(CLOSE_TICKS, 0);
        entityData.define(FLAT, false);
    }

    private java.util.UUID lastPerformer;

    /** Called by the resident/Prime motion timeline once the actor reaches the visible face. */
    public void crossed(Entity actor) {
        if (level().isClientSide || !opened() || actor.getUUID().equals(lastPerformer)) return;
        lastPerformer = actor.getUUID();
        // These are the same axes as ResidentRenderers.DoorRenderer. The base effect also needs
        // the direction for staged floor entries, whose sinking pose does not move the server entity.
        Vec3 normal = flat() ? new Vec3(0, getXRot() == 0 ? 1 : -1, 0)
            : Vec3.directionFromRotation(0, getYRot());
        Vec3 right = Vec3.directionFromRotation(0, getYRot() - 90);
        Vec3 motion = flat() ? new Vec3(0, -1, 0) : actor.position().subtract(actor.xo, actor.yo, actor.zo);
        if (Math.abs(motion.dot(normal)) < 1e-4) motion = actor.getLookAngle();
        cn.zzydd.mcmod.rick_technology.portal.PortalVisuals.performance(actor, this,
            cn.zzydd.mcmod.rick_technology.portal.PortalStyle.GREEN, normal, right, motion);
    }

    public void close() {
        if (level().isClientSide || isRemoved() || entityData.get(CLOSE_AT) >= 0) return;
        entityData.set(CLOSE_AT, level().getGameTime());
        level().playSound(null, blockPosition(), ModSoundEvents.PORTAL_CLOSE.get(), SoundSource.BLOCKS, 1, 1);
        Diagnostics.debug("CITADEL_RESIDENT_DOOR_CLOSE", "door", getUUID(), "tick", level().getGameTime(), "arrivalCloseAt", closeAfter);
    }

    public static ResidentDoor openDrop(ServerLevel level, Vec3 center) {
        return open(level, center, 0, true, true);
    }

    void arrivalComplete() {
        closeAfter = level().getGameTime() + 10;
        Diagnostics.debug("CITADEL_RESIDENT_ARRIVED", "door", getUUID(), "tick", level().getGameTime(), "closeAt", closeAfter);
    }

    public boolean opened() { return openedFor(0); }

    /** Prime's actor and TNT both wait four additional game ticks after the native disc fully opens. */
    public boolean openedFor(int ticks) {
        return level().getGameTime() - entityData.get(OPEN_AT) >= (long)entityData.get(OPEN_TICKS) + ticks;
    }
    boolean flat() { return entityData.get(FLAT); }

    PortalEntity visual() {
        long openedAt = entityData.get(OPEN_AT);
        if (!level().isClientSide || openedAt < 0) return null;
        if (visual == null) {
            visual = new PortalEntity(ModEntities.PORTAL.get(), level());
            visual.setUUID(getUUID());
        }
        long now = level().getGameTime();
        long closeAt = entityData.get(CLOSE_AT);
        int phase = closeAt >= 0 ? PortalEntity.PHASE_CLOSING : opened() ? PortalEntity.PHASE_STABLE : PortalEntity.PHASE_OPENING;
        visual.tickCount = (int)Math.max(0, now - openedAt);
        visual.setPresentationPhase(phase,
            phase == PortalEntity.PHASE_STABLE ? 0 : (int)Math.max(0, now - (closeAt >= 0 ? closeAt : openedAt)), 1F);
        return visual;
    }

    @Override public void tick() {
        super.tick();
        if (!level().isClientSide && closeAfter >= 0 && level().getGameTime() >= closeAfter) { close(); closeAfter = -1; }
        if (!level().isClientSide && entityData.get(CLOSE_AT) >= 0
            && level().getGameTime() - entityData.get(CLOSE_AT) >= entityData.get(CLOSE_TICKS)) discard();
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
    @Override public boolean canChangeDimensions() { return false; }
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }
}
