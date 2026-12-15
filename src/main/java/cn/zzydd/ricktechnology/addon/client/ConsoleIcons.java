package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.PortalConsole.TabIcon;
import net.minecraft.resources.ResourceLocation;

/** Assets belong to the module that supplies each navigation destination and row action. */
final class ConsoleIcons {
    static final TabIcon MODULES = TabIcon.texture(texture("modules"));
    static final TabIcon UNIVERSES = TabIcon.texture(texture("universes"));
    static final TabIcon SHARE = TabIcon.texture(texture("share"));
    static final TabIcon FAVORITE = TabIcon.texture(texture("favorite"));
    static final TabIcon FAVORITED = TabIcon.texture(texture("favorited"));

    private static ResourceLocation texture(String name) {
        return new ResourceLocation("rick_technology_addon", "textures/gui/console/" + name + ".png");
    }
    private ConsoleIcons() {}
}
