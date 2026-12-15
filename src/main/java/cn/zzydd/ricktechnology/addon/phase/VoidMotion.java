/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code phase/VoidAccess.java}、{@code phase/VoidGeometry.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code mixin/VoidEntityMixin.java}、{@code phase/VoidPhase.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.phase;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Keep native gravity/jump/modded velocity; replace only the local collision projection. */
public final class VoidMotion {
    private VoidMotion(){}
    public static Vec3 collide(Player p,Vec3 motion){
        VoidAccess a=(VoidAccess)p;
        VoidGeometry geometry=new VoidGeometry(p.level());
        Vec3 at=p.position(),next=at.add(motion);
        boolean inside=geometry.inside(p),nextInside=geometry.insideAt(p,next);
        Vec3 origin=a.rtaddon$voidOrigin();
        if(!inside||origin==null){origin=at;a.rtaddon$voidOrigin(origin);}
        if(!inside&&nextInside){
            // Pin the actual wall entry to within 1/16 of this movement, only on the crossing tick.
            Vec3 delta=next.subtract(at);double low=0,high=1;
            for(int n=0;n<4;n++){double mid=(low+high)*.5;if(geometry.insideAt(p,at.add(delta.scale(mid))))high=mid;else low=mid;}
            origin=at.add(delta.scale(low));a.rtaddon$voidOrigin(origin);
        }
        int depth=a.rtaddon$voidDepth();
        if(nextInside&&beyond(origin,at,next,depth)){
            // Keep a tangent slide and allow returning toward the entry after a forced deep teleport.
            Vec3 x=new Vec3(motion.x,0,0),z=new Vec3(0,0,motion.z);
            double mx=beyond(origin,at,at.add(x),depth)?0:motion.x;
            double mz=beyond(origin,at,at.add(z),depth)?0:motion.z;
            double my=beyond(origin,at,at.add(0,motion.y,0),depth)?0:motion.y;
            motion=new Vec3(mx,my,mz);
            if(beyond(origin,at,at.add(motion),depth))motion=new Vec3(0,my,0);
        }
        double dy=geometry.downward(p,p.getBoundingBox(),motion.y);
        a.rtaddon$voidWall(inside);p.resetFallDistance();
        return new Vec3(motion.x,dy,motion.z);
    }
    public static boolean beyond(Vec3 origin,Vec3 current,Vec3 next,int depth){
        double before=current.distanceToSqr(origin),after=next.distanceToSqr(origin);
        return after>depth*depth+1e-6&&after>before+1e-6;
    }
}
