/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code client/ClientVoidState.java}、{@code mixin/VoidEntityMixin.java}、{@code phase/VoidMotion.java}
 * {@code phase/VoidPhase.java}、{@code mixin/VoidPlayerMixin.java}、{@code phase/VoidState.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.phase;

import net.minecraft.world.phys.Vec3;

/** Per-player flags: idle hooks are one cheap read, with no terrain queries or inventory scan. */
public interface VoidAccess {
    byte rtaddon$voidMode();
    void rtaddon$voidMode(byte mode);
    boolean rtaddon$voidBound();
    void rtaddon$voidBound(boolean bound);
    int rtaddon$voidDepth();
    void rtaddon$voidDepth(int depth);
    boolean rtaddon$voidBreaking();
    void rtaddon$voidBreaking(boolean allowed);
    Vec3 rtaddon$voidOrigin();
    void rtaddon$voidOrigin(Vec3 origin);
    void rtaddon$voidSpeed(PhaseSpeedSample sample);
    double rtaddon$voidReduction();
    boolean rtaddon$voidWall();
    void rtaddon$voidWall(boolean wall);
    boolean rtaddon$voidRecovery();
    void rtaddon$voidRecovery(boolean needed);
}
