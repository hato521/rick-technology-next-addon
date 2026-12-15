package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;

public final class UniversePortalPolicyTest {
    public static void main(String[] args) {
        var options = UniverseOptions.DEFAULTS;
        require(UniverseBorders.radius(options, UniverseDimension.NETHER, 4096) == 1448, "Nether is not divided by eight");
        require(UniverseBorders.radius(options, UniverseDimension.END, 4096) == 4096, "Independent End radius");
        require(UniverseBorders.radius(options, UniverseDimension.END, 9000) == 9000, "Configured End radius");
        require(!UniverseBorders.inside(4096, 0, options, UniverseDimension.END, 4096), "Half-open positive edge");
        require(UniverseBorders.inside(-4096, 0, options, UniverseDimension.END, 4096), "Inclusive negative edge");
        require(UniversePortals.netherTarget(UniverseDimension.OVERWORLD) == UniverseDimension.NETHER, "Overworld to Nether");
        require(UniversePortals.netherTarget(UniverseDimension.NETHER) == UniverseDimension.OVERWORLD, "Nether to overworld");
        require(UniversePortals.coordinateScale(UniverseDimension.OVERWORLD, UniverseDimension.NETHER) == .125, "Eight to one");
        require(UniversePortals.coordinateScale(UniverseDimension.NETHER, UniverseDimension.OVERWORLD) == 8, "One to eight");
        require(UniversePortals.preparationRadius(UniverseDimension.NETHER, false) == 37, "16 search plus 21 rectangle margin");
        require(UniversePortals.preparationRadius(UniverseDimension.OVERWORLD, false) == 149, "128 search plus 21 rectangle margin");
        require(UniversePortals.preparationRadius(UniverseDimension.END, true) == 16, "End platform only, no Nether search");
        require(UniverseBorders.portalCoordinate(20000, -1448, 1448) < 1432, "Positive edge leaves a frame inset");
        require(UniverseBorders.portalCoordinate(-20000, -1448, 1448) == -1432, "Negative edge leaves a frame inset");
        require(UniverseBorders.portalCoordinate(30.125, -1448, 1448) == 30.125, "Interior coordinate unchanged");
        require(UniverseBorders.portalCoordinate(500, -1, 1) < 1, "Small border converges rather than inverting bounds");
        System.out.println("PASS universe portal policy: same-universe child routing, 8:1 scale, independent End border and inset");
    }
    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
