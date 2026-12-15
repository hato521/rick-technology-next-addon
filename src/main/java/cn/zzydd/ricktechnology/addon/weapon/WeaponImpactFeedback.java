/** 联动：PortalBullet.impact 在服务端确认爆破落点后调用；WeaponDamage.blast 独立负责伤害。
 * 此处只广播一次实际落点，由 GrenadeExplosionVisuals / ClientWeaponFeedback 分别显示和播放
 * SuperbWarfare M67 声光；不创建 Explosion，也不改动方块、实体或伤害政策。
 */
package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Cosmetic feedback is independent of blast damage and always uses the actual collision point. */
final class WeaponImpactFeedback {
    private WeaponImpactFeedback(){}

    static void blast(ServerLevel world,Vec3 point){
        AddonNetwork.weaponImpact(world,point);
    }
}
