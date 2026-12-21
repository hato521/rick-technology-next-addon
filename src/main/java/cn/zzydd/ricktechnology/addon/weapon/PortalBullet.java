/** 【主附属】高速投射物在命中墙面前调用本体 PortalTeleportService；
 * 不修改本体传送结果、出口锁、跨维度重建或传送速度变换。
 * 联动：WeaponProjectiles 注册、WeaponDamage 政策、ProjectileTickets 票据、客户端实体渲染；
 * client.PortalBulletRenderer 只渲染弹体自身光效，不再广播独立弹道，WeaponImpactFeedback 只负责爆破声光。
 */
package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.mcmod.rick_technology.portal.PortalTeleportService;
import cn.zzydd.mcmod.rick_technology.util.EntityPortalData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.entity.IEntityAdditionalSpawnData;
import org.joml.Vector3f;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import java.util.UUID;

/** Real ballistic projectile. Collision, phase and resource authority remain server-side.
 * Linked: BulletBallistics/MuzzleAim control movement; ProjectileHits retains real contact points; PortalBulletRenderer uses full-speed entity motion.
 */
public final class PortalBullet extends AbstractArrow implements IEntityAdditionalSpawnData {
    public static final int MAX_FLIGHT_TICKS=200;
    public static final double MAX_HEIGHT=400,SINGLE_SPEED=BulletBallistics.SINGLE_SPEED,
        BLAST_SPEED=BulletBallistics.BLAST_SPEED,BLAST_GRAVITY=BulletBallistics.BLAST_GRAVITY;
    private static final EntityDataAccessor<Boolean> BLAST=SynchedEntityData.defineId(PortalBullet.class,EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> YELLOW=SynchedEntityData.defineId(PortalBullet.class,EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Vector3f> VELOCITY=SynchedEntityData.defineId(PortalBullet.class,EntityDataSerializers.VECTOR3);
    private UUID originalShooter;
    private boolean shooterVoid;
    private int flightTicks;
    private boolean muzzleBlocked;
    private ProjectileTickets tickets;

    public PortalBullet(EntityType<? extends PortalBullet> type,Level level){
        super(type,level);pickup=Pickup.DISALLOWED;setNoGravity(true);setNoPhysics(true);
    }
    @Override protected void defineSynchedData(){super.defineSynchedData();entityData.define(BLAST,false);entityData.define(YELLOW,true);entityData.define(VELOCITY,new Vector3f());}
    public boolean blast(){return entityData.get(BLAST);}
    public boolean yellow(){return entityData.get(YELLOW);}
    @Override public EntityDimensions getDimensions(Pose pose){
        float size=blast()?BulletBallistics.BLAST_SIZE:BulletBallistics.SINGLE_SIZE;
        return EntityDimensions.fixed(size,size);
    }
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key){
        super.onSyncedDataUpdated(key);if(BLAST.equals(key))refreshDimensions();
        if(VELOCITY.equals(key)&&level().isClientSide){
            Vector3f velocity=entityData.get(VELOCITY);super.lerpMotion(velocity.x,velocity.y,velocity.z);
        }
    }
    /** Vanilla/Forge motion packets clamp each axis at 3.9, changing even an 8-block shot's angle.
     * The entity's own metadata carries unclipped velocity after firing, drag, reflection and portals;
     * additional spawn data covers the initial packet before metadata arrives. No second visual trail.
     */
    @Override public void setDeltaMovement(Vec3 velocity){
        super.setDeltaMovement(velocity);
        if(!level().isClientSide)entityData.set(VELOCITY,new Vector3f((float)velocity.x,(float)velocity.y,(float)velocity.z));
    }
    @Override public void lerpMotion(double x,double y,double z){
        // This callback receives the clamped vanilla packet. Full velocity arrives through our data.
        if(!level().isClientSide)super.lerpMotion(x,y,z);
    }
    @Override public void writeSpawnData(FriendlyByteBuf buffer){
        Vec3 velocity=getDeltaMovement();buffer.writeDouble(velocity.x);buffer.writeDouble(velocity.y);buffer.writeDouble(velocity.z);
    }
    @Override public void readSpawnData(FriendlyByteBuf buffer){
        Vec3 velocity=new Vec3(buffer.readDouble(),buffer.readDouble(),buffer.readDouble());
        if(!valid(velocity)||velocity.lengthSqr()>32*32)throw new IllegalArgumentException("Invalid projectile velocity");
        super.lerpMotion(velocity.x,velocity.y,velocity.z);
    }
    @Override public void lerpTo(double x,double y,double z,float yaw,float pitch,int steps,boolean teleport){
        super.lerpTo(x,y,z,yaw,pitch,steps,teleport);
        // Corrections/portal jumps begin a fresh local segment, never stretch the light across them.
        xo=x;yo=y;zo=z;
    }
    void configure(ServerPlayer shooter,boolean blast,boolean phase){
        configure(shooter,InteractionHand.MAIN_HAND,blast,phase);
    }
    void configure(ServerPlayer shooter,InteractionHand hand,boolean blast,boolean phase){
        originalShooter=shooter.getUUID();shooterVoid=phase;entityData.set(BLAST,blast);setOwner(shooter);
        entityData.set(YELLOW,shooter.getItemInHand(hand).getItem() instanceof PortalGunItem gun&&gun.tier()==PortalGunTier.EVIL_MORTY);
        refreshDimensions();var aim=MuzzleAim.aim(shooter,hand,MuzzleAim.MAX_SIGHT_RANGE);
        muzzleBlocked=aim.obstructed();setPos(aim.origin());
        Vec3 velocity=MuzzleAim.velocity(aim,blast,shooter.isInWater());
        shoot(velocity.x,velocity.y,velocity.z,(float)BulletBallistics.speed(blast),0);
    }
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket(){return NetworkHooks.getEntitySpawningPacket(this);}
    @Override protected ItemStack getPickupItem(){return ItemStack.EMPTY;}
    @Override protected EntityHitResult findHitEntity(Vec3 from,Vec3 to){return null;}
    @Override public void playerTouch(net.minecraft.world.entity.player.Player player){}

    @Override public void tick(){
        Vec3 velocity=getDeltaMovement();
        if(!valid(position())||!valid(velocity)||velocity.lengthSqr()>32*32){discard();return;}
        if(level().isClientSide){
            Vec3 start=position();super.tick();setDeltaMovement(nextVelocity(velocity));
            if(blast()&&!isRemoved())WeaponProjectiles.clientFlight.accept(this,start);
            return;
        }
        if(++flightTicks>MAX_FLIGHT_TICKS||getY()>MAX_HEIGHT||originalShooter==null){discard();return;}
        if(muzzleBlocked){
            muzzleBlocked=false;
            var face=net.minecraft.core.Direction.getNearest(-velocity.x,-velocity.y,-velocity.z);
            dispatchImpact(new net.minecraft.world.phys.BlockHitResult(position(),face,
                net.minecraft.core.BlockPos.containing(position()),true),position());
            return;
        }
        ServerLevel world=(ServerLevel)level();
        Vec3 start=position(),end=start.add(velocity);
        boolean heightLimited=end.y>MAX_HEIGHT;
        if(heightLimited)end=start.lerp(end,Math.max(0,(MAX_HEIGHT-start.y)/(end.y-start.y)));
        // Native nearbyPortals reads only its loaded endpoint index. Do this before ticketing:
        // a portal at 4 blocks must not request the unused remainder of an 8-block trajectory.
        // Blocks/entities before that entrance still win the normal collision sweep below.
        PortalCrossing crossing=firstPortal(world,start,end,Double.POSITIVE_INFINITY);
        if(crossing!=null)end=crossing.position();
        if(tickets==null)tickets=new ProjectileTickets(getUUID());
        // Wait for asynchronously loaded terrain; this still consumes the fixed ten-second lifetime.
        if(!tickets.prepare(world,start,end))return;
        HitResult block=world.clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this));
        double stopDistance=block.getType()==HitResult.Type.MISS?start.distanceToSqr(end):start.distanceToSqr(block.getLocation());
        EntityHitResult entity=ProjectileHits.find(world,this,start,end,
            getBoundingBox().expandTowards(end.subtract(start)).inflate(1),candidate->WeaponDamage.canHit(world,originalShooter,candidate,shooterVoid));
        if(entity!=null&&start.distanceToSqr(entity.getLocation())>stopDistance)entity=null;
        if(entity!=null)stopDistance=start.distanceToSqr(entity.getLocation());
        if(crossing!=null&&crossing.distance()>stopDistance+1e-6)crossing=null;
        if(crossing!=null){
            // Use the actual intersection, avoiding excessive tangent offset on a high-speed crossing.
            setPos(crossing.position());xo=start.x;yo=start.y;zo=start.z;
            if(crossing.portal().transmissionEnabled()&&PortalTeleportService.tryTeleport(this,crossing.portal())==PortalTeleportService.TraversalResult.TELEPORTED){
                tickets.release(); // The native portal owns its exit footprint; do not retain the entrance.
                Diagnostics.debug("WEAPON_PROJECTILE_PORTAL","projectile",getUUID(),"portal",crossing.portal().getUUID(),"age",flightTicks);
                return;
            }
            impact(crossing.position(),null);return;
        }
        if(entity!=null){dispatchImpact(entity,end);return;}
        if(block.getType()!=HitResult.Type.MISS){dispatchImpact(block,end);return;}
        if(heightLimited){discard();return;}
        // Native arrow tick supplies projectile ownership, movement/sync and water interaction.
        // Our preflight sweep owns hits. Replace vanilla drag/gravity with the two verified profiles.
        super.tick();setDeltaMovement(nextVelocity(velocity));
    }
    private Vec3 nextVelocity(Vec3 velocity){return BulletBallistics.next(velocity,blast(),isInWater());}
    private static boolean valid(Vec3 value){return Double.isFinite(value.x)&&Double.isFinite(value.y)&&Double.isFinite(value.z);}
    private void dispatchImpact(HitResult hit,Vec3 end){
        ServerLevel world=(ServerLevel)level();
        Vec3 beforePosition=position(),beforeVelocity=getDeltaMovement();
        var result=ForgeEventFactory.onProjectileImpactResultNullable(this,hit);
        if(isRemoved())return;
        if(result==null||(result==ProjectileImpactEvent.ImpactResult.SKIP_ENTITY&&hit.getType()==HitResult.Type.ENTITY)){
            // A reflection handler owns its changed velocity/position. Do not overwrite it with the
            // pre-impact velocity; the next server tick validates and loads the redirected path.
            if(position().equals(beforePosition))setPos(getDeltaMovement().equals(beforeVelocity)?end:hit.getLocation());
            return;
        }
        if(result==ProjectileImpactEvent.ImpactResult.STOP_AT_CURRENT_NO_DAMAGE){setPos(hit.getLocation());discard();return;}
        impact(hit.getLocation(),hit instanceof EntityHitResult entity?WeaponDamage.living(entity.getEntity()):null);
    }
    private void impact(Vec3 point,LivingEntity target){
        ServerLevel world=(ServerLevel)level();
        if(blast()){
            WeaponDamage.blast(world,originalShooter,target==null?point:target.getBoundingBox().getCenter(),shooterVoid,this);
            WeaponImpactFeedback.blast(world,point);
        }
        else if(target!=null)WeaponDamage.single(world,originalShooter,target,shooterVoid,this);
        Diagnostics.debug("WEAPON_PROJECTILE_IMPACT","projectile",getUUID(),"blast",blast(),"target",target==null?null:target.getUUID(),"age",flightTicks);
        discard();
    }
    private record PortalCrossing(PortalEntity portal,Vec3 position,double distance){}
    private PortalCrossing firstPortal(ServerLevel world,Vec3 start,Vec3 end,double limit){
        PortalCrossing first=null;
        Vec3 half=new Vec3(0,getBbHeight()*.5,0),from=start.add(half),to=end.add(half);
        UUID exit=EntityPortalData.hasExitLock(this)?EntityPortalData.exitLock(this):null;
        for(PortalEntity portal:PortalPairService.nearbyPortals(world,new AABB(start,end).inflate(.5))){
            if(portal.phase()==PortalEntity.PHASE_CLOSING||portal.getUUID().equals(exit))continue;
            if (Math.abs(portal.signedPlaneDistance(from) - portal.signedPlaneDistance(to)) < 1e-6) continue;
            double progress = portal.sweepPassage(from, to, getBbWidth() * .5, getBbHeight() * .5, getBbWidth() * .5);
            if (progress < 0) continue;
            Vec3 center = from.lerp(to, progress);
            Vec3 point=center.subtract(half);
            double distance=start.distanceToSqr(point);
            if(distance>limit+1e-6||(first!=null&&distance>=first.distance()))continue;
            first=new PortalCrossing(portal,point,distance);
        }
        if(exit!=null){
            Entity entity=world.getEntity(exit);
            if(!(entity instanceof PortalEntity portal)||!portal.holdsExitLock(this))EntityPortalData.removeExitLock(this);
        }
        return first;
    }
    @Override public void remove(RemovalReason reason){if(tickets!=null)tickets.release();super.remove(reason);}
    @Override public void addAdditionalSaveData(CompoundTag tag){
        super.addAdditionalSaveData(tag);
        if(originalShooter!=null)tag.putUUID("WeaponShooter",originalShooter);
        tag.putBoolean("WeaponVoid",shooterVoid);tag.putBoolean("WeaponBlast",blast());tag.putInt("WeaponAge",flightTicks);
        tag.putBoolean("WeaponYellow",yellow());tag.putBoolean("WeaponMuzzleBlocked",muzzleBlocked);
    }
    @Override public void readAdditionalSaveData(CompoundTag tag){
        super.readAdditionalSaveData(tag);
        originalShooter=tag.hasUUID("WeaponShooter")?tag.getUUID("WeaponShooter"):null;
        shooterVoid=tag.getBoolean("WeaponVoid");entityData.set(BLAST,tag.getBoolean("WeaponBlast"));
        entityData.set(YELLOW,!tag.contains("WeaponYellow")||tag.getBoolean("WeaponYellow"));muzzleBlocked=tag.getBoolean("WeaponMuzzleBlocked");refreshDimensions();
        flightTicks=Math.max(0,tag.getInt("WeaponAge"));pickup=Pickup.DISALLOWED;setNoGravity(true);setNoPhysics(true);
    }
}
