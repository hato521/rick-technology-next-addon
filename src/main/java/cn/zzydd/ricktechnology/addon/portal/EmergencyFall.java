/** 【主附属】仅紧急坠落源门距离局部修正，原生放置/碰撞仍由 PortalPairService 决定。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code Diagnostics.java}、{@code core/FallPrediction.java}
 * {@code portal/LoadedBlockView.java}、{@code portal/PortalHooks.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code network/AddonNetwork.java}、{@code client/ClientEvents.java}、{@code server/EmergencyService.java}
 * {@code portal/PortalHooks.java}、{@code portal/NativePortalEvents.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService.Placement;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.core.FallPrediction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.*;

/** One key snapshot -> one bounded source-placement hint. No tick listener or post-key flight tracking. */
public final class EmergencyFall {
    public static final int MAX_READS=1024;
    // The branch is deliberately near straight down; ordinary downward/forward fire remains native.
    private static final double MIN_DOWN=.99,HALF_BODY=.3,PORTAL_RADIUS=1.65;
    public record Input(boolean freeFall,double speed) {
        public static Input capture(Player player) {
            double speed=-player.getDeltaMovement().y;
            return new Input(ordinaryFall(player)&&FallPrediction.validSpeed(speed),speed);
        }
        public void write(FriendlyByteBuf buffer){buffer.writeBoolean(freeFall);buffer.writeDouble(speed);}
        public static Input read(FriendlyByteBuf buffer){return new Input(buffer.readBoolean(),buffer.readDouble());}
    }
    public record Snapshot(Vec3 feet,Vec3 eye,Vec3 look,double speed,int minimum,String skip) {}
    public record Result(Placement placement,String reason,boolean applied,double height,boolean heightLowerBound,
                         double requested,double distance,double clearance,int reads) {}
    private record Ground(double top,double height,boolean lowerBound) {}
    private EmergencyFall() {}
    private static boolean ordinaryFall(Player p) {
        return !p.onGround()&&p.fallDistance>0&&!p.isFallFlying()&&!p.getAbilities().flying
            &&!p.isSpectator()&&!p.isPassenger()&&!p.isNoGravity()&&!p.isInWaterOrBubble()
            &&!p.isInLava()&&!p.onClimbable()&&!p.hasEffect(MobEffects.SLOW_FALLING)&&!p.hasEffect(MobEffects.LEVITATION);
    }
    /** The client contributes only a bounded speed hint and a key-time veto, never a position.
     * Server position/aim/state, terrain, prediction horizon and all native fire checks remain authoritative.
     */
    public static Snapshot capture(ServerPlayer player,Input input) {
        Vec3 look=player.getViewVector(1);String skip=null;
        if(input==null||!input.freeFall())skip="key_not_free_fall";
        else if(!FallPrediction.validSpeed(input.speed()))skip="invalid_or_nonstandard_speed";
        else if(!ordinaryFall(player))skip="server_not_free_fall";
        else if(-look.y<MIN_DOWN)skip="aim_not_straight_down";
        return new Snapshot(player.position(),player.getEyePosition(),look,input==null?0:input.speed(),
            AddonConfig.settings().emergencyFallMinHeight(),skip);
    }
    public static Placement source(Placement nativePlacement,PortalHooks.Scope scope,int baseDistance) {
        if(scope==null||!scope.metadata.getBoolean("emergency")||scope.fallSnapshot==null)return nativePlacement;
        Snapshot snapshot=scope.fallSnapshot;
        if(snapshot.skip()!=null||nativePlacement.normal()!=Direction.UP) {
            Diagnostics.info("EMERGENCY_FALL_SKIPPED","trace",scope.trace(),"owner",scope.player.getUUID(),
                "reason",snapshot.skip()!=null?snapshot.skip():"native_source_not_horizontal","reads",0,"snapshotOnly",true);
            return nativePlacement;
        }
        LoadedBlockView view=LoadedBlockView.loaded(scope.player.serverLevel(),MAX_READS);
        try {
            Result result=resolve(view,snapshot,nativePlacement,baseDistance);
            Diagnostics.info(result.applied()?"EMERGENCY_FALL_PLACED":"EMERGENCY_FALL_SKIPPED",
                "trace",scope.trace(),"owner",scope.player.getUUID(),"reason",result.reason(),
                "height",result.height(),"heightLowerBound",result.heightLowerBound(),"minimum",snapshot.minimum(),
                "speed",snapshot.speed(),"baseDistance",baseDistance,"requestedDistance",result.requested(),
                "finalDistance",result.distance(),"clearance",result.clearance(),"placement",result.placement(),
                "reads",result.reads(),"snapshotOnly",true,"chunkRequested",false);
            if(result.reason().equals("budget")||result.reason().equals("unloaded"))
                Diagnostics.warn("EMERGENCY_FALL_UNAVAILABLE","trace",scope.trace(),"reason",result.reason(),
                    "reads",result.reads(),"fallback","native_source");
            return result.placement();
        } catch(RuntimeException error) {
            Diagnostics.error("EMERGENCY_FALL_ERROR",error,"trace",scope.trace(),"fallback","native_source");
            return nativePlacement;
        }
    }
    /** Local collision geometry, separately testable using real Minecraft shapes. */
    public static Result resolve(LoadedBlockView view,Snapshot shot,Placement original,int baseDistance) {
        double height=0,requested=baseDistance,clearance=0;boolean lower=false;
        try {
            if(shot.skip()!=null||original.normal()!=Direction.UP||-shot.look().y<MIN_DOWN
                ||!FallPrediction.validSpeed(shot.speed()))return skipped(view,original,"snapshot_ineligible",0,false,baseDistance);
            // Once the height bucket saturates, a proved empty interval is sufficient.
            // No need to find the world's bottom for a player hundreds of blocks above it.
            // The gun's saved base distance was already clamped by the base. Only the
            // key-time free-fall lead may extend beyond its maximum, including 128.
            double down=-shot.look().y;
            clearance=FallPrediction.clearance(shot.speed());
            double farthest=FallPrediction.requested(baseDistance,6,shot.speed(),down);
            double depth=Math.max(farthest*down+clearance,(long)shot.minimum()+40L);
            Ground ground=ground(view,shot.feet(),depth);height=ground.height();lower=ground.lowerBound();
            if(view.missing)return skipped(view,original,"unloaded",height,lower,baseDistance);
            if(height<shot.minimum())return skipped(view,original,"below_height_threshold",height,lower,baseDistance);
            requested=FallPrediction.requested(baseDistance,FallPrediction.horizon(height,shot.minimum()),shot.speed(),down);
            double distance=requested;
            // An empty interval is only a lower bound: keep clearance above its bottom as
            // well, since an unseen floor could begin immediately after that interval.
            double highestPossibleFloor=lower?shot.feet().y-height:ground.top();
            distance=Math.min(distance,(shot.eye().y-highestPossibleFloor-clearance)/down);
            Vec3 end=shot.eye().add(shot.look().scale(requested));
            // The native source probe stops at 5 blocks; extend only this eligible shot.
            // No fluid forcing: terrain/exit rules still belong to the base mod.
            var hit=BlockGetter.traverseBlocks(shot.eye(),end,view,
                (v,pos)->v.getBlockState(pos).getCollisionShape(v,pos).clip(shot.eye(),end,pos),v->null);
            if(view.missing)return skipped(view,original,"unloaded",height,lower,baseDistance);
            if(hit!=null)
                distance=Math.min(distance,Math.sqrt(shot.eye().distanceToSqr(hit.getLocation()))-clearance/down);
            // Two local checks at most. The full horizontal plane must not slice a nearby
            // slab, snow pile or slope, even when the central ray itself is clear.
            for(int attempt=0;attempt<2;attempt++) {
                if(distance<1)return skipped(view,original,"insufficient_source_room",height,lower,baseDistance);
                Vec3 center=shot.eye().add(shot.look().scale(distance));
                double obstacle=planeObstacle(view,center);
                if(view.missing)return skipped(view,original,"unloaded",height,lower,baseDistance);
                if(!Double.isFinite(obstacle)) {
                    var placed=new Placement(center,original.normal());
                    return new Result(placed,distance<requested-.00001?"ground_or_obstacle_limited":"predicted_fall",
                        true,height,lower,requested,distance,clearance,view.reads);
                }
                distance=Math.min(distance,(shot.eye().y-obstacle-clearance)/down);
            }
            return skipped(view,original,"source_plane_obstructed",height,lower,baseDistance);
        } catch(LoadedBlockView.ReadLimit ignored) {
            return new Result(original,"budget",false,height,lower,requested,baseDistance,clearance,view.reads);
        }
    }
    private static Result skipped(LoadedBlockView view,Placement original,String reason,double height,boolean lower,int base) {
        return new Result(original,reason,false,height,lower,base,base,0,view.reads);
    }
    private static Ground ground(LoadedBlockView view,Vec3 feet,double depth) {
        AABB footprint=new AABB(feet.x-HALF_BODY,feet.y-depth,feet.z-HALF_BODY,
            feet.x+HALF_BODY,feet.y,feet.z+HALF_BODY);
        int bottom=Math.max(view.getMinBuildHeight(),(int)Math.floor(feet.y-depth));
        int start=Math.min(view.getMaxBuildHeight()-1,(int)Math.floor(feet.y-.00001));
        for(long row=start;row>=bottom;row--) {
            int y=(int)row;
            double top=Double.NEGATIVE_INFINITY;
            for(int x=(int)Math.floor(footprint.minX);x<=Math.floor(footprint.maxX-.00001);x++)
                for(int z=(int)Math.floor(footprint.minZ);z<=Math.floor(footprint.maxZ-.00001);z++)
                    top=Math.max(top,top(view,new BlockPos(x,y,z),footprint,feet.y));
            if(Double.isFinite(top))return new Ground(top,Math.max(0,feet.y-top),false);
            if(view.missing)break;
        }
        return new Ground(Double.NaN,depth,true);
    }
    private static double planeObstacle(LoadedBlockView view,Vec3 center) {
        AABB plane=new AABB(center.x-PORTAL_RADIUS,center.y-.13,center.z-PORTAL_RADIUS,
            center.x+PORTAL_RADIUS,center.y+.13,center.z+PORTAL_RADIUS);
        double top=Double.NEGATIVE_INFINITY;
        // Include the block below for shapes extending above one block (e.g. fences).
        for(int y=(int)Math.floor(plane.minY)-1;y<=Math.floor(plane.maxY);y++)
            for(int x=(int)Math.floor(plane.minX);x<=Math.floor(plane.maxX);x++)
                for(int z=(int)Math.floor(plane.minZ);z<=Math.floor(plane.maxZ);z++)
                    top=Math.max(top,top(view,new BlockPos(x,y,z),plane,Double.POSITIVE_INFINITY));
        return top;
    }
    private static double top(LoadedBlockView view,BlockPos pos,AABB box,double ceiling) {
        var state=view.stateIfKnown(pos);if(state==null)return Double.NEGATIVE_INFINITY;
        var shape=state.getCollisionShape(view,pos);if(shape.isEmpty())return Double.NEGATIVE_INFINITY;
        double[] top={Double.NEGATIVE_INFINITY};int[] pieces={0};
        shape.forAllBoxes((x1,y1,z1,x2,y2,z2)->{
            if(++pieces[0]>128)throw new LoadedBlockView.ReadLimit();
            double highest=pos.getY()+y2;
            if(highest<=ceiling+.00001&&highest>box.minY&&pos.getY()+y1<box.maxY
                &&pos.getX()+x2>box.minX&&pos.getX()+x1<box.maxX
                &&pos.getZ()+z2>box.minZ&&pos.getZ()+z1<box.maxZ)top[0]=Math.max(top[0],highest);
        });
        return top[0];
    }
}
