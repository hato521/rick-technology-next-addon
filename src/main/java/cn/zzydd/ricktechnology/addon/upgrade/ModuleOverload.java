/** 【主附属】为指定模块枪组合原生液量与附属超载余额，收费/退款/相位共用同一资源边界。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code Diagnostics.java}、{@code config/ModuleOptions.java}
 * {@code upgrade/ModuleStore.java}、{@code upgrade/OverloadEnchantment.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code server/EmergencyService.java}、{@code mixin/ModNetworkingMixin.java}
 * {@code upgrade/ModuleClock.java}、{@code upgrade/ModuleStore.java}、{@code client/OverloadOverlay.java}
 * {@code upgrade/PanelExtension.java}、{@code client/GunPanel.java}
 * {@code portal/PortalHooks.java}、{@code portal/NativePortalEvents.java}
 * {@code portal/NativePortalEvents.java}、{@code server/RefundService.java}
 * {@code upgrade/UpgradePower.java}、{@code phase/VoidGunSelection.java}
 * {@code phase/VoidPhase.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.ModuleOptions;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidAccounts;
import net.minecraft.world.item.ItemStack;

/** Extra fluid belongs to this gun's addon compound, never the base fluid capacity/config.
 * Only an enchanted matching reagent module can create/use it. ModuleStore.writeContents clears
 * stock on module/enchantment removal, including the shared PortalFluidBilling account.
 * PanelExtension synchronizes active/capacity as named menu values; their slots
 * must stay in step with AddonNetwork.PROTOCOL when changing the menu transport.
 */
public final class ModuleOverload {
    static final String STOCK="overloadFluid";
    public static final int MAX_CAPACITY=10000+OverloadEnchantment.MAX_LEVEL*ModuleOptions.MAX_OVERLOAD_PER_LEVEL;
    public record Refill(int base,int overload){public int added(){return base+overload;}}
    private ModuleOverload(){}
    /** Module eligibility and the reserve tag belong to the addon. The base owns live
     * balances, fractional credit and debit order while a consumer is using this gun. */
    private static final PortalFluidBilling.Reserve RESERVE = new PortalFluidBilling.Reserve() {
        @Override public boolean supports(ItemStack stack) { return ModuleStore.supported(stack); }
        @Override public int read(ItemStack stack) {
            return Math.max(0, Math.min(MAX_CAPACITY, ModuleStore.data(stack).getInt(STOCK)));
        }
        @Override public int usable(ItemStack stack, int stored) {
            return ModuleStore.overloadLevel(stack) > 0 ? stored : 0;
        }
        @Override public void write(ItemStack stack, int amount) {
            if (amount > 0) ModuleStore.writable(stack).putInt(STOCK, amount);
            else if (stack.getTagElement(ModuleStore.KEY) != null) stack.getTagElement(ModuleStore.KEY).remove(STOCK);
        }
    };

    public static void registerBilling() {
        PortalFluidBilling.registerReserve(RESERVE);
        PortalFluidBilling.registerSnapshotContributor(DiceLaser::forSave);
        PortalFluidAccounts.onChanged(ModuleClock::fluidChanged);
    }

    public static int stored(ItemStack gun) {
        return PortalFluidBilling.storedReserve(gun, RESERVE.read(gun));
    }

    public static int active(ItemStack gun) {
        return RESERVE.usable(gun, stored(gun));
    }
    public static int capacity(ItemStack gun,ModuleOptions options){
        int level=ModuleStore.overloadLevel(gun);
        return level==0?0:options.overloadCapacity()+level*options.overloadCapacityPerLevel();
    }
    public static int available(ItemStack gun){return available(gun,PortalGunData.fluid(gun));}
    public static int available(ItemStack gun,int base){return (int)Math.min(Integer.MAX_VALUE,(long)Math.max(0,base)+active(gun));}
    private static void store(ItemStack gun,int amount) {
        amount=Math.max(0,Math.min(MAX_CAPACITY,amount));
        if(stored(gun)==amount)return;
        if (!PortalFluidBilling.setReserveIfActive(gun, amount)) RESERVE.write(gun, amount);
    }
    static void clear(ItemStack gun) {
        int discarded=stored(gun);
        PortalFluidBilling.setReserveIfActive(gun, 0);
        RESERVE.write(gun, 0);
        if(discarded>0)Diagnostics.info("MODULE_OVERLOAD_CLEARED","discarded",discarded,"reason","module_or_enchantment_changed");
    }
    /** Used only at the scheduled module refill event. Ordinary bottles/refunds never call this. */
    public static Refill refill(ItemStack gun,int drawn,ModuleOptions options) {
        if(drawn<=0||!ModuleStore.reagent(gun))return new Refill(0,0);
        var tier=((PortalGunItem)gun.getItem()).tier();int before=PortalGunData.fluid(gun);
        int base=(int)Math.min(drawn,Math.max(0L,(long)tier.defaultFuelCapacity()-before));
        if(base>0)PortalGunData.setFluid(gun,before+base,tier);
        int old=stored(gun),extra=Math.min(drawn-base,Math.max(0,capacity(gun,options)-old));
        if(extra>0)store(gun,old+extra);
        return new Refill(base,extra);
    }
    /** Restore only actual overload debits recorded by an eligible empty portal, never normal fluid. */
    public static int refund(ItemStack gun,long owed,ModuleOptions options) {
        if(owed<=0)return 0;
        int before=stored(gun);
        int added=(int)Math.min(owed,Math.max(0,capacity(gun,options)-before));
        if(added>0)store(gun,before+added);
        return added;
    }

    /** Display the usable total as a base bar plus only the part above the native capacity. */
    public static int displayExtra(int base,int extra,int nativeCapacity) {
        int stock=Math.max(0,extra);
        return (int)Math.min(stock,Math.max(0,(long)Math.max(0,base)+stock-Math.max(0,nativeCapacity)));
    }
    public static int displayBase(int base,int extra,int nativeCapacity) {
        int original=Math.max(0,base);
        // A native config change may leave its own reservoir over capacity. Do not hide or relabel that fluid.
        return (int)Math.max(original,Math.min(Math.max(0,nativeCapacity),(long)original+Math.max(0,extra)));
    }
    public static int barPixels(int extra,int capacity,int width) {
        if(extra<=0||capacity<=0||width<=0)return 0;
        return (int)(((long)width*Math.min(extra,capacity)+capacity-1)/capacity);
    }
}
