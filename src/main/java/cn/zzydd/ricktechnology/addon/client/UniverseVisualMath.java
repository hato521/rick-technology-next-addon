package cn.zzydd.ricktechnology.addon.client;

import net.minecraft.world.phys.Vec3;

/** Air-only chroma adjustment. Keeps the incoming daylight/night/rain luminance, including black.
 * No atmosphere, particles, lighting pipeline, server traits or camera state is owned here. */
public final class UniverseVisualMath {
    private UniverseVisualMath() {}
    public static boolean applies(boolean overworld, boolean air, boolean protectedEffect) {
        return overworld && air && !protectedEffect;
    }
    public static double strength(double strength) {
        return Double.isFinite(strength) ? Math.max(0, Math.min(1, strength)) : 1;
    }
    public static double amount(boolean visualTrait, double strength) {
        return (visualTrait ? .18 : .08) * strength(strength);
    }
    public static double luminance(Vec3 color) { return .2126 * color.x + .7152 * color.y + .0722 * color.z; }
    public static Vec3 tint(Vec3 original, int rgb, boolean visualTrait, double strength) {
        double amount = amount(visualTrait, strength);
        if (amount == 0 || rgb == 0) return original;
        double light = luminance(original);
        if (light <= 0) return original;
        Vec3 chroma = new Vec3((rgb >> 16 & 255) / 255D, (rgb >> 8 & 255) / 255D, (rgb & 255) / 255D);
        Vec3 target = chroma.scale(light / luminance(chroma));
        double maximum = Math.max(target.x, Math.max(target.y, target.z));
        if (maximum > 1) {
            // Gamut mapping desaturates towards same-luminance grey rather than clipping channels.
            double saturation = Math.max(0, (1 - light) / (maximum - light));
            target = new Vec3(light, light, light).lerp(target, saturation);
        }
        return original.lerp(target, amount);
    }
    public static float farPlane(float original, boolean visualTrait, double strength) {
        return visualTrait ? (float)(original * (1 - .1 * strength(strength))) : original;
    }
}
