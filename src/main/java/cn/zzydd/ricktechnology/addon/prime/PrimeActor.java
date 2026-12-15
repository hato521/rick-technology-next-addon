package cn.zzydd.ricktechnology.addon.prime;

import cn.zzydd.ricktechnology.addon.api.HuntInvitation.Trace;
import net.minecraft.core.BlockPos;
import cn.zzydd.ricktechnology.addon.citadel.resident.ResidentDoor;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

import java.util.Optional;
import java.util.UUID;

/** A pickable picture. PrimeInvitation owns the player's timeline, PrimeJourney plans the stage crossings,
 * and PrimeRenderer reads synchronized pose, facing and movement even when a viewer starts tracking mid-crossing. */
public final class PrimeActor extends Entity {
    private enum Pose { ARRIVAL_WAIT, WALK_OUT, PRESENT, EXIT_WAIT, WALK_IN, FLOOR_WAIT, SINK }
    private static final Pose[] POSES = Pose.values();
    private static final PrimeScript[] STEPS = PrimeScript.values();
    private static final EntityDataAccessor<Optional<UUID>> OWNER = SynchedEntityData.defineId(PrimeActor.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Integer> STEP = SynchedEntityData.defineId(PrimeActor.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> BEGAN = SynchedEntityData.defineId(PrimeActor.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Byte> POSE = SynchedEntityData.defineId(PrimeActor.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Long> POSE_AT = SynchedEntityData.defineId(PrimeActor.class, EntityDataSerializers.LONG);
    private static final int[] HEIGHTS = {0, 1, -1};

    private ResidentDoor door;
    private PrimeJourney.Passage passage;
    private long retryDoorAt;
    boolean opened;
    private int lerpTicks;
    private double lx, ly, lz;
    private float lyaw;

    public PrimeActor(EntityType<? extends PrimeActor> type, Level level) {
        super(type, level);
        setNoGravity(true);
        noPhysics = true;
    }

    @Override protected void defineSynchedData() {
        entityData.define(OWNER, Optional.empty());
        entityData.define(STEP, -1);
        entityData.define(BEGAN, 0L);
        entityData.define(POSE, (byte)Pose.ARRIVAL_WAIT.ordinal());
        entityData.define(POSE_AT, 0L);
    }

    public PrimeScript step() {
        int value = entityData.get(STEP);
        return value >= 0 && value < STEPS.length ? STEPS[value] : null;
    }
    public int elapsed() { return step() == null ? 0 : (int)Math.max(0, level().getGameTime() - entityData.get(BEGAN)); }
    public UUID owner() { return entityData.get(OWNER).orElse(null); }
    public boolean arrived() { return pose() != Pose.ARRIVAL_WAIT && pose() != Pose.WALK_OUT; }

    boolean occupies(AABB corridor) {
        return (passage == null ? getBoundingBox() : passage.corridor()).intersects(corridor);
    }

    private Pose pose() { return POSES[entityData.get(POSE)]; }
    private void pose(Pose pose) {
        entityData.set(POSE, (byte)pose.ordinal());
        entityData.set(POSE_AT, level().getGameTime());
    }

    private float progress(int duration, float partial) {
        return Mth.clamp((level().getGameTime() - entityData.get(POSE_AT) + 1 + partial) / duration, 0, 1);
    }

    public float opacity(float partial) {
        return switch (pose()) {
            case ARRIVAL_WAIT -> 0;
            case WALK_OUT -> Mth.clamp(progress(PrimeJourney.WALK_TICKS, partial) * 3, 0, 1);
            case WALK_IN -> Mth.clamp((1 - progress(PrimeJourney.WALK_TICKS, partial)) * 3, 0, 1);
            default -> 1;
        };
    }

    public float sunk(float partial) {
        return pose() == Pose.SINK ? progress(PrimeJourney.SINK_TICKS, partial) : 0;
    }

    void sync(PrimeScript step, int elapsed) {
        entityData.set(STEP, step.ordinal());
        entityData.set(BEGAN, level().getGameTime() - elapsed);
    }

    @Override public boolean isPickable() { return pose() == Pose.PRESENT && step() != null && !step().exit(); }
    @Override public boolean isAttackable() { return false; }
    @Override public boolean canChangeDimensions() { return false; }
    @Override public boolean skipAttackInteraction(Entity attacker) { return true; }

    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !player.getUUID().equals(owner()) || !isPickable()) return InteractionResult.PASS;
        if (player instanceof ServerPlayer recipient) {
            opened = true;
            AddonNetwork.send(recipient, new PrimeInvitation.Open(getUUID()));
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    @Override protected void readAdditionalSaveData(CompoundTag data) {}
    @Override protected void addAdditionalSaveData(CompoundTag data) {}
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }

    static PrimeActor spawn(ServerPlayer owner, PrimeStoryData.Record record) {
        ServerLevel level = owner.serverLevel();
        boolean alreadyLeaving = record.step.exit();
        PrimeJourney.Passage entry = alreadyLeaving ? null : PrimeJourney.arrival(owner);
        Vec3 feet = alreadyLeaving ? PrimeJourney.nearby(owner) : entry != null ? entry.start() : null;
        if (feet == null) return null;

        PrimeActor actor = PrimeInvitation.ACTOR.get().create(level);
        if (actor == null) return null;
        actor.moveTo(feet.x, feet.y, feet.z, entry == null ? owner.getYRot() + 180 : entry.yaw(), 0);
        actor.entityData.set(OWNER, Optional.of(owner.getUUID()));
        actor.passage = entry;
        if (alreadyLeaving) actor.pose(Pose.PRESENT);
        if (!level.addFreshEntity(actor)) return null;
        if (entry != null) {
            actor.door = entry.open(level);
            if (actor.door == null) {
                actor.discard();
                return null;
            }
        }
        return actor;
    }

    void follow(ServerPlayer owner) {
        if (pose() != Pose.PRESENT) return;
        var offset = owner.position().subtract(position());
        if (offset.horizontalDistanceSqr() > 0.0001) setYRot((float)Math.toDegrees(Math.atan2(-offset.x, offset.z)));
        if (offset.lengthSqr() > 12 * 12) {
            if (tickCount % 10 == 0) {
                var spot = PrimeJourney.nearby(owner);
                if (spot != null) moveTo(spot.x, spot.y, spot.z, getYRot(), 0);
            }
        } else if (offset.horizontalDistanceSqr() > 3 * 3) {
            Vec3 delta = new Vec3(offset.x, 0, offset.z).normalize().scale(.19);
            for (int dy : HEIGHTS) {
                var next = position().add(delta).add(0, dy, 0);
                if (PrimeJourney.stands(owner.serverLevel(), next)) { setPos(next); break; }
            }
        }
    }

    /** Called from the player's server tick. A completed crossing is the boundary used by PrimeRetaliation. */
    boolean enteredDoor(ServerPlayer owner) {
        ServerLevel level = owner.serverLevel();
        if (pose() == Pose.PRESENT) {
            if (level.getGameTime() < retryDoorAt) return false;
            passage = PrimeJourney.departure(this, owner);
            if (passage != null) {
                door = passage.open(level);
                if (door != null) {
                    setYRot(passage.yaw());
                    pose(Pose.EXIT_WAIT);
                }
            } else if (PrimeJourney.stands(level, position())) {
                door = ResidentDoor.open(level, position().add(0, .065, 0), getYRot(), true);
                if (door != null) pose(Pose.FLOOR_WAIT);
            }
            if (door == null) retryDoorAt = level.getGameTime() + 20;
            return false;
        }
        if (door == null || door.isRemoved()) {
            retryDeparture();
            return false;
        }
        if (pose() == Pose.EXIT_WAIT || pose() == Pose.FLOOR_WAIT) {
            if (!door.openedFor(PrimeJourney.HOLD_OPEN_TICKS)) return false;
            pose(pose() == Pose.FLOOR_WAIT ? Pose.SINK : Pose.WALK_IN);
        }
        if (pose() == Pose.SINK) {
            if (sunk(0) >= .15F) door.crossed(this);
            return sunk(0) >= 1;
        }
        if (pose() != Pose.WALK_IN) return false;
        if (!walk(level)) { retryDeparture(); return false; }
        return progress(PrimeJourney.WALK_TICKS, 0) >= 1;
    }

    private void retryDeparture() {
        closeDoor();
        pose(Pose.PRESENT);
        retryDoorAt = level().getGameTime() + 10;
    }

    private boolean walk(ServerLevel level) {
        Vec3 next = passage.start().lerp(passage.end(), progress(PrimeJourney.WALK_TICKS, 0));
        if (!PrimeJourney.stands(level, next)) return false;
        Vec3 normal = Vec3.atLowerCornerOf(passage.direction().getNormal());
        double before = position().subtract(passage.plane()).dot(normal);
        double after = next.subtract(passage.plane()).dot(normal);
        setPos(next);
        if (before * after <= 0 && before != after) {
            door.crossed(this);
            if (pose() == Pose.WALK_OUT) PrimeInvitation.recordArrival(this, doorTrace());
        }
        return true;
    }

    Trace doorTrace() {
        return door == null ? null : new Trace(level().dimension(), BlockPos.containing(door.position()));
    }

    private void advanceArrival(ServerLevel level) {
        if (door == null || door.isRemoved()) { removeVisual(); return; }
        if (pose() == Pose.ARRIVAL_WAIT) {
            if (!door.openedFor(PrimeJourney.HOLD_OPEN_TICKS)) return;
            pose(Pose.WALK_OUT);
        }
        if (!walk(level)) { removeVisual(); return; }
        if (progress(PrimeJourney.WALK_TICKS, 0) >= 1) {
            closeDoor();
            pose(Pose.PRESENT);
        }
    }

    private void closeDoor() {
        if (door != null && !door.isRemoved()) door.close();
        door = null;
        passage = null;
    }

    void removeVisual() {
        closeDoor();
        discard();
    }

    @Override public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps, boolean teleport) {
        lx = x; ly = y; lz = z; lyaw = yaw; lerpTicks = Math.max(1, steps);
    }

    @Override public void tick() {
        super.tick();
        if (level() instanceof ServerLevel level) {
            if (pose() == Pose.ARRIVAL_WAIT || pose() == Pose.WALK_OUT) advanceArrival(level);
            return;
        }
        if (lerpTicks <= 0) return;
        double alpha = 1.0 / lerpTicks--;
        setPos(Mth.lerp(alpha, getX(), lx), Mth.lerp(alpha, getY(), ly), Mth.lerp(alpha, getZ(), lz));
        setYRot(Mth.rotLerp((float)alpha, getYRot(), lyaw));
    }
}
