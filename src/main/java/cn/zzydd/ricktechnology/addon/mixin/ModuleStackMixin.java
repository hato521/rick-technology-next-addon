/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code emergency/EmergencyHeat.java}、{@code upgrade/ModuleClock.java}
 * {@code upgrade/ModuleClockAccess.java}、{@code upgrade/ModuleStore.java}
 * {@code phase/VoidPhase.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */

package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.upgrade.ModuleClock;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleClockAccess;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import cn.zzydd.ricktechnology.addon.upgrade.CarriedContainers;
import cn.zzydd.ricktechnology.addon.upgrade.CarriedContainerAccess;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observe the stable stack callback, not Inventory.tick's Forge-replaced invocation site. */
@Mixin(value=ItemStack.class,remap=false)
public abstract class ModuleStackMixin implements ModuleClockAccess,CarriedContainerAccess {
    @Unique private CarriedContainers.Session rtaddon$container;
    @Unique private boolean rtaddon$containerChecked;
    @Unique private cn.zzydd.ricktechnology.addon.inventory.LocalInventories.Token rtaddon$containerToken;
    public CarriedContainers.Session rtaddon$containerSession(){return rtaddon$container;}
    public void rtaddon$containerSession(CarriedContainers.Session value){rtaddon$container=value;}
    public boolean rtaddon$containerChecked(){return rtaddon$containerChecked;}
    public void rtaddon$containerChecked(boolean value){rtaddon$containerChecked=value;}
    public cn.zzydd.ricktechnology.addon.inventory.LocalInventories.Token rtaddon$containerToken(){return rtaddon$containerToken;}
    public void rtaddon$containerToken(cn.zzydd.ricktechnology.addon.inventory.LocalInventories.Token value){rtaddon$containerToken=value;}
    @Unique private ModuleClock.Handle rtaddon$clock;
    // 【迁移】 LEGACY_COLORED_MODULES. Registry remaps cover old worlds, these two boundaries
    // also accept imported inventory stacks and gun slot NBT that never passed a registry lookup.
    @ModifyVariable(method="m_41712_(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/item/ItemStack;",
            at=@At("HEAD"),argsOnly=true,remap=false)
    private static net.minecraft.nbt.CompoundTag rtaddon$legacyModule(net.minecraft.nbt.CompoundTag row){
        return cn.zzydd.ricktechnology.addon.upgrade.LegacyModuleMigration.serialized(row);
    }
    @Inject(method={"<init>(Lnet/minecraft/nbt/CompoundTag;)V","m_41751_(Lnet/minecraft/nbt/CompoundTag;)V"},
            at=@At("RETURN"),remap=false)
    private void rtaddon$legacyInstalledModules(net.minecraft.nbt.CompoundTag tag,CallbackInfo ci){
        cn.zzydd.ricktechnology.addon.upgrade.LegacyModuleMigration.installed((ItemStack)(Object)this);
    }
    public ModuleClock.Handle rtaddon$refillClock(){return rtaddon$clock;}
    public void rtaddon$refillClock(ModuleClock.Handle value){rtaddon$clock=value;}
    @Inject(method="m_41666_(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;IZ)V",at=@At("RETURN"),remap=false)
    private void rtaddon$moduleTick(Level level,Entity entity,int slot,boolean selected,CallbackInfo ci) {
        // Forge IForgeItem.onInventoryTick delegates here after adapting armor/offhand indices.
        // A bag may also call this method: both clocks verify the physically carried root.
        ItemStack stack=(ItemStack)(Object)this;
        if(entity instanceof ServerPlayer carrier)CarriedContainers.observe(carrier,stack,slot);
        // Linked to EmergencyHeat: time-based cooling continues outside inventories; only changed opacity writes NBT.
        if(entity instanceof ServerPlayer heatPlayer)cn.zzydd.ricktechnology.addon.emergency.EmergencyHeat.inventoryTick(heatPlayer,stack,slot);
        if(entity instanceof ServerPlayer player&&stack.hasTag()&&stack.getTag().contains(ModuleStore.KEY))
            ModuleClock.inventoryTick(player,stack,slot);
    }
    // Shift-click and drop can split outside Inventory.removeItem; flush before native NBT copying.
    @Inject(method="m_41620_",at=@At("HEAD"),remap=false)
    private void rtaddon$transfer(int count,CallbackInfoReturnable<ItemStack> ci){ModuleClock.beforeTransfer((ItemStack)(Object)this);}
    @Inject(method="m_41751_",at=@At("RETURN"),remap=false)
    private void rtaddon$contentsChanged(net.minecraft.nbt.CompoundTag tag,CallbackInfo ci) {
        CarriedContainers.changed((ItemStack)(Object)this);
    }
    /** Linked: CarriedCapsSaveMixin. Only a player's capability serialization is in scope;
     * ordinary ItemStack.copy/save and live NBT remain untouched by timer persistence. */
    @Inject(method="m_41739_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$equippedSave(net.minecraft.nbt.CompoundTag tag,
            CallbackInfoReturnable<net.minecraft.nbt.CompoundTag> ci) {
        if(CarriedContainers.savingPlayerCaps())
            ci.setReturnValue(CarriedContainers.saveStack((ItemStack)(Object)this,tag));
    }
}
