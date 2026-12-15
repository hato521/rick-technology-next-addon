package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.ricktechnology.addon.phase.VoidState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import java.util.HashMap;
import java.util.Map;

/** Linked: WeaponProjectiles/PortalBullet, LaserPath and the held-gun renderer.
 * Server eye ray chooses the sight point; both rendered model and real projectile use this muzzle.
 * All terrain reads use already loaded chunks, with cold terrain acting as a solid barrier.
 */
public final class MuzzleAim {
    public static final double RIGHT=.22,DOWN=.22,FORWARD=.65,MAX_SIGHT_RANGE=128;
    private static final double QUERY_MIN=-33_554_427,QUERY_MAX=33_554_411;
    public record Shot(Vec3 origin,Vec3 direction,Vec3 target,boolean obstructed,boolean targetHit){}
    private MuzzleAim(){}
    public static Vec3 muzzle(LivingEntity shooter,InteractionHand hand){
        return muzzle(shooter.getEyePosition(),shooter.getLookAngle(),shooter.getYRot(),
            (hand==InteractionHand.MAIN_HAND?shooter.getMainArm():shooter.getMainArm().getOpposite())==HumanoidArm.RIGHT);
    }
    public static Vec3 muzzle(Vec3 eye,Vec3 look,float yaw,boolean rightHand){
        Vec3 direction=look.normalize();double angle=Math.toRadians(yaw);
        Vec3 right=new Vec3(-Math.cos(angle),0,-Math.sin(angle));
        Vec3 up=right.cross(direction).normalize();
        return eye.add(direction.scale(FORWARD)).add(right.scale(rightHand?RIGHT:-RIGHT)).subtract(up.scale(DOWN));
    }
    public static Shot aim(ServerPlayer shooter,InteractionHand hand,double requestedRange){
        Vec3 eye=shooter.getEyePosition(),look=shooter.getLookAngle().normalize(),muzzle=muzzle(shooter,hand);
        ServerLevel world=shooter.serverLevel();LoadedBlocks blocks=new LoadedBlocks(world);
        if(!finite(eye)||!finite(look)||!finite(muzzle)||!Double.isFinite(requestedRange)||requestedRange<=0)
            return new Shot(eye,look,eye,true,false);
        var clearance=blocks.clip(new ClipContext(eye,muzzle,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,shooter));
        if(blocks.blocked(eye,shooter)||blocks.blocked(muzzle,shooter)||clearance.getType()!=HitResult.Type.MISS)
            return new Shot(clearance.getType()==HitResult.Type.MISS?muzzle:clearance.getLocation(),look,eye,true,false);
        double range=Math.min(MAX_SIGHT_RANGE,requestedRange);
        Vec3 end=eye.add(look.scale(range));
        var block=blocks.clip(new ClipContext(eye,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,shooter));
        Vec3 target=block.getType()==HitResult.Type.MISS?end:block.getLocation();boolean hit=block.getType()!=HitResult.Type.MISS;
        AABB query=new AABB(eye,target).inflate(1);
        // BTC's extreme-coordinate fallback scans a whole world; never enter that fallback.
        if(query.minX>=QUERY_MIN&&query.maxX<=QUERY_MAX&&query.minZ>=QUERY_MIN&&query.maxZ<=QUERY_MAX){
            boolean phase=VoidState.active(shooter);double closest=eye.distanceToSqr(target);
            for(Entity entity:world.getEntities(shooter,query,e->WeaponDamage.canHit(world,shooter.getUUID(),e,phase))){
                AABB box=entity.getBoundingBox();var intersection=box.clip(eye,target);
                Vec3 point=box.contains(eye)?eye:intersection.orElse(null);
                if(point!=null&&eye.distanceToSqr(point)<closest){closest=eye.distanceToSqr(point);target=point;hit=true;}
            }
        }
        Vec3 direction=target.subtract(muzzle);
        return new Shot(muzzle,direction.lengthSqr()<1e-10?look:direction.normalize(),target,false,hit);
    }
    public static Vec3 velocity(Shot shot,boolean blast,boolean water){
        return shot.targetHit()?BulletBallistics.aim(shot.target().subtract(shot.origin()),blast,water)
            :shot.direction().scale(BulletBallistics.speed(blast));
    }
    private static boolean finite(Vec3 point){return Double.isFinite(point.x)&&Double.isFinite(point.y)&&Double.isFinite(point.z);}
    private static final class LoadedBlocks implements BlockGetter {
        private final ServerLevel level;private final Map<Long,LevelChunk> chunks=new HashMap<>();
        LoadedBlocks(ServerLevel level){this.level=level;}
        private LevelChunk chunk(BlockPos pos){
            int x=pos.getX()>>4,z=pos.getZ()>>4;long key=ChunkPos.asLong(x,z);
            if(!chunks.containsKey(key))chunks.put(key,level.getChunkSource().getChunkNow(x,z));
            return chunks.get(key);
        }
        boolean blocked(Vec3 point,Entity entity){
            BlockPos pos=BlockPos.containing(point);Vec3 local=point.subtract(Vec3.atLowerCornerOf(pos));
            for(AABB box:getBlockState(pos).getCollisionShape(this,pos,CollisionContext.of(entity)).toAabbs())if(box.contains(local))return true;
            return false;
        }
        public BlockState getBlockState(BlockPos pos){LevelChunk c=chunk(pos);return c==null?Blocks.BARRIER.defaultBlockState():c.getBlockState(pos);}
        public FluidState getFluidState(BlockPos pos){return getBlockState(pos).getFluidState();}
        public BlockEntity getBlockEntity(BlockPos pos){LevelChunk c=chunk(pos);return c==null?null:c.getBlockEntities().get(pos);}
        public int getMinBuildHeight(){return level.getMinBuildHeight();}
        public int getHeight(){return level.getHeight();}
    }
}
