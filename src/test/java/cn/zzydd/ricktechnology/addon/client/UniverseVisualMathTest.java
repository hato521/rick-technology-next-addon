package cn.zzydd.ricktechnology.addon.client;

import net.minecraft.world.phys.Vec3;

public final class UniverseVisualMathTest {
    public static void main(String[] args) {
        Vec3 day = new Vec3(.35, .55, .8), night = day.scale(.05);
        Vec3 plains = rgb(0x78A7FF);
        // Fixed input from a clear midday in the plains. Compare the original fog path and sky separately.
        check(plains, 0x75A7AD, true,  0x78A8F2, 0x57B4DC);
        check(plains, 0xA58FB8, true,  0x83A5F5, 0xA699FF);
        check(plains, 0xB6A079, true,  0x83A6E7, 0xB1A09A);
        check(plains, 0x83A18A, true,  0x7CA8EC, 0x6CB3AD);
        check(plains, 0x9B8A76, false, 0x7DA7F6, 0x92A3D7);
        check(plains, 0x7A947D, false, 0x7AA7F6, 0x79AADD);
        assert UniverseVisualMath.skyTint(day, 0, false, 1) == day;
        assert UniverseVisualMath.skyTint(day, 0, true, 1) == day;
        // Unknown packet colours do not select one of the six known colours by mistake.
        assert UniverseVisualMath.skyTint(day, 0x808080, true, 1).distanceTo(
            day.lerp(new Vec3(.52553, .52553, .52553), .56)) < 1e-12;
        for (int rgb : new int[]{0x9B8A76, 0x7A947D, 0x75A7AD, 0xA58FB8, 0xB6A079, 0x83A18A}) {
            assert UniverseVisualMath.tint(day, rgb, true, 0).equals(day);
            assert UniverseVisualMath.tint(Vec3.ZERO, rgb, true, 1).equals(Vec3.ZERO);
            Vec3 tinted = UniverseVisualMath.tint(day, rgb, true, 1);
            Vec3 dark = UniverseVisualMath.tint(night, rgb, true, 1);
            assert Math.abs(UniverseVisualMath.luminance(tinted) - UniverseVisualMath.luminance(day)) < 1e-12;
            assert dark.distanceTo(tinted.scale(.05)) < 1e-12 : "No constant night color";
            Vec3 white = UniverseVisualMath.tint(new Vec3(1, 1, 1), rgb, true, 1);
            assert white.x <= 1 && white.y <= 1 && white.z <= 1;
            for (var input : new Vec3[]{day, night, Vec3.ZERO, new Vec3(1,1,1), new Vec3(.97,1,.85)}) {
                Vec3 sky = UniverseVisualMath.skyTint(input, rgb, true, 1);
                assert Math.abs(UniverseVisualMath.luminance(sky)-UniverseVisualMath.luminance(input)) < 1e-12;
                assert sky.x >= 0 && sky.y >= 0 && sky.z >= 0 && sky.x <= 1 && sky.y <= 1 && sky.z <= 1;
            }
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
        System.out.println("PASS universe visuals: sky 26/56%, fog 8/18%, luminance, strength and protected views");
    }
    private static void check(Vec3 day, int rgb, boolean trait, int fog, int sky) {
        Vec3 full = UniverseVisualMath.skyTint(day, rgb, trait, 1);
        assert pack(full) == sky : Integer.toHexString(pack(full));
        assert pack(UniverseVisualMath.tint(day, rgb, trait, 1)) == fog;
        assert UniverseVisualMath.skyTint(day, rgb, trait, 0) == day;
        assert UniverseVisualMath.skyTint(day, rgb, trait, -1) == day;
        assert UniverseVisualMath.skyTint(day, rgb, trait, .5).distanceTo(day.lerp(full, .5)) < 1e-12;
        assert UniverseVisualMath.skyTint(day, rgb, trait, 2).equals(full);
        assert UniverseVisualMath.skyTint(day, rgb, trait, Double.NaN).equals(full);
        assert UniverseVisualMath.skyTint(Vec3.ZERO, rgb, trait, 1) == Vec3.ZERO;
    }
    private static Vec3 rgb(int rgb) {
        return new Vec3((rgb >> 16 & 255)/255d, (rgb >> 8 & 255)/255d, (rgb & 255)/255d);
    }
    private static int pack(Vec3 v) {
        return (int)Math.round(v.x*255)<<16 | (int)Math.round(v.y*255)<<8 | (int)Math.round(v.z*255);
    }
}
