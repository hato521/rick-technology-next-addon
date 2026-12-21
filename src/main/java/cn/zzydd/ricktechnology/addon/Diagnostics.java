/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 日志出口：本体 api/RickDiagnostics。附属 RickTechnologyAddon 构造时登记来源。
 * 反向引用（改接口/语义时同步核对）：
 * {@code config/AddonConfig.java}、{@code emergency/AftermathEffects.java}
 * {@code upgrade/AncientCityModuleLoot.java}、{@code interaction/BindingInteractions.java}
 * {@code server/BindingStore.java}、{@code mixin/BtcEmergencyMixin.java}
 * {@code client/ClientEmergencyState.java}、{@code client/ClientEvents.java}
 * {@code client/ClientTargetState.java}、{@code emergency/EffectBundle.java}
 * {@code portal/EmergencyFall.java}、{@code emergency/EmergencyHeat.java}
 * {@code portal/EmergencyOpening.java}、{@code server/EmergencyService.java}
 * {@code server/FailureFeedback.java}、{@code portal/HeightCorrection.java}
 * {@code server/HeightFeedback.java}、{@code compat/MaidCompatibility.java}、{@code upgrade/ModuleClock.java}
 * {@code upgrade/ModuleOverload.java}、{@code upgrade/ModuleStore.java}、{@code upgrade/OverloadAnvil.java}
 * {@code upgrade/OverloadBookLoot.java}、{@code logging/PerformanceTracker.java}
 * {@code client/PinButton.java}、{@code portal/PingBlockPolicy.java}、{@code server/PingService.java}
 * {@code compat/PingWheelCompatibility.java}、{@code mixin/PortalEntityMixin.java}
 * {@code portal/PortalHooks.java}、{@code server/PortalLedger.java}
 * {@code portal/NativePortalEvents.java}
 * {@code server/RefundService.java}、{@code RickTechnologyAddon.java}、{@code portal/SafeBlockPolicy.java}
 * {@code server/SelectionService.java}、{@code server/ServerRuntime.java}
 * {@code client/UpgradeControls.java}、{@code upgrade/UpgradeMenu.java}、{@code upgrade/UpgradePortals.java}
 * {@code upgrade/UpgradePower.java}、{@code phase/VoidEvents.java}、{@code phase/VoidPhase.java}
 * {@code client/WeaponVisuals.java}、{@code client/WeaponPresentation.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon;

import cn.zzydd.mcmod.rick_technology.api.RickDiagnostics;
import java.util.concurrent.atomic.AtomicLong;

/** Own addon event names and trace IDs. File I/O, sampling level and recording belong to the base. */
public final class Diagnostics {
    private static final RickDiagnostics LOG = RickDiagnostics.register(RickTechnologyAddon.ID,
            "cn.zzydd.ricktechnology.addon", "rtaddon$", "RickTechnologyAddon", "Rick Technology Addon");
    private static final AtomicLong TRACE = new AtomicLong();

    private Diagnostics() {}

    /** Force source registration at mod construction, even when no detailed event is emitted. */
    static void initialize() {}

    public static boolean isDetailed() { return LOG.isDetailed(); }
    public static long nextTrace() { return TRACE.incrementAndGet(); }
    public static void info(String event, Object... fields) { LOG.info(event, fields); }
    public static void debug(String event, Object... fields) { LOG.debug(event, fields); }
    public static void warn(String event, Object... fields) { LOG.warn(event, fields); }
    public static void warn(String event, Throwable error, Object... fields) { LOG.warn(event, error, fields); }
    public static void error(String event, Throwable error, Object... fields) { LOG.error(event, error, fields); }
    public static void fatal(String event, Throwable error, Object... fields) { LOG.fatal(event, error, fields); }
}
