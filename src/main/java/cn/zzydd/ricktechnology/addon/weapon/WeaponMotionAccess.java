package cn.zzydd.ricktechnology.addon.weapon;

/** Transient player-local state. WeaponService owns server writes; ClientWeaponFeedback applies S2C. */
public interface WeaponMotionAccess {
    boolean rtaddon$weaponFiring();
    void rtaddon$weaponFiring(boolean value);
}
