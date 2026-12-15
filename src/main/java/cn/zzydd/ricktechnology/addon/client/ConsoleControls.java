package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.*;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.upgrade.*;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import java.util.List;
import java.util.function.*;

/** Mirrors the six installed stacks. Only UpgradeMenu supplies interactive inventory slots. */
final class ConsoleControls {
    private ListTag lastItems;
    private List<ItemStack> icons=List.of();
    private net.minecraft.world.item.Item lastGun;
    private boolean lethalInstalled;
    private List<ItemStack> icons(ItemStack gun) {
        CompoundTag tag=gun.getTagElement(ModuleStore.KEY);
        ListTag items=tag==null?null:tag.getList("Items",Tag.TAG_COMPOUND);
        if(icons.isEmpty() || lastGun!=gun.getItem() || !java.util.Objects.equals(lastItems,items)){
            lastItems=items==null?null:items.copy();icons=ModuleStore.load(gun);
            lastGun=gun.getItem();
            EnergyCoreRenderer.dashboardCopies(icons,gun);
            lethalInstalled=ModuleStore.lethal(gun);
        }
        return icons;
    }
    static void main(PortalGunScreen parent,PortalConsole frame, Consumer<AbstractWidget> add){
        var menu=parent.getMenu();
        attach(frame,add,menu::gun,menu::value,()->{
            WeaponInput.stop();
            AddonNetwork.send(new AddonNetwork.PanelWeaponToggle(menu.containerId,menu.hand().ordinal()));
            var mc=net.minecraft.client.Minecraft.getInstance();
            if(mc.screen!=parent && menu.value(PanelExtension.WEAPON)==0)mc.setScreen(parent);
        });
    }
    static void attach(PortalConsole frame,Consumer<AbstractWidget> add,Supplier<ItemStack> gun,
                       ToIntFunction<ResourceLocation> value,Runnable toggle){
        var cache=new ConsoleControls();
        frame.dashboard.addLayer(new ModuleGauges(()->value.applyAsInt(PanelExtension.AT_LIMIT)!=0));
        var button=new WeaponToggleButton(frame.dashboard.switchX(),frame.dashboard.switchY(),frame.dashboard.switchWidth(),15,b->toggle.run());
        button.visible=button.active=ModuleStore.lethal(gun.get());
        frame.dashboard.extend(()->{
            // A hidden widget does not render. Observe the synchronized slots from the dashboard
            // so installing the module can make the switch visible in this same open menu.
            var modules=cache.icons(gun.get());
            button.visible=button.active=cache.lethalInstalled;
            button.enabled(value.applyAsInt(PanelExtension.WEAPON)!=0);
            return new PortalDashboard.Extras(value.applyAsInt(PanelExtension.OVERLOAD),
                    value.applyAsInt(PanelExtension.CAPACITY),value.applyAsInt(PanelExtension.HEAT),
                    value.applyAsInt(PanelExtension.PENALTY),modules);
        });
        if(toggle!=null)add.accept(button);
    }
    private ConsoleControls(){}
}
