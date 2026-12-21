/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfigFile.java}、{@code config/ConfigWatcher.java}、{@code Diagnostics.java}
 * {@code RickTechnologyAddon.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code upgrade/AncientCityModuleLoot.java}、{@code server/BindingStore.java}
 * {@code client/ClientEmergencyState.java}、{@code emergency/EmergencyEvents.java}
 * {@code portal/EmergencyFall.java}、{@code emergency/EmergencyHeat.java}
 * {@code portal/EmergencyOpening.java}、{@code server/EmergencyService.java}
 * {@code portal/HeightCorrection.java}、{@code server/HeightFeedback.java}、{@code upgrade/ModuleClock.java}
 * {@code upgrade/ModuleOverload.java}、{@code upgrade/ModuleStore.java}、{@code server/PingService.java}
 * {@code upgrade/PanelExtension.java}、{@code portal/PortalHooks.java}
 * {@code portal/NativePortalEvents.java}、{@code server/RefundService.java}
 * {@code RickTechnologyAddon.java}、{@code server/ServerRuntime.java}、{@code upgrade/UpgradePower.java}
 * {@code phase/VoidPhase.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.config;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import java.io.IOException;
import java.nio.file.Path;

/** Local settings with a guarded parser; malformed TOML never enters Forge's loading pipeline. */
public final class AddonConfig {
    private static volatile AddonConfigFile.Settings current=AddonConfigFile.DEFAULTS;
    private static Path file;
    private static ConfigWatcher watcher;
    // Forge loads the base common.toml after parallel constructors. Retain only the latest
    // result until common setup so BOOT, invalid settings and migration reports use its gate.
    private static boolean starting = true;
    private static AddonConfigFile.Result startup;
    private static Exception watcherFailure;
    private AddonConfig() {}

    public static AddonConfigFile.Settings settings() { return current; }
    public static WeaponOptions weapons() { return current.weapons(); }
    /** UniverseRuntime takes one immutable policy for each preparation/settlement operation. */
    public static UniverseOptions universe() { return current.universe(); }
    /** Linked: UniverseTraits freezes generation settings; the client reads visualStrength live. */
    public static MultiverseOptions multiverse() { return current.multiverse(); }
    public static CitadelOptions citadel() { return current.citadel(); }
    public static int maxBindingsPerPlayer() { return current.maxBindingsPerPlayer(); }

    public static synchronized void initialize(Path path) {
        if (file!=null) return;
        file=path.toAbsolutePath();
        reload();
        try { watcher=new ConfigWatcher(file,AddonConfig::reload,error ->
            Diagnostics.warn("CONFIG_WATCH_FAILED",error,"file",file,"fallback","reload_at_next_start")); }
        catch (IOException | RuntimeException error) {
            watcherFailure=error;
        }
    }

    public static synchronized void saveGear(java.util.Map<String,String> changes)throws IOException {
        if(changes.isEmpty())return;
        if(file==null)throw new IOException("configuration not loaded");
        AdministratorOptions.apply(file,changes);
        reload();
    }

    private static synchronized void reload() {
        AddonConfigFile.Result result=AddonConfigFile.read(file);
        int previousOpacity=current.voidPhase().opacityPercent();
        int previousRate=current.modules().fuelCost();
        current=result.settings(); // One immutable snapshot: readers never see partially loaded settings.
        if(previousOpacity!=current.voidPhase().opacityPercent())cn.zzydd.ricktechnology.addon.phase.PhasePolicy.broadcast();
        if(previousRate!=current.modules().fuelCost())cn.zzydd.ricktechnology.addon.network.UniverseNetwork.openingRateChanged();
        if (starting) startup=result;
        else report(result);
    }

    public static synchronized void reportStartup() {
        starting=false;
        if (startup!=null) report(startup);
        startup=null;
        if (watcherFailure!=null) {
            Diagnostics.warn("CONFIG_WATCH_UNAVAILABLE",watcherFailure,"file",file,"fallback","reload_at_next_start");
            watcherFailure=null;
        }
    }

    private static void report(AddonConfigFile.Result result) {
        if (!Diagnostics.isDetailed()) return;
        Diagnostics.info("CONFIG_LOADED","file",file,"moreDebugInfo",current.moreDebugInfo(),
            "maxBindingsPerPlayer",current.maxBindingsPerPlayer(),"ySearchEnabled",current.ySearchEnabled(),"ySearchMaxAttempts",current.ySearchMaxAttempts(),
            "ySearchMaxDistance",current.ySearchMaxDistance(),"ySearchMaxTicks",current.ySearchMaxTicks(),"ySafeBlocks",current.ySafeBlocks(),
            "emergencyChunkLoading",current.emergencyChunkLoading(),"emergencyOpenTicks",current.emergencyOpenTicks(),
            "emergencyFallMinHeight",current.emergencyFallMinHeight(),
            "emergencyAftermath",current.emergencyAftermath(),
            "moduleOverloadRefund",current.moduleOverloadRefund(),"voidPhase",current.voidPhase(),
            "weapons",current.weapons(),
            "parallelUniverse",current.universe(),
            "multiverse",current.multiverse(),
            "citadel",current.citadel(),
            "moduleFuelExtraUses",current.modules().fuelExtraUses(),"moduleFuelTotalCost",current.modules().fuelCost(),
            "moduleOverloadCapacity",current.modules().overloadCapacity(),"moduleOverloadCapacityPerLevel",current.modules().overloadCapacityPerLevel(),
            "moduleRefillToast",current.modules().refillToast(),"moduleRefillMinIntervalMinutes",current.modules().refillMinIntervalMinutes(),
            "moduleRefillMaxIntervalMinutes",current.modules().refillMaxIntervalMinutes(),"moduleRefillCurve","square","moduleRefillMin",current.modules().refillMin(),
            "moduleRefillMax",current.modules().refillMax(),"antiCrushAncientCityChance",current.modules().ancientCityChancePercent(),
            "pingTeleportSeconds",current.pingTeleportSeconds(),
            "pingBlockedBlocks",current.pingBlockedBlocks(),"pingLavaAlwaysBlocked",true,
            "pingAirAlwaysAllowed","minecraft:air minecraft:cave_air",
            "pingVoidAirBlocked",current.pingBlockedBlocks().contains("minecraft:void_air"));
        if (!result.invalidKeys().isEmpty()) Diagnostics.warn("CONFIG_DEFAULTED",
            "keys",result.invalidKeys(),"reason","invalid_type_range_or_combination",
            "yAttemptsMaxExcess",AddonConfigFile.MAX_HEIGHT_ATTEMPT_EXCESS);
        if (result.failure()!=null) Diagnostics.warn("CONFIG_READ_FAILED",result.failure(),
            "file",file,"fallback","all_defaults","originalFilePreserved",true);
        if(result.rewriteIssue()!=null)Diagnostics.warn("CONFIG_REWRITE_SKIPPED","file",file,"reason",result.rewriteIssue(),"runtimeSnapshotApplied",true);
        RickTechnologyAddon.describeEnvironmentAndHooks();
    }
}
