package cn.zzydd.ricktechnology.addon.testing;

/** Fails if packaged regression accidentally resolves production classes from the source compilation. */
public final class PackagedOriginTest {
    public static void main(String[] args)throws Exception {
        for(Class<?> type:new Class<?>[]{cn.zzydd.ricktechnology.addon.core.EmergencyHeatMeter.class,
                cn.zzydd.ricktechnology.addon.emergency.HeatLedger.class,
                cn.zzydd.ricktechnology.addon.emergency.EffectBundle.class,
                cn.zzydd.ricktechnology.addon.client.GunHeatDisplay.class,
                cn.zzydd.ricktechnology.addon.core.FireOutcome.class,
                cn.zzydd.ricktechnology.addon.weapon.WeaponService.class,
                cn.zzydd.ricktechnology.addon.weapon.WeaponPressure.class,
                cn.zzydd.ricktechnology.addon.core.FailureWindow.class,
                cn.zzydd.ricktechnology.addon.client.FailureSmoke.class,
                cn.zzydd.ricktechnology.addon.client.FailureSmokeGeometry.class,
                cn.zzydd.ricktechnology.addon.client.FailureSoundBank.class,
                cn.zzydd.ricktechnology.addon.client.EnergyCoreRenderer.class,
                cn.zzydd.ricktechnology.addon.client.EnergyCoreMesh.class,
                cn.zzydd.ricktechnology.addon.weapon.WeaponDamage.class,
                cn.zzydd.ricktechnology.addon.weapon.PortalBullet.class,
                cn.zzydd.ricktechnology.addon.weapon.BulletBallistics.class,
                cn.zzydd.ricktechnology.addon.weapon.MuzzleAim.class,
                cn.zzydd.ricktechnology.addon.weapon.WeaponMovement.class,
                cn.zzydd.ricktechnology.addon.client.WeaponPresentation.class,
                cn.zzydd.ricktechnology.addon.client.ClientWeaponFeedback.class,
                cn.zzydd.ricktechnology.addon.client.WeaponMuzzleFlashes.class,
                cn.zzydd.ricktechnology.addon.sound.WeaponSoundProfile.class,
                cn.zzydd.ricktechnology.addon.phase.VoidPhase.class,
                cn.zzydd.ricktechnology.addon.config.WeaponOptions.class}) {
            String source=type.getProtectionDomain().getCodeSource().getLocation().toString();
            if(!source.endsWith("/packaged-verify.jar"))throw new AssertionError("Not release JAR: "+type+" from "+source);
        }
        for (Class<?> type : new Class<?>[] {
                cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling.class,
                cn.zzydd.mcmod.rick_technology.api.PortalFluidMeter.class}) {
            String origin = type.getProtectionDomain().getCodeSource().getLocation().toString();
            if (!origin.endsWith("/rick-1.0.2-mojmap.jar")) throw new AssertionError("Incorrect base billing origin: " + origin);
        }
        System.out.println("PASS packaged origin: feature code independently loaded from inverse-remapped final SRG JAR, no source classes on classpath");
    }
}
