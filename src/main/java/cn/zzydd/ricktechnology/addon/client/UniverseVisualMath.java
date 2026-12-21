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
    /** Air fog and shader packs retain the original, gentler mix. */
    public static double amount(boolean visualTrait, double strength) {
        return (visualTrait ? .18 : .08) * strength(strength);
    }
    public static double luminance(Vec3 color) { return .2126 * color.x + .7152 * color.y + .0722 * color.z; }
    public static Vec3 tint(Vec3 original, int rgb, boolean visualTrait, double strength) {
        return mix(original, rgb, amount(visualTrait, strength));
    }

    /** UniverseNetwork.enter already selects one trait or one theme. Only the unshaded sky
     * translates its wire colour. Unknown colours keep their hue and pristine zero stays off. */
    static Vec3 skyTint(Vec3 original, int rgb, boolean visualTrait, double strength) {
        int target = switch (rgb) {
            case 0x75A7AD -> 0x41CACB; // CYAN
            case 0xA58FB8 -> 0xC38AF6; // LILAC
            case 0xB6A079 -> 0xF4AA51; // AMBER
            case 0x83A18A -> 0x6ACA74; // GREEN
            case 0x9B8A76 -> 0xD69561; // WAR
            case 0x7A947D -> 0x77AC78; // DERELICT
            default -> rgb;
        };
        return mix(original, target, (visualTrait ? .56 : .26) * strength(strength));
    }

    private static Vec3 mix(Vec3 original, int rgb, double amount) {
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
