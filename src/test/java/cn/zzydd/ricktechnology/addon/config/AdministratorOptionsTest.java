package cn.zzydd.ricktechnology.addon.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Two independently opened editors submit sparse changes to a real TOML file. */
public final class AdministratorOptionsTest {
    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory("rt-gear-admin"),file=dir.resolve("common.toml");
        Files.writeString(file,"# my note\nemergencyAftermathMinutes = false # stay disabled\n");
        try{
            assert !AddonConfigFile.read(file).settings().emergencyAftermath().enabled();
            AdministratorOptions.apply(file,Map.of("moduleRefillMin","2","moduleRefillMax","2"));
            AdministratorOptions.apply(file,Map.of("citadelRickMaxHealth","45","parallelMaxMounted","5"));
            AdministratorOptions.apply(file,Map.of("citadelRickMaxHealth","50","parallelDecayLoss","22.25"));
            var current=AddonConfigFile.read(file).settings();
            assert current.modules().refillMin()==2&&current.modules().refillMax()==2;
            assert current.citadel().maxHealth()==50&&current.universe().maxMounted()==5;
            assert current.universe().decayLoss()==.2225;
            assert !current.emergencyAftermath().enabled();
            assert Files.readString(file).contains("false # stay disabled");
            reject(file,Map.of("emergencyAftermathMinutes","10","moduleRefillMax","8"));
            reject(file,Map.of("parallelMaxRetained","4"));
            reject(file,Map.of("moduleRefillMinIntervalMinutes","12"));
            reject(file,Map.of("voidBaseUsesPerSecond","1.001"));
            reject(file,Map.of("moduleRefillMin","2.5"));
            reject(file,Map.of("debug","1"));
            var finalValues=AddonConfigFile.read(file).settings();
            assert finalValues.universe().maxRetained()==16&&finalValues.modules().refillMax()==2;
            AdministratorOptions.apply(file,Map.of("parallelMaxRetained","5","parallelMaxMounted","5"));
            System.out.println("GEAR_ADMIN_PASS merge=separate-and-same disabled=preserved fileComment=preserved invalidGroups=atomic equalLimits=accepted");
        }finally{Files.deleteIfExists(file);Files.deleteIfExists(dir);}
    }
    private static void reject(Path path,Map<String,String> values)throws Exception{
        try{AdministratorOptions.apply(path,values);}
        catch(IllegalArgumentException expected){return;}
        throw new AssertionError("invalid edit accepted "+values);
    }
}
