/** 【主附属】光线复用已加载原生门配对、状态与方向基，不触发实体传送。
 * 联动：WeaponService 使用分段/命中结果；WeaponDamage 保留原射手权限；PortalAccess 保留紧急门名单；
 * PortalLedger 仅在光线实际进入出口段后撤销未使用退款。不开新票据，不挂载维度，不调用 tryTeleport。
 */
package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import cn.zzydd.ricktechnology.addon.portal.PortalAccess;
import cn.zzydd.ricktechnology.addon.server.PortalLedger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import java.util.*;

/** Server-thread, read-only ray geometry apart from the idempotent successful-use receipt.
 * At most eight portal traversals/nine segments and three distinct living targets per shot tick.
 */
public final class LaserPath {
    public static final int MAX_TRAVERSALS=8,MAX_SEGMENTS=MAX_TRAVERSALS+1,MAX_TARGETS=3;
    public static final double MAX_DISTANCE=30;
    private static final double EPS=1e-7;
    // Outside this interval BTC falls back to scanning every world entity section. Stop instead.
    private static final double QUERY_MIN=-33_554_429.0,QUERY_MAX=33_554_413.0;
    public record Segment(ServerLevel level,Vec3 from,Vec3 to){}
    public record Hit(ServerLevel level,LivingEntity target,double distance){}
    public record Result(List<Segment> segments,List<Hit> hits,double traveled){
        public Result{segments=List.copyOf(segments);hits=List.copyOf(hits);}
    }
    private record Crossing(PortalEntity portal,Vec3 point,double distance){}
    private record Candidate(LivingEntity target,double distance){}
    private record Exit(ServerLevel level,Vec3 point,Vec3 direction,UUID portal){}
    private LaserPath(){}

    public static Result trace(ServerPlayer shooter,double maxDistance){
        return trace(shooter,shooter==null?Vec3.ZERO:shooter.getEyePosition(),
            shooter==null?Vec3.ZERO:shooter.getLookAngle(),maxDistance);
    }
    /** WeaponService supplies MuzzleAim's shared gun origin; the eye remains the aiming reference. */
    public static Result trace(ServerPlayer shooter,MuzzleAim.Shot aim,double maxDistance){
        if(aim.obstructed())return new Result(List.of(),List.of(),0);
        return trace(shooter,aim.origin(),aim.direction(),maxDistance);
    }
    private static Result trace(ServerPlayer shooter,Vec3 origin,Vec3 look,double maxDistance){
        List<Segment> segments=new ArrayList<>();List<Hit> hits=new ArrayList<>();
        if(shooter==null||!Double.isFinite(maxDistance)||maxDistance<=0)return new Result(segments,hits,0);
        ServerLevel world=shooter.serverLevel();Vec3 start=origin,direction=look;
        if(!finite(start)||!finite(direction)||direction.lengthSqr()<EPS)return new Result(segments,hits,0);
        direction=direction.normalize();double remaining=Math.min(MAX_DISTANCE,maxDistance),traveled=0;
        Set<UUID> targets=new HashSet<>(),entered=new HashSet<>();UUID exitPortal=null;
        List<UUID> pendingUses=new ArrayList<>();boolean phase=VoidState.active(shooter);
        for(int traversal=0;traversal<=MAX_TRAVERSALS&&remaining>EPS;traversal++){
            double safeDistance=safeQueryDistance(start,direction,remaining);
            if(safeDistance<=EPS)break;
            LoadedBlocks blocks=new LoadedBlocks(world);
            if(!blocks.loaded(start)||blocks.blocked(start,shooter))break;
            Vec3 end=start.add(direction.scale(safeDistance));
            var block=blocks.clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,shooter));
            if(block.isInside())break;
            if(block.getType()!=HitResult.Type.MISS)end=block.getLocation();
            Crossing crossing=firstPortal(world,start,end,exitPortal);
            if(crossing!=null)end=crossing.point();
            int previousHits=hits.size();
            for(Candidate candidate:candidates(shooter,world,start,end,phase)){
                if(!targets.add(candidate.target().getUUID()))continue;
                hits.add(new Hit(world,candidate.target(),traveled+candidate.distance()));
                if(hits.size()==MAX_TARGETS){end=start.add(direction.scale(candidate.distance()));crossing=null;break;}
            }
            double length=start.distanceTo(end);
            if(length>EPS){
                segments.add(new Segment(world,start,end));traveled+=length;remaining=Math.max(0,remaining-length);
            }
            // A target covering the exact exit is also real use. Retain earlier pairs across
            // coincident zero-length portal segments; cold/solid exits still break before this point.
            if(!pendingUses.isEmpty()&&(length>EPS||hits.size()>previousHits)){
                for(UUID pair:pendingUses)
                    cn.zzydd.ricktechnology.addon.server.RefundService.traversed(world.getServer(),pair);
                pendingUses.clear();
            }
            if(hits.size()==MAX_TARGETS||crossing==null||traversal==MAX_TRAVERSALS||remaining<=EPS)break;
            if(!entered.add(crossing.portal().getUUID()))break;
            Exit exit=exit(world,crossing.portal(),start,direction,crossing.point());
            if(exit==null)break;
            pendingUses.add(crossing.portal().pairId());world=exit.level();start=exit.point();direction=exit.direction();exitPortal=exit.portal();
            // No epsilon displacement: exact exit-plane origin preserves both distance and thin-wall hits.
            // Only that exit portal is excluded from this next straight segment's crossing search.
        }
        return new Result(segments,hits,traveled);
    }
    private static List<Candidate> candidates(ServerPlayer shooter,ServerLevel world,Vec3 start,Vec3 end,boolean phase){
        List<Candidate> result=new ArrayList<>();
        for(Entity entity:world.getEntities(shooter,new AABB(start,end).inflate(1),e->WeaponDamage.canHit(world,shooter.getUUID(),e,phase))){
            LivingEntity target=WeaponDamage.living(entity);if(target==null)continue;
            AABB bounds=entity.getBoundingBox().inflate(.15);
            if(bounds.contains(start))result.add(new Candidate(target,0));
            else bounds.clip(start,end).ifPresent(point->result.add(new Candidate(target,start.distanceTo(point))));
        }
        result.sort(Comparator.comparingDouble(Candidate::distance));return result;
    }
    private static Crossing firstPortal(ServerLevel world,Vec3 start,Vec3 end,UUID exitPortal){
        Crossing first=null;
        for(PortalEntity portal:PortalPairService.nearbyPortals(world,new AABB(start,end).inflate(.01))){
            if(portal.getUUID().equals(exitPortal))continue;
            double progress = portal.sweepPassage(start, end, 0, 0, 0);
            if (progress < 0 || Math.abs(portal.signedPlaneDistance(start) - portal.signedPlaneDistance(end)) < EPS) continue;
            Vec3 point = start.lerp(end, progress);
            double distance=start.distanceTo(point);
            if(first==null||distance<first.distance())first=new Crossing(portal,point,distance);
        }
        return first;
    }
    private static Exit exit(ServerLevel sourceWorld,PortalEntity source,Vec3 start,Vec3 direction,Vec3 intersection){
        PortalEntity target=PortalPairService.partner(source);
        if(!permitted(source)||target==null||!permitted(target)||!(target.level() instanceof ServerLevel targetWorld)
                ||targetWorld.getServer()!=sourceWorld.getServer()
                ||targetWorld.getServer().getLevel(targetWorld.dimension())!=targetWorld)return null;
        double entrySide=source.signedPlaneDistance(start);
        if(Math.abs(entrySide)<EPS)entrySide=-direction.dot(normal(source.normal()));
        double sign=entrySide>=0?1:-1;
        Basis from=Basis.create(normal(source.normal()).scale(-sign)),to=Basis.create(normal(target.normal()).scale(sign));
        Vec3 relative=intersection.subtract(source.position());
        Vec3 point=target.position().add(to.u().scale(relative.dot(from.u()))).add(to.v().scale(relative.dot(from.v())));
        Vec3 next=to.u().scale(direction.dot(from.u())).add(to.v().scale(direction.dot(from.v())))
            .add(to.forward().scale(direction.dot(from.forward()))).normalize();
        if(!finite(point)||!finite(next)||!withinExitBounds(targetWorld,target,point))return null;
        return new Exit(targetWorld,point,next,target.getUUID());
    }
    private static boolean permitted(PortalEntity portal){
        // Native arrows have no emergency allow-list identity; do not substitute the shooter UUID.
        return !portal.isPersonalPassage()&&!portal.isRemoved()&&portal.phase()!=PortalEntity.PHASE_CLOSING&&portal.transmissionEnabled()
            &&(Object)portal instanceof PortalAccess access&&access.rtaddon$allowed()==null;
    }
    private static boolean withinExitBounds(ServerLevel world,PortalEntity portal,Vec3 point){
        boolean yellow=portal.style()==PortalStyle.YELLOW;
        return (yellow&&RickTechnologyApi.extremeCoordinatesEnabled()||Level.isInSpawnableBounds(BlockPos.containing(point)))
            &&point.y>=world.getMinBuildHeight()-64
            &&(yellow&&ServerConfig.evilMortyBypassesWorldBorder()||world.getWorldBorder().isWithinBounds(new AABB(point,point).inflate(EPS)));
    }
    /** Copied from the verified private 1.0.1 PortalTeleportService.Basis; only vector mapping, no teleport. */
    private record Basis(Vec3 u,Vec3 v,Vec3 forward){
        static Basis create(Vec3 forward){
            Vec3 u=Math.abs(forward.y)>.5?new Vec3(1,0,0):new Vec3(forward.z,0,-forward.x).normalize();
            return new Basis(u,forward.cross(u).normalize(),forward);
        }
    }
    private static Vec3 normal(Direction direction){return Vec3.atLowerCornerOf(direction.getNormal());}
    private static boolean finite(Vec3 point){return Double.isFinite(point.x)&&Double.isFinite(point.y)&&Double.isFinite(point.z);}
    private static double safeQueryDistance(Vec3 start,Vec3 direction,double distance){
        double minimum=QUERY_MIN+1.01,maximum=QUERY_MAX-1.01;
        if(start.x<minimum||start.x>maximum||start.z<minimum||start.z>maximum)return 0;
        if(direction.x>EPS)distance=Math.min(distance,(maximum-start.x)/direction.x);
        else if(direction.x<-EPS)distance=Math.min(distance,(minimum-start.x)/direction.x);
        if(direction.z>EPS)distance=Math.min(distance,(maximum-start.z)/direction.z);
        else if(direction.z<-EPS)distance=Math.min(distance,(minimum-start.z)/direction.z);
        return Math.max(0,distance);
    }
    /** Native DDA and collision shapes over already-FULL chunks; cold blocks are solid barriers.
     * Passing this BlockGetter to shape queries also prevents adjacent-state lookups from loading chunks.
     */
    private static final class LoadedBlocks implements BlockGetter {
        private final ServerLevel level;private final Map<Long,LevelChunk> chunks=new HashMap<>();
        LoadedBlocks(ServerLevel level){this.level=level;}
        private LevelChunk chunk(BlockPos point){
            int x=point.getX()>>4,z=point.getZ()>>4;long key=ChunkPos.asLong(x,z);
            if(!chunks.containsKey(key))chunks.put(key,level.getChunkSource().getChunkNow(x,z));
            return chunks.get(key);
        }
        boolean loaded(Vec3 point){return chunk(BlockPos.containing(point))!=null;}
        boolean blocked(Vec3 point,Entity shooter){
            BlockPos pos=BlockPos.containing(point);Vec3 local=point.subtract(Vec3.atLowerCornerOf(pos));
            for(AABB box:getBlockState(pos).getCollisionShape(this,pos,CollisionContext.of(shooter)).toAabbs())
                if(box.contains(local))return true;
            return false;
        }
        @Override public BlockState getBlockState(BlockPos pos){
            LevelChunk chunk=chunk(pos);return chunk==null?Blocks.BARRIER.defaultBlockState():chunk.getBlockState(pos);
        }
        @Override public FluidState getFluidState(BlockPos pos){return getBlockState(pos).getFluidState();}
        @Override public BlockEntity getBlockEntity(BlockPos pos){LevelChunk chunk=chunk(pos);return chunk==null?null:chunk.getBlockEntities().get(pos);}
        @Override public int getMinBuildHeight(){return level.getMinBuildHeight();}
        @Override public int getHeight(){return level.getHeight();}
    }
}
