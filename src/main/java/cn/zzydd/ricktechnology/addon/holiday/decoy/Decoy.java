package cn.zzydd.ricktechnology.addon.holiday.decoy;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import java.util.UUID;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.network.NetworkHooks;

/** A temporary living target. No attack goals, resident AI, gear, healing, loot or persistence. */
public final class Decoy extends PathfinderMob {
    public static final float RADIUS = 7;
    private static final int LIFETIME = 15 * 20;
    private static final int DEFLATE_TICKS = 20;
    private static final EntityDataAccessor<Long> BIRTH = SynchedEntityData.defineId(Decoy.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> END = SynchedEntityData.defineId(Decoy.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Boolean> EXPIRED = SynchedEntityData.defineId(Decoy.class, EntityDataSerializers.BOOLEAN);
    private UUID shooter;

    public Decoy(EntityType<? extends Decoy> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        setSilent(true);
    }

    @Override protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(BIRTH, 0L);
        entityData.define(END, -1L);
        entityData.define(EXPIRED, false);
    }

    void place(ServerPlayer owner, Vec3 feet) {
        shooter = owner.getUUID();
        double hp = switch (level().getDifficulty()) {
            case HARD -> 20;
            case NORMAL -> 30;
            default -> 40;
        };
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(hp);
        setHealth((float)hp);
        entityData.set(BIRTH, level().getGameTime());
        Vec3 look = owner.position().subtract(feet);
        float yaw = (float)Math.toDegrees(Math.atan2(-look.x, look.z));
        moveTo(feet.x, feet.y, feet.z, yaw, 0);
        setYBodyRot(yaw);
        setYHeadRot(yaw);
        yBodyRotO = yHeadRotO = yRotO = yaw;
    }

    UUID shooter() { return shooter; }

    // Synchronized game times keep the ring and the dying pose accurate for late observers.
    public float age(float partialTick) {
        return Math.max(0, level().getGameTime() - entityData.get(BIRTH) + partialTick);
    }

    public boolean deflating() { return entityData.get(END) >= 0; }
    public boolean expired() { return entityData.get(EXPIRED); }
    public float deflation(float partialTick) {
        return deflating() ? Mth.clamp((level().getGameTime() - entityData.get(END) + partialTick) / DEFLATE_TICKS, 0F, 1F) : 0;
    }

    void checkLifetime() {
        if (deflating()) {
            if (deflation(0) >= 1) discard();
        } else if (age(0) >= LIFETIME) {
            finish(true);
        }
    }

    @Override public void die(DamageSource source) {
        if (level().isClientSide || deflating()) return;
        if (ForgeHooks.onLivingDeath(this, source)) {
            if (getHealth() <= 0) setHealth(1);
            return;
        }
        finish(false);
    }

    private void finish(boolean expired) {
        entityData.set(EXPIRED, expired);
        entityData.set(END, level().getGameTime());
        // Death instantly ends AI ownership. The remaining entity is visual only, never a new attack target.
        DecoyTargeting.release(this);
        getNavigation().stop();
        setDeltaMovement(Vec3.ZERO);
        setNoGravity(true);
        setInvulnerable(true);
        clearFire();
        removeAllEffects();
        noPhysics = true;
        Diagnostics.debug("DECOY_FINISHED", "owner", shooter, "expired", expired);
    }

    @Override public void tick() {
        if (deflating()) {
            setDeltaMovement(Vec3.ZERO);
            return;
        }
        super.tick();
    }

    @Override public boolean canBeAffected(MobEffectInstance effect) {
        return !deflating() && effect.getEffect() != MobEffects.REGENERATION
                && effect.getEffect() != MobEffects.HEAL && super.canBeAffected(effect);
    }
    @Override public void heal(float amount) {}
    @Override public boolean isPickable() { return !deflating() && super.isPickable(); }
    @Override public boolean isPushable() { return !deflating() && super.isPushable(); }
    @Override public boolean isAttackable() { return !deflating() && super.isAttackable(); }
    @Override public boolean isAlive() { return !deflating() && super.isAlive(); }
    @Override public boolean hurt(DamageSource source, float amount) { return !deflating() && super.hurt(source, amount); }
    @Override public boolean canBeLeashed(Player player) { return false; }
    @Override public boolean canChangeDimensions() { return false; }
    @Override public boolean isIgnoringBlockTriggers() { return true; }
    @Override public boolean removeWhenFarAway(double distance) { return false; }
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
