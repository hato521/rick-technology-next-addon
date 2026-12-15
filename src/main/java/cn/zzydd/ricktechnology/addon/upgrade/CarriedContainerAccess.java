package cn.zzydd.ricktechnology.addon.upgrade;

/** Transient ownership/contents cache; ItemStack copies never inherit it. */
public interface CarriedContainerAccess {
    CarriedContainers.Session rtaddon$containerSession();
    void rtaddon$containerSession(CarriedContainers.Session value);
    boolean rtaddon$containerChecked();
    void rtaddon$containerChecked(boolean value);
    cn.zzydd.ricktechnology.addon.inventory.LocalInventories.Token rtaddon$containerToken();
    void rtaddon$containerToken(cn.zzydd.ricktechnology.addon.inventory.LocalInventories.Token value);
}
