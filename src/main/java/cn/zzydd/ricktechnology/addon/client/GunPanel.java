package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi;
import cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.parallel.UniverseTravel;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import java.util.List;
import java.util.Locale;

/** 【本体】通过 RickTechnologyClientApi 注册主附属导航、瑞城维度、状态与管理入口。 */
final class GunPanel implements RickTechnologyClientApi.PanelDimensions {
    static void install() {
        RickTechnologyClientApi.registerPanelDimensions(new GunPanel());
        RickTechnologyClientApi.registerPortalGunScreenExtension(GunPanel::attach);
    }
    @Override public List<ResourceLocation> additional(PortalGunScreen screen) {
        return screen.portalGunTier().crossDimensional() ? List.of(CitadelAccess.ID) : List.of();
    }
    @Override public boolean list(ResourceLocation id) {
        return !UniverseTravel.isParallel(id) && !UniverseTravel.isDiscovery(id);
    }
    @Override public boolean confirm(ResourceLocation id) {
        return (!CitadelAccess.isCitadel(id) || ClientCitadel.open()) && UniverseNames.selectable(id);
    }
    @Override public Component label(ResourceLocation id) {
        if (CitadelAccess.isCitadel(id)) return Component.translatable("dimension.rick_technology_addon.citadel");
        if (UniverseTravel.isDiscovery(id)) return Component.translatable("gui.rick_technology_addon.universe."
                + (id.getPath().startsWith("discover/different/") ? "different" : "same"));
        String name = UniverseNames.label(id);
        return name == null ? null : Component.literal(name);
    }
    private static void attach(PortalGunScreen screen) {
        if (!screen.portalGunTier().crossDimensional()) return;
        var menu = screen.getMenu();
        UpgradeControls.attach(screen);
        screen.addTargetAction(Component.translatable("gui.rick_technology_addon.open"), () -> {
            if (screen.captureDraft()) Minecraft.getInstance().setScreen(new TargetScreen(screen, screen.hand()));
        });
        if (ModuleStore.interdimensionalAnchor(menu.gun())) {
            screen.addNavigation(100,Component.translatable("gui.rick_technology_addon.universe.title"),ConsoleIcons.UNIVERSES, () -> {
                if (screen.captureDraft()) Minecraft.getInstance().setScreen(new UniverseScreen(screen));
            });
        }
        screen.addSidebarControls((frame,add)->ConsoleControls.main(screen,frame,add));
        screen.addStatus(() -> {
            var status = ClientCitadel.status(menu);
            if (status == null || status.state().equalsIgnoreCase("OPEN")) return null;
            return new PortalGunScreen.PanelStatus(Component.translatable("gui.rick_technology_addon.citadel.status",
                    Component.translatable("gui.rick_technology_addon.citadel.phase." + status.state().toLowerCase(Locale.ROOT)), status.percent()),
                    status.percent() / 100f, 0xFF55C5D3);
        });
    }
}
