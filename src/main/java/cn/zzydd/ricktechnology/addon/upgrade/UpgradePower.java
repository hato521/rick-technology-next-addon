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
    /** ModuleOpeningAccount and the universe tooltip share this choice. No partial FE payment.
     * A zero replacement rate means this gun has no matching module, not a free opening. */
    public record OpeningPrice(long energy, long fluid, boolean compensated) {
        public boolean coveredBy(long charge, long available) {
            return charge >= energy && available >= fluid;
        }
    }
    public static OpeningPrice quote(int uses, int perPortalFE, long charge, int replacementRate) {
        long energy=(long)uses*perPortalFE;
        if (charge<energy && replacementRate>0) return new OpeningPrice(0,(long)uses*replacementRate,true);
        return new OpeningPrice(energy,uses,false);
    }
    private static OpeningPrice quote(ItemStack stack, PortalGunItem gun, int uses, int charge) {
        int perPortalFE=gun.tier().defaultOpenEnergyCost();
        int rate=charge<(long)uses*perPortalFE && ModuleStore.supported(stack) && ModuleStore.reagent(stack)
                ? configuredFluidCost() : 0;
        return quote(uses,perPortalFE,charge,rate);
    }
    /** Zero means ordinary power; a positive value includes the native one-fluid charge. */
    public static int fuelCost(ItemStack stack) {
        if (!(stack.getItem() instanceof PortalGunItem gun)) return 0;
        int energy=PortalGunData.energy(stack);
        var price=quote(stack,gun,openUses(stack),energy);
        return price.compensated() && price.coveredBy(energy,ModuleOverload.available(stack)) ? (int)price.fluid() : 0;
    }
    private static int openUses(ItemStack stack){
        var scope=PortalHooks.active();
        if (scope!=null && scope.gun==stack && scope.openingUses>1) return scope.openingUses;
        return PortalWeaponService.mode(stack)?PortalWeaponService.OPEN_USES:1;
    }
    private static long requiredEnergy(ItemStack stack){
        return stack.getItem() instanceof PortalGunItem gun?(long)gun.tier().defaultOpenEnergyCost()*openUses(stack):Long.MAX_VALUE;
    }
    /** Includes native power and matching-module compensation, but no cooldown/world checks.
     * Feedback must use the same affordability rule as firing without logging or faking energy.
     */
    public static boolean canPayForShot(ItemStack stack) {
        return canPayForShot(stack,openUses(stack));
    }
    /** UniverseTravel 先核整笔，缺电代偿不与部分 FE 拼单。紧急排序只看底价。 */
    public static boolean canPayForShot(ItemStack stack, int uses) {
        if (!(stack.getItem() instanceof PortalGunItem gun) || uses<1) return false;
        int energy=PortalGunData.energy(stack);
        return quote(stack,gun,uses,energy).coveredBy(energy,ModuleOverload.available(stack));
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
        return openUses(stack)>1&&real<requiredEnergy(stack)?0:real;
    }
    public static boolean chargingWithFluid(ItemStack stack) {
        var scope=PortalHooks.active();return scope!=null&&scope.gun==stack&&scope.fuelCost>0;
    }
    public static int chargingFluidCost(ItemStack stack) {
        var scope=PortalHooks.active();
        if(scope==null||scope.gun!=stack)return 0;
        if (scope.fuelCost>0) return scope.fuelCost;
        return PortalWeaponService.trap(scope)?PortalWeaponService.OPEN_USES:scope.openingUses;
    }
    /** Reservoir diagnostics must not call a six-use FE-supported weapon bill "fuel powered"
     * or refundable. The actual charge wrapper captured the same refund flag used by its ledger. */
    public static boolean chargingRefundEligible(ItemStack stack){
        var scope=PortalHooks.active();
        return scope==null||scope.gun!=stack?AddonConfig.settings().moduleOverloadRefund()
            :scope.refundOverload&&scope.fuelCost==0&&!PortalWeaponService.trap(scope);
    }
    /** 只在本体成对提交时扣整笔，倍率先扩到 long。 */
    public static int chargingEnergy(ItemStack stack,int requested,PortalGunTier tier){
        var scope=PortalHooks.active();
        if (scope==null || scope.gun!=stack) return requested;
        int uses=PortalWeaponService.trap(scope)?PortalWeaponService.OPEN_USES:scope.openingUses;
        return Math.toIntExact((long)requested-(uses-1L)*tier.defaultOpenEnergyCost());
    }
}
