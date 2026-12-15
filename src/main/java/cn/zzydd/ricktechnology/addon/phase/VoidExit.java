/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code phase/VoidGeometry.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code phase/VoidPhase.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.phase;

import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Exit-only rays plus retrace samples, ordered by distance. O(depth), never O(depth cubed). */
public final class VoidExit {
    public record Anchor(ServerLevel level,Vec3 position){}
    private static final Vec3[] AXES={new Vec3(1,0,0),new Vec3(-1,0,0),new Vec3(0,1,0),new Vec3(0,-1,0),new Vec3(0,0,1),new Vec3(0,0,-1)};
    private final ServerLevel level;
    private final List<Vec3> candidates=new ArrayList<>();
    private int index;
    public VoidExit(ServerLevel level,Vec3 origin,int depth,Anchor lastClear){
        this.level=level;
        for(int distance=1;distance<=depth;distance++)for(Vec3 axis:AXES)
            candidates.add(origin.add(axis.scale(distance)));
        if(lastClear!=null&&lastClear.level()==level) {
            Vec3 back=lastClear.position().subtract(origin);
            int steps=Math.min(depth*4+4,(int)Math.ceil(back.length()*4));
            for(int n=1;n<=steps;n++){
                Vec3 point=origin.add(back.scale((double)n/steps));
                if(point.distanceToSqr(origin)<=depth*depth)candidates.add(point);
            }
        }
        candidates.sort(Comparator.comparingDouble(p->p.distanceToSqr(origin)));
    }
    public Anchor next(ServerPlayer player,int budget){
        VoidGeometry geometry=new VoidGeometry(level);
        for(int n=0;n<budget&&index<candidates.size();n++) {
            Vec3 point=candidates.get(index++);
            if(geometry.clear(player,point,false))return new Anchor(level,point);
        }
        return null;
    }
    public boolean done(){return index>=candidates.size();}
    public static boolean valid(ServerPlayer p,Anchor anchor){
        return anchor!=null&&p.server.getLevel(anchor.level().dimension())==anchor.level()
            &&new VoidGeometry(anchor.level()).clear(p,anchor.position(),false);
    }
}
