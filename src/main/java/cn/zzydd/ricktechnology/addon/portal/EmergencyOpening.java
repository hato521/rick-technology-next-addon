/** 【主附属】按持枪者偏好选紧急动画时长，取得真实双端后刷新本体通行判定。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code Diagnostics.java}、{@code core/OpeningTicks.java}
 * {@code portal/PortalAccess.java}、{@code portal/PortalHooks.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code mixin/PortalEntityMixin.java}、{@code portal/PortalHooks.java}
 * {@code portal/NativePortalEvents.java}、{@code server/ServerEvents.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.core.OpeningTicks;
import net.minecraft.nbt.CompoundTag;

/** Reads configuration only after server startup or for an actual emergency opening scope. */
public final class EmergencyOpening {
    public static final String META_KEY="emergencyOpenTicks";
    public static final String SAVE_KEY="rick_technology_addon:emergency_open_ticks";
    public static final String VISUAL_SAVE_KEY="rick_technology_addon:emergency_opening_visual";
    private EmergencyOpening() {}
    /** No guessed readiness and no retries: native creation/registration must already succeed. */
    public static void pairReady(PortalHooks.Scope scope) {
        if(scope==null||!scope.metadata.getBoolean("emergency"))return;
        if(scope.emergencyReadyChecked)return;
        scope.emergencyReadyChecked=true;
        var a=scope.emergencySource;var b=scope.emergencyTarget;
        if(a==null||b==null||a==b||a.isRemoved()||b.isRemoved()||a.phase()==2||b.phase()==2
            ||!a.pairId().equals(b.pairId())||PortalPairService.partner(a)!=b||PortalPairService.partner(b)!=a) {
            Diagnostics.warn("EMERGENCY_EARLY_READY_SKIPPED","trace",scope.trace(),"pair",scope.pair,
                "reason","native_pair_not_live_or_registered","fallback","native_lifecycle");return;
        }
        // Registered endpoints retain their own visual phase. The base decides visible contact and owner rescue.
        // Exactly one immediate native refresh. Future refreshes retain the native cadence.
        PortalPairService.refreshTransmissionState(a);
        Diagnostics.info("EMERGENCY_EARLY_READY","trace",scope.trace(),"pair",scope.pair,
            "transmissionEnabled",a.transmissionEnabled()&&b.transmissionEnabled(),
            "readiness","real_registered_pair","exitChecks","native","animationContinues",true);
    }
    public static void serverStarted() {
        int nativeTicks=ServerConfig.portalOpenTicks(),requested=AddonConfig.settings().emergencyOpenTicks();
        Diagnostics.info("EMERGENCY_ANIMATION_READY","stage","server_started","baseTicks",nativeTicks,
            "configuredTicks",requested,"effectiveTicks",OpeningTicks.effective(nativeTicks,OpeningTicks.select(nativeTicks,requested)),
            "baseConfigWritten",false,"pollingThread",false);
    }
    public static void capture(CompoundTag metadata,net.minecraft.server.level.ServerPlayer player) {
        int requested=cn.zzydd.ricktechnology.addon.network.GearSettings.emergency(player);
        // PortalEntity combines this value with the shooter's captured ordinary opening time.
        metadata.putInt(META_KEY,requested);
        Diagnostics.info("EMERGENCY_ANIMATION_SELECTED","trace",metadata.getLong("trace"),"owner",player.getUUID(),
            "requestedTicks",requested,"clientSync","native_entity_data");
    }
}
