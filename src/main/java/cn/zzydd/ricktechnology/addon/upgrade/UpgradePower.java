/** 【主附属】ModNetworkingMixin/NativePortalEvents 对对应模块枪套用局部付费规则，紧急选枪及 FailureFeedback 共用资源判断。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code Diagnostics.java}、{@code upgrade/ModuleOverload.java}
 * {@code upgrade/ModuleStore.java}、{@code portal/PortalHooks.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code server/EmergencyService.java}、{@code server/FailureFeedback.java}
 * {@code mixin/ModNetworkingMixin.java}、{@code portal/NativePortalEvents.java}
 * {@code portal/NativePortalEvents.java}、{@code server/SelectionService.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService;
import net.minecraft.world.item.ItemStack;

/** Shared, side-effect-free resource policy; only native gates and charging change behavior.
 * Linked: weapon/PortalWeaponService prices its whole native deployment at six open uses (1+5);
 * ModuleOpeningAccount commits the debit selected by the native request and returns its receipt.
 */
public final class UpgradePower {
    private static final ThreadLocal<Integer> COST_POLICY=new ThreadLocal<>();
    private UpgradePower(){}
    /** One native fire/resume call sees one config snapshot, even if the file watcher reloads it.
     * Pending chunks never retain this scope; the native resume callback takes a fresh snapshot.
     */
    public static void withCostPolicy(Runnable action) {
        if(COST_POLICY.get()!=null){action.run();return;}
        COST_POLICY.set(AddonConfig.settings().modules().fuelCost());
        try{action.run();}finally{COST_POLICY.remove();}
    }
    public static cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Scope enterCostPolicy() {
        if(COST_POLICY.get()!=null)return () -> {};
        COST_POLICY.set(AddonConfig.settings().modules().fuelCost());
        return COST_POLICY::remove;
    }
    public static int configuredFluidCost() {
        Integer cost=COST_POLICY.get();return cost!=null?cost:AddonConfig.settings().modules().fuelCost();
    }
    /** Zero means ordinary power; a positive value includes the native one-fluid charge. */
    public static int fuelCost(ItemStack stack) {
        int cost=configuredFluidCost()*openUses(stack);
        return ModuleStore.supported(stack)&&PortalGunData.energy(stack)<requiredEnergy(stack)
            &&ModuleOverload.available(stack)>=cost&&ModuleStore.reagent(stack)?cost:0;
    }
    private static int openUses(ItemStack stack){return PortalWeaponService.mode(stack)?PortalWeaponService.OPEN_USES:1;}
    private static long requiredEnergy(ItemStack stack){
        return stack.getItem() instanceof PortalGunItem gun?(long)gun.tier().defaultOpenEnergyCost()*openUses(stack):Long.MAX_VALUE;
    }
    /** Includes native power and matching-module compensation, but no cooldown/world checks.
     * Feedback must use the same affordability rule as firing without logging or faking energy.
     */
    public static boolean canPayForShot(ItemStack stack) {
        if (!(stack.getItem() instanceof PortalGunItem gun)) return false;
        if (PortalGunData.energy(stack) >= requiredEnergy(stack))
            return ModuleOverload.available(stack) >= openUses(stack);
        return fuelCost(stack) > 0;
    }
    /** Native gates still compare one shot; expose zero when the complete weapon bill is unaffordable. */
    public static int fluidForGate(ItemStack stack,int real){
        int available=ModuleOverload.available(stack,real);
        return available>=openUses(stack)?available:0;
    }
    public static int energyForGate(ItemStack stack,int real) {
        int cost=fuelCost(stack);
        if(cost>0) {
            Diagnostics.info("MODULE_FUEL_POWER_ALLOWED","actualEnergy",real,"fluid",ModuleOverload.available(stack),"fluidCost",cost,"extraUses",cost-1);
            return ((PortalGunItem)stack.getItem()).tier().defaultOpenEnergyCost();
        }
        return PortalWeaponService.mode(stack)&&real<requiredEnergy(stack)?0:real;
    }
    public static boolean chargingWithFluid(ItemStack stack) {
        var scope=PortalHooks.active();return scope!=null&&scope.gun==stack&&scope.fuelCost>0;
    }
    public static int chargingFluidCost(ItemStack stack) {
        var scope=PortalHooks.active();
        if(scope==null||scope.gun!=stack)return 0;
        return scope.fuelCost>0?scope.fuelCost:PortalWeaponService.trap(scope)?PortalWeaponService.OPEN_USES:0;
    }
    /** Reservoir diagnostics must not call a six-use FE-supported weapon bill "fuel powered"
     * or refundable. The actual charge wrapper captured the same refund flag used by its ledger. */
    public static boolean chargingRefundEligible(ItemStack stack){
        var scope=PortalHooks.active();
        return scope==null||scope.gun!=stack?AddonConfig.settings().moduleOverloadRefund()
            :scope.refundOverload&&scope.fuelCost==0&&!PortalWeaponService.trap(scope);
    }
    /** Only adds the five extra debits at the native successful energy setter; no copied transaction. */
    public static int chargingEnergy(ItemStack stack,int requested,PortalGunTier tier){
        var scope=PortalHooks.active();
        return scope!=null&&scope.gun==stack&&PortalWeaponService.trap(scope)
            ?(int)Math.max(0,(long)requested-(PortalWeaponService.OPEN_USES-1L)*tier.defaultOpenEnergyCost()):requested;
    }
}
