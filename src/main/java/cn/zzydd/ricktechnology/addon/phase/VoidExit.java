/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code phase/VoidGeometry.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code phase/VoidPhase.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.phase;

import java.util.ArrayList;
import java.util.Comparator;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Exit-only rays plus retrace samples, ordered by distance. O(depth), never O(depth cubed). */
public final class VoidExit {
    public record Anchor(ServerLevel level,Vec3 position){}
    private static final Vec3[] AXES={new Vec3(1,0,0),new Vec3(-1,0,0),new Vec3(0,1,0),new Vec3(0,-1,0),new Vec3(0,0,1),new Vec3(0,0,-1)};
    private VoidExit() {}

    /** 退相和登录恢复都在本次调用内完成。深度上限 30，六轴最多 180 点，同世界回撤最多另加 124 点。 */
    static boolean relocate(ServerPlayer player, int depth, Anchor lastClear) {
        var level = player.serverLevel();
        var origin = player.position();
        var geometry = new VoidGeometry(level);
        if (geometry.clear(player, origin)) return false;

        var candidates = new ArrayList<Vec3>(6 * depth);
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
        for (Vec3 point : candidates) {
            if (!geometry.clear(player, point)) continue;
            player.teleportTo(level, point.x, point.y, point.z, player.getYRot(), player.getXRot());
            return true;
        }
        return false;
    }
}
