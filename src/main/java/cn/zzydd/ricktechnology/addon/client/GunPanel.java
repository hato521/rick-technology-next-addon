package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi;
import cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.parallel.NativeReturnPoints;
import cn.zzydd.ricktechnology.addon.parallel.UniverseTravel;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Tooltip;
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
        var journey = UniverseHud.current();
        if (journey != null) NativeReturnPoints.Origin.read(journey.traits().getCompound("ReturnOrigin"))
                .ifPresent(origin -> addReturn(screen, origin));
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

    private static void addReturn(PortalGunScreen screen, NativeReturnPoints.Origin origin) {
        // Saving still follows the live preference in the base panel. Both modes show just the address.
        var hint = Tooltip.create(returnHint(origin));
        screen.addLocationAction(Component.translatable("gui.rt.return"), origin.dimension(), origin.pos(), hint, hint);
    }

    // Keep every signed number intact even at minimum GUI scale. Vanilla wraps at
    // 170 pixels, so break at axis boundaries before it can split a minus sign.
    static Component returnHint(NativeReturnPoints.Origin origin) {
        var id = origin.dimension();
        var pos = origin.pos();
        Component source = NativeReturnPoints.nativeDimension(id)
                ? Component.translatable("dimension.rick_technology.minecraft." + id.getPath())
                : Component.translatable(CitadelAccess.isCitadel(id)
                        ? "dimension.rick_technology_addon.citadel" : "gui.rt.return.external");
        var font = Minecraft.getInstance().font;
        String xyz = "(" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")";
        String place = font.width(source) + 8 + font.width(xyz) <= 156 ? "  " : "\n";
        if (font.width(xyz) > 156) xyz = "X  " + pos.getX() + "\nY  " + pos.getY() + "\nZ  " + pos.getZ();
        return Component.translatable("gui.rt.return.hint").append("\n")
                .append(source.copy().withStyle(ChatFormatting.AQUA))
                .append(Component.literal(place + xyz).withStyle(ChatFormatting.AQUA));
    }
}
