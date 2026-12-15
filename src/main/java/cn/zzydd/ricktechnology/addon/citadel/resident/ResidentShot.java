package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import cn.zzydd.ricktechnology.addon.weapon.BulletBallistics;
import cn.zzydd.ricktechnology.addon.weapon.WeaponDamage;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.network.NetworkHooks;
import org.joml.Vector3f;

final class ResidentShot extends ThrowableProjectile {
    private static final int FLIGHT_LIMIT = 50;
    private static final EntityDataAccessor<Boolean> BLAST = SynchedEntityData.defineId(ResidentShot.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Vector3f> MOTION = SynchedEntityData.defineId(ResidentShot.class, EntityDataSerializers.VECTOR3);
    private boolean shotPhased;

    ResidentShot(EntityType<? extends ResidentShot> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    static void fire(CitadelResident owner, ServerLevel level, Vec3 muzzle, Vec3 velocity, boolean blast) {
        ResidentShot shot = CitadelResidents.SHOT.get().create(level);
        if (shot == null) return;
        shot.shotPhased = VoidState.active(owner);
        shot.setOwner(owner);
        shot.setPos(muzzle);
        shot.entityData.set(BLAST, blast);
        shot.setDeltaMovement(velocity);
        level.addFreshEntity(shot);
    }

    @Override protected void defineSynchedData() {
        entityData.define(BLAST, false);
        entityData.define(MOTION, new Vector3f());
    }

    boolean blast() { return entityData.get(BLAST); }

    @Override public void setDeltaMovement(Vec3 movement) {
        super.setDeltaMovement(movement);
        if (!level().isClientSide) entityData.set(MOTION, new Vector3f((float) movement.x, (float) movement.y, (float) movement.z));
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (MOTION.equals(key) && level().isClientSide) {
            Vector3f movement = entityData.get(MOTION);
            super.setDeltaMovement(new Vec3(movement.x(), movement.y(), movement.z()));
        }
    }

    @Override public void lerpMotion(double x, double y, double z) {
        if (!level().isClientSide) super.lerpMotion(x, y, z);
    }

    @Override public void tick() {
        baseTick();
        Vec3 start = position(), velocity = getDeltaMovement(), end = start.add(velocity);
        if (!(level() instanceof ServerLevel level)) {
            setPos(end);
            super.setDeltaMovement(BulletBallistics.next(velocity, blast(), isInWater()));
            return;
        }
        if (!(getOwner() instanceof CitadelResident owner) || !owner.isAlive() || owner.level() != level
            || shotPhased != VoidState.active(owner) || tickCount >= FLIGHT_LIMIT) {
            discard();
            return;
        }
        HitResult hit = ResidentTrace.first(level, owner, start, end,
            .5 * (blast() ? BulletBallistics.BLAST_SIZE : BulletBallistics.SINGLE_SIZE));
        if (hit.getType() != HitResult.Type.MISS && impact(level, owner, hit)) return;
        if (!getDeltaMovement().equals(velocity) || !position().equals(start)) return;
        setPos(end);
        setDeltaMovement(BulletBallistics.next(velocity, blast(), isInWater()));
    }

    private boolean impact(ServerLevel level, CitadelResident owner, HitResult hit) {
        var result = ForgeEventFactory.onProjectileImpactResultNullable(this, hit);
        if (isRemoved()) return true;
        if (result == null || (result == ProjectileImpactEvent.ImpactResult.SKIP_ENTITY && hit.getType() == HitResult.Type.ENTITY)) return false;
        if (result != ProjectileImpactEvent.ImpactResult.STOP_AT_CURRENT_NO_DAMAGE) {
            LivingEntity target = hit instanceof EntityHitResult entity ? WeaponDamage.living(entity.getEntity()) : null;
            if (blast()) {
                WeaponDamage.citadelBlast(owner, target == null ? hit.getLocation() : target.getBoundingBox().getCenter());
                AddonNetwork.weaponImpact(level, hit.getLocation());
            } else if (target != null) WeaponDamage.citadelSingle(owner, target);
        }
        discard();
        return true;
    }

    @Override public boolean canChangeDimensions() { return false; }
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }
}
