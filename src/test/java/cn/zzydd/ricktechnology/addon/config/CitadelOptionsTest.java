package cn.zzydd.ricktechnology.addon.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

public final class CitadelOptionsTest {
    public static void main(String[] arguments) throws Exception {
        Path file=Files.createTempFile("rtaddon-citadel-config-",".toml");
        try {
            Files.writeString(file,"""
                citadelRickCapPerDome = 3 # keep
                citadelRickMaxHealth = 27.5
                citadelRickRangedChance = 1.0
                citadelRickEscapeChance = 0
                citadelRickPhaseAmongEscapersChance = 0.4
                citadelRareTradeChance = 0.35
                citadelTradePriceMultiplier = 1.50
                """);
            var config=AddonConfigFile.read(file);
            assert config.failure()==null && config.invalidKeys().isEmpty():config;
            assert config.settings().citadel().equals(new CitadelOptions(3,27.5,1,0,.4,.35,1.5));
            assert config.settings().primeTntDamagesTerrain();
            String upgraded=Files.readString(file);
            assert upgraded.contains("citadelRickCapPerDome = 3 # keep");
            assert upgraded.indexOf("singleShotDamage") < upgraded.indexOf("citadelRickCapPerDome");
            assert upgraded.indexOf("citadelTradePriceMultiplier") < upgraded.indexOf("parallelMaxRetained");
            assert upgraded.indexOf("citadelTradePriceMultiplier") < upgraded.indexOf("primeTntDamagesTerrain");
            Files.writeString(file, "primeTntDamagesTerrain = false");
            assert !AddonConfigFile.read(file).settings().primeTntDamagesTerrain();
            Files.writeString(file, "primeTntDamagesTerrain = 37");
            var invalidTnt = AddonConfigFile.read(file);
            assert invalidTnt.settings().primeTntDamagesTerrain() && invalidTnt.invalidKeys().contains("primeTntDamagesTerrain");
            for (int lowCap : new int[]{1, 2}) {
                Files.writeString(file, "citadelRickCapPerDome = " + lowCap);
                assert AddonConfigFile.read(file).settings().citadel().capPerDome() == 3;
            }
            Files.writeString(file,"""
                citadelRickCapPerDome = 1.5
                citadelRickMaxHealth = 201
                citadelRickRangedChance = "0.30"
                citadelRickEscapeChance = -0.01
                citadelRickPhaseAmongEscapersChance = 2
                citadelRareTradeChance = false
                citadelTradePriceMultiplier = 0.49
                """);
            var invalid=AddonConfigFile.read(file);
            assert invalid.failure()==null && invalid.settings().citadel().equals(CitadelOptions.DEFAULTS):invalid;
            assert Set.copyOf(invalid.invalidKeys()).equals(CitadelOptions.templates().keySet()):invalid.invalidKeys();
        } finally { Files.deleteIfExists(file); }
        System.out.println("PASS CitadelOptionsTest: all seven keys, strict defaults, stable ordered assignments");
    }
}
