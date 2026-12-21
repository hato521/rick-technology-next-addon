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
            reject(file,Map.of("moreDebugInfo","1"));
            var finalValues=AddonConfigFile.read(file).settings();
            assert finalValues.universe().maxRetained()==16&&finalValues.modules().refillMax()==2;
            AdministratorOptions.apply(file,Map.of("parallelMaxRetained","5","parallelMaxMounted","5"));
            AdministratorOptions.apply(file,Map.of("voidBoostPercent","40","voidBoostSeconds","8",
                    "voidSlowPercent","0","voidSlowSeconds","0","voidWallSlowPercent","0"));
            assert AddonConfigFile.read(file).settings().voidPhase().speed().equals(new PhaseSpeed(40,8,0,0,0));
            reject(file,Map.of("voidBoostSeconds","1.5"));
            reject(file,Map.of("voidSlowPercent","-20"));
            reject(file,Map.of("voidWallSlowPercent","101"));
            rootEdits(file);
            System.out.println("PASS GEAR_ADMIN_PASS phase-speed=edit-and-reject merge=separate-and-same disabled=preserved fileComment=preserved invalidGroups=atomic equalLimits=accepted");
        }finally{Files.deleteIfExists(file);Files.deleteIfExists(dir);}
    }
    private static void rootEdits(Path file)throws Exception{
        // A decoy can even contain the exact requested value. No silent success or partial multi-edit.
        for(String block:new String[]{"memo = '''\nmoduleRefillMax = 9\n[pretend]\n'''\n",
                "comments = [\"\"\"\nmoduleRefillMax = 8\n\"\"\"]\n",""}){
            String intro="\ufeff"+block+"\"moduleRefillM\\u0061x\" = 4  # real\n";
            String suffix="[[owner]]\nmoduleRefillMax = 31\nparallelDecayLoss = 0.67\n";
            String old=(intro+suffix).replace("\n","\r\n");
            Files.writeString(file,old);
            Map<String,String> edits=Map.of("moduleRefillMax","9","parallelDecayLoss","22.25");
            AdministratorOptions.apply(file,edits);
            String after=(intro.replace(" = 4  # real"," = 9  # real")+"parallelDecayLoss = 0.2225\n"+suffix).replace("\n","\r\n");
            assert Files.readString(file).equals(after);
            AdministratorOptions.apply(file,edits);
            assert Files.readString(file).equals(after);
            var state=AddonConfigFile.read(file).settings();
            assert state.modules().refillMax()==9&&state.universe().decayLoss()==.2225;
        }
        String bad="moduleRefillMax = [1,2]\n[owner]\nx = 1\n";
        Files.writeString(file,bad);
        try{
            AdministratorOptions.apply(file,Map.of("moduleRefillMax","9","parallelDecayLoss","22.25"));
            throw new AssertionError("unsafe edit accepted");
        }catch(java.io.IOException expected){assert Files.readString(file).equals(bad);}
        assert !AddonConfigFile.writeNumbersIfUnchanged(file,"moduleRefillMax = 7\n",Map.of("moduleRefillMax","9"));
        assert Files.readString(file).equals(bad);
    }
    private static void reject(Path path,Map<String,String> values)throws Exception{
        try{AdministratorOptions.apply(path,values);}
        catch(IllegalArgumentException expected){return;}
        throw new AssertionError("invalid edit accepted "+values);
    }
}
