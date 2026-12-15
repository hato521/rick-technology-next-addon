package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.menu.PortalPanelApi;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAdmin;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.emergency.EmergencyHeat;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** The main panel synchronizes the actual held gun; clients receive the same ordered value slots. */
public final class PanelExtension implements PortalPanelApi.Extension {
    private static ResourceLocation id(String name) { return new ResourceLocation(RickTechnologyAddon.ID, name); }
    public static final ResourceLocation OVERLOAD = id("overload"), CAPACITY = id("overload_capacity"),
        WEAPON = id("weapon_active"), HEAT = id("emergency_heat"), PENALTY = id("penalty_seconds"), AT_LIMIT=id("heat_limit");
    public static void register() { PortalPanelApi.register(id("gun_panel"), new PanelExtension()); }
    public void initialize(PortalGunMenu menu, Player player) {
        bind(menu::addValue,menu::gun,player);
    }
    static void bind(java.util.function.BiConsumer<ResourceLocation,java.util.function.IntSupplier> add,
                     java.util.function.Supplier<net.minecraft.world.item.ItemStack> gun, Player player) {
        add.accept(OVERLOAD, () -> ModuleOverload.active(gun.get()));
        add.accept(CAPACITY, () -> ModuleOverload.capacity(gun.get(), AddonConfig.settings().modules()));
        add.accept(WEAPON, () -> ModuleStore.lethalActive(gun.get()) ? 1 : 0);
        // The three menu values share a server-tick snapshot. Percentage updates don't write
        // the gun: its separate world/hand tint still uses layers and changes only at their boundaries.
        var heat=new java.util.function.Supplier<EmergencyHeat.PanelReading>() {
            int tick=Integer.MIN_VALUE;
            net.minecraft.world.item.ItemStack previous;
            EmergencyHeat.PanelReading reading;
            @Override public EmergencyHeat.PanelReading get(){
                var server=(ServerPlayer)player;
                var current=gun.get();
                int now=server.server.getTickCount();
                if(now!=tick || current!=previous){
                    reading=EmergencyHeat.panelReading(server,current);previous=current;tick=now;
                }
                return reading;
            }
        };
        add.accept(HEAT,()->heat.get().percent()*100);
        add.accept(PENALTY,()->heat.get().lockSeconds());
        add.accept(AT_LIMIT,()->heat.get().atLimit()?1:0);
    }
    public void synchronize(PortalGunMenu menu, ServerPlayer player) {
        CitadelAdmin.session(menu).synchronize(player, menu);
    }
}
