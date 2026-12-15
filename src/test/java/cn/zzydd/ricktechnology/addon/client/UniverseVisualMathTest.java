package cn.zzydd.ricktechnology.addon.client;

import net.minecraft.world.phys.Vec3;

public final class UniverseVisualMathTest {
    public static void main(String[] args) {
        Vec3 day = new Vec3(.35, .55, .8), night = day.scale(.05);
        for (int rgb : new int[]{0x9B8A76, 0x7A947D, 0x75A7AD, 0xA58FB8, 0xB6A079, 0x83A18A}) {
            assert UniverseVisualMath.tint(day, rgb, true, 0).equals(day);
            assert UniverseVisualMath.tint(Vec3.ZERO, rgb, true, 1).equals(Vec3.ZERO);
            Vec3 tinted = UniverseVisualMath.tint(day, rgb, true, 1);
            Vec3 dark = UniverseVisualMath.tint(night, rgb, true, 1);
            assert Math.abs(UniverseVisualMath.luminance(tinted) - UniverseVisualMath.luminance(day)) < 1e-12;
            assert dark.distanceTo(tinted.scale(.05)) < 1e-12 : "No constant night color";
            Vec3 white = UniverseVisualMath.tint(new Vec3(1, 1, 1), rgb, true, 1);
            assert white.x <= 1 && white.y <= 1 && white.z <= 1;
        }
        assert UniverseVisualMath.amount(false, 1) == .08;
        assert UniverseVisualMath.amount(true, 1) == .18 : "Trait replaces theme, not 8+18%";
        assert UniverseVisualMath.farPlane(100, true, 1) == 90;
        assert UniverseVisualMath.farPlane(100, true, .5) == 95;
        assert UniverseVisualMath.farPlane(100, false, 1) == 100;
        assert UniverseVisualMath.farPlane(100, true, 0) == 100;
        assert UniverseVisualMath.strength(Double.NaN) == 1;
        assert !UniverseVisualMath.applies(false, true, false);
        assert !UniverseVisualMath.applies(true, false, false);
        assert !UniverseVisualMath.applies(true, true, true);
        assert UniverseVisualMath.applies(true, true, false);
        System.out.println("PASS universe visual math: 8/18%, 90% air fog, immediate 0..1 strength, luminance and protected media/effects");
    }
}
