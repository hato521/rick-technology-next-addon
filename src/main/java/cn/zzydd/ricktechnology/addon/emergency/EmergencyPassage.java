/** 联动维护：EmergencyHeat 在真实 TELEPORTED 后调用本类；PortalHooks 将元数据独立保存到两端实体。
 * UpgradePortals.GUN 是既有开门枪身份，本类只认领该门对的首次本人穿越，不更改退款收据或枪冷却。
 */
package cn.zzydd.ricktechnology.addon.emergency;

import cn.zzydd.ricktechnology.addon.upgrade.UpgradePortals;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import java.util.UUID;

/** One durable receipt in each real endpoint; no map, retained entity, tick, or close cleanup. */
public final class EmergencyPassage {
    static final String USED="emergencyHeatUsed";
    public enum Result { INELIGIBLE, INVALID_PAIR, FIRST, REPEATED, REPAIRED }
    private EmergencyPassage() {}

    /** Must run on the server thread, after successful traversal, before applying heat/effects. */
    public static Result claim(UUID actor,UUID owner,boolean enabled,CompoundTag source,CompoundTag target) {
        if(!enabled||!actor.equals(owner)||!supported(source))return Result.INELIGIBLE;
        if(target==null||source==target||!supported(target)||!source.getUUID(UpgradePortals.GUN).equals(target.getUUID(UpgradePortals.GUN)))
            return Result.INVALID_PAIR;
        int left=receipt(source),right=receipt(target);
        if(left==1&&right==1)return Result.REPEATED;
        // Missing is valid for freshly opened and pre-beta1 portals. A used/invalid endpoint
        // wins over its peer, so partial saves cannot turn a prior use into another penalty.
        source.putBoolean(USED,true);target.putBoolean(USED,true);
        return left==0&&right==0?Result.FIRST:Result.REPAIRED;
    }
    /** Each diagnostic category is emitted at most once for this pair, including after reload. */
    static boolean reportOnce(CompoundTag source,CompoundTag target,String key) {
        if(source.getBoolean(key)||(target!=null&&target.getBoolean(key)))return false;
        source.putBoolean(key,true);if(target!=null)target.putBoolean(key,true);return true;
    }
    private static int receipt(CompoundTag data) {
        if(!data.contains(USED))return 0;
        if(!data.contains(USED,Tag.TAG_BYTE))return 2;
        byte value=data.getByte(USED);return value==0?0:value==1?1:2;
    }
    private static boolean supported(CompoundTag data) {
        return data.getBoolean("emergency")&&data.getBoolean("heatSupported")&&data.hasUUID(UpgradePortals.GUN);
    }
}
