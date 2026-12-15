package cn.zzydd.ricktechnology.addon.holiday.decoy;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import cn.zzydd.ricktechnology.addon.weapon.BulletBallistics;
import cn.zzydd.ricktechnology.addon.weapon.MuzzleAim;
import cn.zzydd.ricktechnology.addon.weapon.ProjectileHits;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.network.NetworkHooks;

/** The same blast arc and sight correction, without PortalBullet's damage, terrain tickets or feedback. */
public final class DecoyShell extends ThrowableProjectile {
    public static final double RANGE = 20;
    private static final int FLIGHT_LIMIT = 120;
    private static final EntityDataAccessor<Boolean> YELLOW =
            SynchedEntityData.defineId(DecoyShell.class, EntityDataSerializers.BOOLEAN);

    private UUID shooter;
    private long launched;
    private double remaining = RANGE;
    private boolean dropping;

    public DecoyShell(EntityType<? extends DecoyShell> type, Level level) {
        super(type, level);
        setSilent(true);
        setNoGravity(true);
        noPhysics = true;
    }

    @Override protected void defineSynchedData() { entityData.define(YELLOW, false); }

    void launch(ServerPlayer player, InteractionHand hand) {
        setOwner(player);
        shooter = player.getUUID();
        launched = level().getGameTime();
        entityData.set(YELLOW, player.getItemInHand(hand).getItem() instanceof PortalGunItem gun
                && gun.tier() == PortalGunTier.EVIL_MORTY);
        MuzzleAim.Shot shot = MuzzleAim.aim(player, hand, MuzzleAim.MAX_SIGHT_RANGE);
        if (shot.obstructed()) {
            drop(shot.origin().lerp(player.getEyePosition(), .5));
        } else {
            setPos(shot.origin());
            setDeltaMovement(MuzzleAim.velocity(shot, true, player.isInWater()));
        }
    }

    UUID shooter() { return shooter; }
    boolean tooOld() { return level().getGameTime() - launched >= FLIGHT_LIMIT; }
    public boolean yellow() { return entityData.get(YELLOW); }
    @Override public boolean canChangeDimensions() { return false; }

    @Override public void tick() {
        // ThrowableProjectile.tick uses a different drag law and dispatches its own impacts.
        baseTick();
        if (isRemoved()) return;
        Vec3 from = position(), v = getDeltaMovement();
        if (level().isClientSide) {
            setPos(from.add(v));
            setDeltaMovement(BulletBallistics.next(v, true, isInWater()));
            return;
        }
        ServerLevel world = (ServerLevel)level();
        if (tooOld() || !DecoyService.nearbyQuerySafe(from) || !Double.isFinite(v.lengthSqr()) || v.lengthSqr() > 144) {
            discard();
            return;
        }
        // Stop at exactly 20 horizontal blocks even when the flight crosses that point mid-tick.
        double run = v.horizontalDistance();
        boolean atLimit = !dropping && run > 0 && run >= remaining;
        Vec3 end = from.add(atLimit ? v.scale(remaining / run) : v);
        AABB query = new AABB(from, end).inflate(1);
        if (!loaded(world, query) || !world.getWorldBorder().isWithinBounds(BlockPos.containing(end))) {
            discard();
            return;
        }
        var block = world.clip(new ClipContext(from, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        if (!dropping) {
            var hit = ProjectileHits.find(world, this, from, end, query, e -> e instanceof LivingEntity living
                    && !e.getUUID().equals(shooter) && living.isAlive() && living.isPickable()
                    && !living.isSpectator() && !VoidState.active(living));
            if (hit != null && (block.getType() == HitResult.Type.MISS
                    || from.distanceToSqr(hit.getLocation()) < from.distanceToSqr(block.getLocation()))) {
                if (impact(hit) || isRemoved()) return;
            }
        }
        if (block.getType() != HitResult.Type.MISS && (impact(block) || isRemoved())) return;
        if (atLimit) {
            drop(end);
            return;
        }
        remaining -= run;
        setPos(end);
        setDeltaMovement(BulletBallistics.next(v, true, isInWater()));
    }

    private boolean impact(HitResult hit) {
        Vec3 before = getDeltaMovement(), pos = position();
        var result = ForgeEventFactory.onProjectileImpactResultNullable(this, hit);
        if (isRemoved() || !before.equals(getDeltaMovement()) || !pos.equals(position())) return true;
        if (result == null || (result == ProjectileImpactEvent.ImpactResult.SKIP_ENTITY
                && hit.getType() == HitResult.Type.ENTITY)) return false;
        if (result == ProjectileImpactEvent.ImpactResult.STOP_AT_CURRENT_NO_DAMAGE) {
            discard();
        } else if (hit instanceof BlockHitResult block) {
            if (block.getDirection() == Direction.UP) {
                DecoyService.land(this, block.getLocation());
                discard();
            } else {
                // Leave enough space for the standing model beside a wall.
                drop(block.getLocation().add(Vec3.atLowerCornerOf(block.getDirection().getNormal()).scale(.31)));
            }
        } else {
            drop(hit.getLocation());
        }
        return true;
    }

    private void drop(Vec3 point) {
        dropping = true;
        setPos(point);
        setDeltaMovement(0, Math.min(-BulletBallistics.BLAST_GRAVITY, getDeltaMovement().y), 0);
        hasImpulse = true;
    }

    static boolean loaded(ServerLevel level, AABB box) {
        // No request or load. Include a neighbor margin for shape lookups.
        int x = ((int)Math.floor(box.minX - 1)) >> 4, z = ((int)Math.floor(box.minZ - 1)) >> 4;
        int maxX = ((int)Math.floor(box.maxX + 1)) >> 4, maxZ = ((int)Math.floor(box.maxZ + 1)) >> 4;
        for (int cx = x; cx <= maxX; cx++) for (int cz = z; cz <= maxZ; cz++)
            if (level.getChunkSource().getChunkNow(cx, cz) == null) return false;
        return true;
    }

    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
