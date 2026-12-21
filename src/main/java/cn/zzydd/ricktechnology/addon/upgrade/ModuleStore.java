/** 与本体联动：识别黄绿枪并存储附属模块NBT；通过 UpgradePortals/ModuleOverload 通知装卸，不改变本体枪类型。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code Diagnostics.java}、{@code upgrade/ModuleClock.java}
 * {@code upgrade/ModuleOverload.java}、{@code upgrade/OverloadEnchantment.java}
 * {@code server/RefundService.java}、{@code upgrade/UpgradeKind.java}、{@code upgrade/UpgradePortals.java}
 * {@code phase/VoidPhase.java}、{@code weapon/PortalWeaponService.java}（模式/模块失效时无伤收尾原陷阱）
 * 反向引用（改接口/语义时同步核对）：
 * {@code client/ClientEvents.java}、{@code server/EmergencyService.java}、{@code upgrade/ModuleClock.java}
 * {@code upgrade/ModuleOverload.java}、{@code mixin/ModuleStackMixin.java}、{@code portal/PortalHooks.java}
 * {@code RickTechnologyAddon.java}、{@code upgrade/UpgradeMenu.java}、{@code upgrade/UpgradePortals.java}
 * {@code upgrade/UpgradePower.java}、{@code client/UpgradeScreen.java}、{@code phase/VoidEvents.java}
 * {@code phase/VoidGunSelection.java}、{@code phase/VoidPhase.java}
 * {@code parallel/UniverseTravel.java}：跨维锚定模块只授予本枪的平行宇宙寻址能力，不影响保留与删除。
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.ItemStack;

/** Sole owner of per-STACK module NBT. No player-wide module inventory or retained ItemStacks. */
public final class ModuleStore {
    public static final String KEY="rick_technology_addon:upgrades";
    private static final String WEAPON_DISABLED="weaponDisabled";
    public static final int SLOT_COUNT=6; // The single capacity definition; menu and geometry derive from it.
    private ModuleStore(){}
    public static boolean supported(ItemStack stack){return stack.getItem() instanceof PortalGunItem gun&&gun.tier()!=PortalGunTier.PROTOTYPE;}
    public static CompoundTag data(ItemStack stack) {
        return stack.hasTag()?stack.getTag().getCompound(KEY):new CompoundTag();
    }
    static CompoundTag writable(ItemStack stack){return stack.getOrCreateTagElement(KEY);}
    public static int flags(ItemStack stack) {
        if(!supported(stack)||!stack.hasTag()||!stack.getTag().contains(KEY,Tag.TAG_COMPOUND))return 0;
        var gun=(PortalGunItem)stack.getItem();ListTag list=data(stack).getList("Items",Tag.TAG_COMPOUND);
        int flags=0,occupied=0;
        for(int i=0;i<Math.min(list.size(),SLOT_COUNT);i++) {
            CompoundTag row=list.getCompound(i);int slot=row.getByte("Slot")&255;
            if(slot>=SLOT_COUNT||(occupied&(1<<slot))!=0)continue;
            occupied|=1<<slot;UpgradeKind kind=UpgradeKind.byId(row.getString("id"));
            if(kind!=null&&row.getByte("Count")>0&&kind.fits(gun.tier()))flags|=kind.flag;
        }
        return flags;
    }
    public static boolean dice(ItemStack stack) {
        int installed = flags(stack);
        return (installed & (UpgradeKind.DICE.flag | 3)) == UpgradeKind.DICE.flag;
    }
    public static boolean reagent(ItemStack stack){return (flags(stack)&3)!=0;}
    /** One matching endless module per physical upgrade slot; item Count never multiplies speed. */
    public static int reagentCount(ItemStack stack) {
        if(!supported(stack)||!stack.hasTag())return 0;
        var tier=((PortalGunItem)stack.getItem()).tier();
        var rows=data(stack).getList("Items",Tag.TAG_COMPOUND);int occupied=0,count=0;
        for(int i=0;i<Math.min(rows.size(),SLOT_COUNT);i++) {
            var row=rows.getCompound(i);int slot=row.getByte("Slot")&255;
            if(slot>=SLOT_COUNT||(occupied&(1<<slot))!=0)continue;
            occupied|=1<<slot;var kind=UpgradeKind.byId(row.getString("id"));
            if(kind!=null&&kind.reagent()&&row.getByte("Count")>0&&kind.fits(tier))count++;
        }
        return count;
    }
    /** Match serialized slot/color/count rules from flags; the gun's own enchantments never count.
     * OverloadEnchantment defines the module tag, ModuleOverload consumes this authorization.
     */
    public static int overloadLevel(ItemStack stack) {
        if(!supported(stack)||!stack.hasTag())return 0;
        var tier=((PortalGunItem)stack.getItem()).tier();
        var rows=data(stack).getList("Items",Tag.TAG_COMPOUND);int occupied=0,level=0;
        for(int i=0;i<Math.min(rows.size(),SLOT_COUNT);i++) {
            var row=rows.getCompound(i);int slot=row.getByte("Slot")&255;
            if(slot>=SLOT_COUNT||(occupied&(1<<slot))!=0)continue;
            occupied|=1<<slot;var kind=UpgradeKind.byId(row.getString("id"));
            if(kind!=null&&kind.reagent()
                    &&row.getByte("Count")>0&&kind.fits(tier))
                level=Math.max(level,OverloadEnchantment.level(row.getCompound("tag")));
        }
        return level; // Stacking speeds the existing clock; overload capacity is never additive.
    }
    public static boolean voidPhase(ItemStack stack){return (flags(stack)&UpgradeKind.VOID.flag)!=0;}
    public static boolean antiCrush(ItemStack stack){return (flags(stack)&UpgradeKind.ANTI_CRUSH.flag)!=0;}
    /** One universal module; UniverseTravel retains the gun-tier and route policies. */
    public static boolean interdimensionalAnchor(ItemStack stack){return (flags(stack)&UpgradeKind.INTERDIMENSIONAL_ANCHOR.flag)!=0;}
    /** Physical installation: UpgradeMenu and WeaponService.cycle retain this when switched off.
     * WeaponInput/WeaponPresentation/WeaponPanelLocks and combat gates use lethalActive instead. */
    public static boolean lethal(ItemStack stack){return (flags(stack)&UpgradeKind.LETHAL.flag)!=0;}
    /** A legacy installed module with no stored preference stays enabled. */
    public static boolean lethalActive(ItemStack stack){return lethal(stack)&&!data(stack).getBoolean(WEAPON_DISABLED);}
    /** WeaponService validates the owning menu and stops the active session before this write.
     * Only this preference changes: installed items, remembered mode and cooldown tags survive. */
    public static void setLethalEnabled(ItemStack stack,boolean enabled){
        if(!lethal(stack))throw new IllegalArgumentException("Lethal module is not installed");
        writable(stack).putBoolean(WEAPON_DISABLED,!enabled);
    }
    /** Global list/binding gestures choose the supported main-hand gun before the offhand gun. */
    public static boolean targetingLocked(ItemStack main,ItemStack off){return supported(main)?lethalActive(main):lethalActive(off);}
    /** Mode belongs to the gun, surviving module removal and save/reload; absent means single. */
    public static int weaponMode(ItemStack stack){
        var tag=data(stack);
        long token=tag.getLong("aprilWindow");
        if(token!=0L && token==cn.zzydd.ricktechnology.addon.holiday.Holidays.aprilToken())
            return cn.zzydd.ricktechnology.addon.weapon.WeaponMode.MORTY.id();
        int saved=tag.getInt("weaponMode");
        return saved>=0 && saved<cn.zzydd.ricktechnology.addon.weapon.WeaponMode.MORTY.id()?saved:0;
    }
    public static void setWeaponMode(ItemStack stack,int mode){
        if(!supported(stack)||!cn.zzydd.ricktechnology.addon.weapon.WeaponMode.valid(mode))throw new IllegalArgumentException("Invalid weapon mode");
        // The four permanent IDs remain unchanged. The optional overlay can expire with no inventory pass.
        if(mode==cn.zzydd.ricktechnology.addon.weapon.WeaponMode.MORTY.id()){
            long token=cn.zzydd.ricktechnology.addon.holiday.Holidays.aprilToken();
            if(token!=0L)writable(stack).putLong("aprilWindow",token);
            return;
        }
        var tag=writable(stack);
        tag.remove("aprilWindow");
        tag.putInt("weaponMode",mode);
    }
    /** 绿升黄要保住槽内实物。重复的无尽和已关闭的杀伤都占槽，空枪遗留的设置不占槽。 */
    static int occupiedSlots(ItemStack gun) {
        if(!gun.hasTag())return 0;
        var rows=data(gun).getList("Items",Tag.TAG_COMPOUND);
        int mask=0;
        for(int i=0;i<Math.min(rows.size(),SLOT_COUNT);i++) {
            var row=rows.getCompound(i);
            int slot=row.getByte("Slot")&255;
            if(slot<SLOT_COUNT && row.getByte("Count")>0 && !row.getString("id").isEmpty())mask|=1<<slot;
        }
        return Integer.bitCount(mask);
    }
    public static NonNullList<ItemStack> load(ItemStack stack) {
        NonNullList<ItemStack> contents=NonNullList.withSize(SLOT_COUNT,ItemStack.EMPTY);
        ListTag rows=data(stack).getList("Items",Tag.TAG_COMPOUND);
        for(int i=0;i<Math.min(rows.size(),SLOT_COUNT);i++) {
            CompoundTag row=rows.getCompound(i);int slot=row.getByte("Slot")&255;
            if(slot<SLOT_COUNT&&contents.get(slot).isEmpty())contents.set(slot,ItemStack.of(row));
        }
        return contents;
    }
    public static void save(ServerPlayer owner,ItemStack gun,NonNullList<ItemStack> items) {
        int before=flags(gun),beforeLevel=overloadLevel(gun),beforeCount=reagentCount(gun);
        writeContents(gun,items);
        int after=flags(gun),afterLevel=overloadLevel(gun),afterCount=reagentCount(gun);
        cn.zzydd.ricktechnology.addon.phase.VoidPhase.modulesChanged(owner,gun);
        cn.zzydd.ricktechnology.addon.weapon.WeaponService.modulesChanged(gun);
        // Linked: PortalWeaponService revokes existing traps immediately after module removal.
        cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService.modulesChanged(owner,gun);
        if(before!=after||beforeLevel!=afterLevel||beforeCount!=afterCount) {
            if((before&4)!=(after&4))UpgradePortals.modulesChanged(owner.server,RefundService.identify(gun),(after&4)!=0);
            Diagnostics.info("MODULE_CHANGED","owner",owner.getUUID(),"gun",RefundService.identify(gun),
                "beforeFlags",before,"afterFlags",after,"beforeReagentCount",beforeCount,"reagentCount",afterCount,"refillSpeed",afterCount,"overloadLevel",afterLevel,
                "overloadCapacity",ModuleOverload.capacity(gun,AddonConfig.settings().modules()),
                "overloadStored",ModuleOverload.stored(gun),"refillActive",(after&3)!=0,"antiCrush",(after&4)!=0,
                "anchorInstalled",(after&UpgradeKind.INTERDIMENSIONAL_ANCHOR.flag)!=0,"lethalActive",lethalActive(gun));
        }
        owner.getInventory().setChanged();
        if(owner.containerMenu instanceof UpgradeMenu menu&&menu.gun()==gun)menu.syncGun(owner);
    }
    /** Storage and clock changes are atomic on the server thread; external notifications stay in save. */
    static void writeContents(ItemStack gun,NonNullList<ItemStack> items) {
        if(items.size()!=SLOT_COUNT)throw new IllegalArgumentException("Unexpected module capacity");
        int before=flags(gun),beforeLevel=overloadLevel(gun),beforeCount=reagentCount(gun);
        CompoundTag data=writable(gun);
        ContainerHelper.saveAllItems(data,items,true);
        int after=flags(gun);
        boolean wasInstalled=(before&UpgradeKind.LETHAL.flag)!=0,installed=(after&UpgradeKind.LETHAL.flag)!=0;
        // Record ON when removing an enabled legacy module. A gun with no saved state starts OFF.
        if(wasInstalled!=installed&&!data.contains(WEAPON_DISABLED,Tag.TAG_BYTE)) {
            data.putBoolean(WEAPON_DISABLED,!wasInstalled);
        }
        data.putBoolean("voidInstalled",(after&UpgradeKind.VOID.flag)!=0);
        if((before&3)!=(after&3)) {
            ModuleClock.reset(gun,(after&3)!=0);
        } else if(beforeCount!=reagentCount(gun))ModuleClock.modulesChanged(gun);
        // See ModuleOverload.active/refill: losing the enchantment must clear both NBT and the
        // active base billing account. Old unenchanted stock cannot revive when an enchanted module is installed.
        if((before&3)!=(after&3)||beforeLevel==0||overloadLevel(gun)==0)ModuleOverload.clear(gun);
    }
}
