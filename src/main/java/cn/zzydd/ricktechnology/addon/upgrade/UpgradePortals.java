/** 【主附属】NativePortalEvents 在本体 Closing 事件接入防夹模块；moduleGun 元数据也供 EmergencyHeat 定位。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code Diagnostics.java}、{@code upgrade/ModuleStore.java}、{@code portal/PortalHooks.java}
 * {@code server/RefundService.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code emergency/EmergencyHeat.java}、{@code emergency/EmergencyPassage.java}、{@code upgrade/ModuleStore.java}
 * {@code portal/NativePortalEvents.java}、{@code portal/PortalHooks.java}、{@code upgrade/UpgradeEvents.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.config.PortalClosingDamageMode;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.extensions.IForgeEntity;
import java.util.*;

/** Weak live-portal index for immediate module propagation and weapon/PortalWeaponService's
 * explicit close/invalidation events. No second trap index, tick scan or chunk/world search.
 */
public final class UpgradePortals {
    public static final String GUN="moduleGun",SAFE="antiCrush";
    private static final Map<MinecraftServer,Map<PortalEntity,UUID>> LIVE=new WeakHashMap<>();
    private UpgradePortals(){}
    public static void register(PortalEntity portal) {
        if(!(portal.level() instanceof ServerLevel level))return;
        var tag=PortalHooks.data(portal);if(!tag.hasUUID(GUN))return;
        LIVE.computeIfAbsent(level.getServer(),ignored->new WeakHashMap<>()).put(portal,tag.getUUID(GUN));
    }
    public static void remove(PortalEntity portal) {
        if(!(portal.level() instanceof ServerLevel level))return;
        var map=LIVE.get(level.getServer());if(map!=null){map.remove(portal);if(map.isEmpty())LIVE.remove(level.getServer());}
    }
    public static void stop(MinecraftServer server){LIVE.remove(server);}
    // Forge posts EntityJoinLevelEvent before insertion. A later listener can still veto it,
    // with no matching leave event. A weak candidate is usable only after real world admission.
    private static boolean live(PortalEntity p) {
        return p!=null && !p.isRemoved() && ((IForgeEntity)(Object)p).isAddedToWorld();
    }
    /** PortalWeaponService reuses this live-only weak index; no second pair/gun registry or world scan. */
    private static List<PortalEntity> matching(MinecraftServer server,java.util.function.Predicate<PortalEntity> test){
        var map=LIVE.get(server);if(map==null)return List.of();
        return new ArrayList<>(map.keySet()).stream().filter(UpgradePortals::live).filter(test).toList();
    }
    public static List<PortalEntity> all(MinecraftServer server){return matching(server,p->true);}
    /** Closing already supplies the two live objects. A missing registration invalidates the claim. */
    public static UUID registeredGun(MinecraftServer server, PortalEntity portal) {
        var entries = LIVE.get(server);
        return entries == null || !live(portal) ? null : entries.get(portal);
    }
    public static List<PortalEntity> owner(MinecraftServer server,UUID owner){return matching(server,p->owner.equals(p.ownerId()));}
    public static List<PortalEntity> gun(MinecraftServer server,UUID gun){
        return matching(server,p->PortalHooks.data(p).hasUUID(GUN)&&gun.equals(PortalHooks.data(p).getUUID(GUN)));
    }
    public static void modulesChanged(MinecraftServer server,UUID gun,boolean safe) {
        var map=LIVE.get(server);if(map==null)return;int changed=0;
        for(var row:map.entrySet())if(live(row.getKey())&&gun.equals(row.getValue())) {
            PortalHooks.data(row.getKey()).putBoolean(SAFE,safe);changed++;
        }
        Diagnostics.info("MODULE_PORTALS_UPDATED","gun",gun,"antiCrush",safe,"endpoints",changed);
    }
    public static boolean protectsFromSeverance(PortalEntity portal, PortalClosingDamageMode nativeMode) {
        if (nativeMode == PortalClosingDamageMode.OFF || !antiCrush(portal)) return false;
        var tag=PortalHooks.data(portal);
        Diagnostics.info("MODULE_CLOSING_PROTECTED","portal",portal.getUUID(),"pair",portal.pairId(),
            "gun",tag.getUUID(GUN),"nativeMode",nativeMode,"effectiveMode","OFF","globalConfigWritten",false);
        return true;
    }
    /** Both clamp and final severance check the original gun's current module with the saved fallback. */
    public static boolean antiCrush(PortalEntity portal) {
        if(!(portal.level() instanceof ServerLevel level))return false;
        var tag=PortalHooks.data(portal);if(!tag.hasUUID(GUN))return false;
        boolean safe=tag.getBoolean(SAFE);var owner=level.getServer().getPlayerList().getPlayer(portal.ownerId());
        if(owner!=null)for(int i=0;i<owner.getInventory().getContainerSize();i++) {
            ItemStack gun=owner.getInventory().getItem(i);
            if(ModuleStore.supported(gun)&&gun.hasTag()&&gun.getTag().hasUUID(RefundService.GUN_ID)
                &&gun.getTag().getUUID(RefundService.GUN_ID).equals(tag.getUUID(GUN))) {
                safe=ModuleStore.antiCrush(gun);break;
            }
        }
        return safe;
    }
}
