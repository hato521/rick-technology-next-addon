/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code phase/VoidAccess.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code client/ClientEvents.java}、{@code client/ClientVoidState.java}
 * {@code mixin/VoidConnectionMixin.java}、{@code mixin/VoidDamageMixin.java}
 * {@code mixin/VoidEntityMixin.java}、{@code phase/VoidEvents.java}、{@code mixin/VoidLocalPlayerMixin.java}
 * {@code client/VoidOverlay.java}、{@code phase/VoidPhase.java}、{@code mixin/VoidRenderMixin.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.phase;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.damagesource.*;
public final class VoidState {
    public static final byte OFF=0,ACTIVE=1;
    public interface PhasedMob { boolean citadelPhased(); }
    private VoidState(){}
    public static byte mode(Entity e){return e instanceof VoidAccess a?a.rtaddon$voidMode():
        e instanceof PhasedMob mob&&mob.citadelPhased()?ACTIVE:OFF;}
    // WeaponDamage establishes this narrowly scoped exception only after server-side phase/friend checks.
    public static boolean protectedFrom(Entity e,DamageSource source){return active(e)&&!source.is(DamageTypes.GENERIC_KILL)
        &&!cn.zzydd.ricktechnology.addon.weapon.WeaponDamage.allowsVoidDamage(e,source);}
    public static boolean active(Entity e){return mode(e)==ACTIVE;}
    public static boolean mayBreak(Entity e){return !active(e)||e instanceof VoidAccess access&&access.rtaddon$voidBreaking();}
    public static boolean differs(Entity observer,Entity target){return active(observer)!=active(target);}
}
