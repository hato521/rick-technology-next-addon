package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi.GunReadout;
import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi.ScreenPriority;
import cn.zzydd.ricktechnology.addon.weapon.WeaponMode;
import java.util.EnumMap;

/** The upgrade button and the held screen use the same monochrome 11-pixel stencils. */
final class WeaponModeIcons {
    private static final EnumMap<WeaponMode,GunReadout> PAGES=new EnumMap<>(WeaponMode.class);
    static {
        for (var mode:WeaponMode.values()) {
            var texture=mode.screenTexture();
            PAGES.put(mode,GunReadout.icon(texture,ScreenPriority.MEDIUM));
        }
    }
    static GunReadout page(WeaponMode mode){return PAGES.get(mode);}
    private WeaponModeIcons(){}
}
