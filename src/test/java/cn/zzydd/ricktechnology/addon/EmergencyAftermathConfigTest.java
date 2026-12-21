package cn.zzydd.ricktechnology.addon;

import cn.zzydd.ricktechnology.addon.config.AddonConfigFile;
import cn.zzydd.ricktechnology.addon.config.EmergencyAftermathOptions;
import java.nio.file.*;
import java.util.*;

/** Public file-parser contract; uses real TOML and preserves player-owned text. */
public final class EmergencyAftermathConfigTest {
    private static final String MINUTES="emergencyAftermathMinutes",USES="emergencyAftermathUses",
        EFFECTS="emergencyAftermathEffects",PENALTY="emergencyOverheatPenaltyMinutes";
    public static void main(String[] args)throws Exception {
        Path directory=Files.createTempDirectory("rick-aftermath-config-"),file=directory.resolve("common.toml");
        try {
            defaults(file);
            Files.delete(file);
            defaults(file);
            minutes(file);
            threshold(file);
            penalty(file);
            effects(file);
            preservation(file);
            System.out.println("PASS aftermath config: default and regenerated heat limit3/10min/penalty3min, strict false switches, exact numeric bounds/overflow, bounded custom effects, immutable snapshots, legacy values/BOM/CRLF/tables/broken-file preservation");
        } finally {
            try(var paths=Files.walk(directory)) {
                for(Path path:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);
            }
        }
    }
    private static void defaults(Path file)throws Exception {
        var result=AddonConfigFile.read(file);var options=result.settings().emergencyAftermath();
        assert result.failure()==null&&result.invalidKeys().isEmpty();
        assert options.enabled()&&options.windowMinutes()==10&&options.threshold()==3&&options.penaltyMinutes()==3;
        assert options.windowTicks()==12000&&options.penaltyTicks()==3600;
        assert options.effects().equals(List.of(
            new EmergencyAftermathOptions.EffectSpec("minecraft:slowness",4,180),
            new EmergencyAftermathOptions.EffectSpec("minecraft:blindness",1,60),
            new EmergencyAftermathOptions.EffectSpec("minecraft:nausea",2,180),
            new EmergencyAftermathOptions.EffectSpec("minecraft:hunger",2,180),
            new EmergencyAftermathOptions.EffectSpec("minecraft:weakness",2,180),
            new EmergencyAftermathOptions.EffectSpec("minecraft:mining_fatigue",2,180),
            new EmergencyAftermathOptions.EffectSpec("minecraft:poison",2,120)));
        assert options.effects().get(0).amplifier()==3&&options.effects().get(0).durationTicks()==3600;
        String text=Files.readString(file);
        assert text.contains("#触发后遗症后被赋予的药水效果、等级、时长");
        assert text.contains("#过热后传送枪冷却惩罚（分钟；设0或false不启用惩罚；默认3；最大10000）");
        assert text.contains("逐层冷却")&&text.contains("本人")&&text.contains("第 4 对门");
        assert text.lines().anyMatch(line->line.equals("emergencyAftermathUses = 3"));
        assert text.contains("双端共享一次计热资格")&&text.contains("关门前再次往返不再计入");
        assert AddonConfigFile.read(file).settings().equals(result.settings())&&Files.readString(file).equals(text);
    }
    private static void minutes(Path file)throws Exception {
        for(String value:List.of("0.1","0.1001","1","10","1e1","1_0080","10080.0")) {
            var options=valid(file,MINUTES,value);
            assert options.enabled()&&options.windowMinutes()==Double.parseDouble(value.replace("_","")):value;
        }
        assert !valid(file,MINUTES,"false").enabled();
        for(String value:List.of("true","\"false\"","\"10\"","0","-1","0.099999999999999999999999",
                "10080.00000000000000000001","10081","18446744073709551626","nan","inf","[]","{}","0xA")) {
            var options=invalid(file,MINUTES,value);
            assert options.enabled()&&options.windowMinutes()==10:value;
        }
    }
    private static void threshold(Path file)throws Exception {
        for(String value:List.of("1","2","3","1_000_000"))
            assert valid(file,USES,value).threshold()==Integer.parseInt(value.replace("_",""));
        for(String value:List.of("0","-1","1000001","18446744073709551618","2147483648","2.0","2e0",
                "true","false","\"2\"","[]","{}","0x2"))assert invalid(file,USES,value).threshold()==3:value;
    }
    private static void penalty(Path file)throws Exception {
        for(String value:List.of("0","0.0","0.001","3","1e1","10000","10000.0"))
            assert valid(file,PENALTY,value).penaltyMinutes()==Double.parseDouble(value):value;
        assert valid(file,PENALTY,"false").penaltyTicks()==0;
        assert valid(file,PENALTY,"0.0001").penaltyTicks()==1:"Positive penalties must not silently disable";
        for(String value:List.of("true","\"false\"","\"0\"","-0.001","10000.00000000000000000001",
                "10001","18446744073709551619","nan","inf","[]","{}","0x3"))
            assert invalid(file,PENALTY,value).penaltyMinutes()==3:value;
    }
    private static void effects(Path file)throws Exception {
        var custom=valid(file,EFFECTS,"[\"minecraft:speed,1,1\",\"modid:nested/effect,256,1000000\",\" minecraft:luck , 2 , 60 \"]");
        assert custom.effects().equals(List.of(new EmergencyAftermathOptions.EffectSpec("minecraft:speed",1,1),
            new EmergencyAftermathOptions.EffectSpec("modid:nested/effect",256,1000000),
            new EmergencyAftermathOptions.EffectSpec("minecraft:luck",2,60)));
        assert custom.effects().get(1).amplifier()==255&&custom.effects().get(1).durationTicks()==20000000;
        assert valid(file,EFFECTS,"[]").effects().isEmpty();
        for(String value:List.of("false","true","1","\"minecraft:speed,1,60\"","{}"))
            assert invalid(file,EFFECTS,value).effects().equals(EmergencyAftermathOptions.DEFAULTS.effects());
        String entries=String.join(",",Collections.nCopies(64,"\"minecraft:speed,1,1\""));
        assert valid(file,EFFECTS,"["+entries+"]").effects().size()==64;
        assert invalid(file,EFFECTS,"["+entries+",\"minecraft:luck,1,1\"]").effects().equals(EmergencyAftermathOptions.DEFAULTS.effects());
        for(String value:List.of("\"minecraft:speed,0,1\"","\"minecraft:speed,257,1\"","\"minecraft:speed,1,0\"",
                "\"minecraft:speed,1,1000001\"","\"minecraft:speed,18446744073709551617,1\"",
                "\"minecraft:speed,1,18446744073709551617\"","\"speed,1,60\"","\"BAD:ID,1,60\"",
                "\"minecraft:speed,1.0,60\"","\"minecraft:speed,1,60.0\"","\"minecraft:speed,1,60,extra\"","false","1","[]","{}")) {
            String source=EFFECTS+" = [\"minecraft:luck,1,5\","+value+",\"modid:custom,2,30\"]\n";
            Files.writeString(file,source);var result=AddonConfigFile.read(file);
            assert result.failure()==null:value;
            assert result.invalidKeys().equals(List.of(EFFECTS+"[1]")):value+result.invalidKeys();
            assert result.settings().emergencyAftermath().effects().equals(List.of(
                new EmergencyAftermathOptions.EffectSpec("minecraft:luck",1,5),new EmergencyAftermathOptions.EffectSpec("modid:custom",2,30))):value;
            assert containsLines(Files.readString(file),source);
        }
        var values=new ArrayList<>(custom.effects());
        var immutable=new EmergencyAftermathOptions(true,10,2,values,3);values.clear();
        assert immutable.effects().size()==3;
        try{immutable.effects().clear();throw new AssertionError("mutable effects");}catch(UnsupportedOperationException expected){}
    }
    private static void preservation(Path file)throws Exception {
        String oldDefaults="emergencyAftermathEffects = [\"minecraft:slowness,4,180\", \"minecraft:blindness,1,60\", \"minecraft:nausea,2,180\", \"minecraft:hunger,2,180\", \"minecraft:weakness,2,180\", \"minecraft:mining_fatigue,2,180\"]\n";
        Files.writeString(file,oldDefaults);var old=AddonConfigFile.read(file);
        assert old.settings().emergencyAftermath().effects().size()==6&&containsLines(Files.readString(file),oldDefaults):"Explicit 1.4.4 lists are player-owned and must not be silently changed";
        Files.delete(file);AddonConfigFile.read(file);String template=Files.readString(file);
        for(String newline:List.of("\n","\r\n"))for(String bom:List.of("","\ufeff")) {
            String complete=bom+template.replace("emergencyAftermathMinutes = 10","emergencyAftermathMinutes = false")
                .replace("emergencyAftermathUses = 3","emergencyAftermathUses = 2").replace("emergencyOverheatPenaltyMinutes = 3","emergencyOverheatPenaltyMinutes = 0.5").replace("\n",newline);
            Files.writeString(file,complete);var result=AddonConfigFile.read(file);
            assert !result.settings().emergencyAftermath().enabled()&&result.settings().emergencyAftermath().threshold()==2;
            assert result.settings().emergencyAftermath().penaltyMinutes()==0.5&&Files.readString(file).equals(complete);
            String legacy=bom+"# 玩家配置"+newline+"moreDebugInfo = true"+newline+"emergencyOpenTicks = 1"+newline;
            Files.writeString(file,legacy);result=AddonConfigFile.read(file);String upgraded=Files.readString(file);
            assert result.settings().moreDebugInfo()&&result.settings().emergencyOpenTicks()==1&&result.settings().emergencyAftermath().equals(EmergencyAftermathOptions.DEFAULTS);
            assert containsLines(upgraded,legacy)&&upgraded.contains("emergencyAftermathMinutes = 10"+newline);
            if(newline.equals("\r\n"))assert !upgraded.replace("\r\n","").contains("\n");
            AddonConfigFile.read(file);assert Files.readString(file).equals(upgraded);
        }
        for(String source:List.of("moreDebugInfo = true\n[other]\nemergencyAftermathMinutes = false\n", "emergencyAftermathEffects = [\n")) {
            Files.writeString(file,source);var result=AddonConfigFile.read(file);
            assert result.settings().emergencyAftermath().equals(EmergencyAftermathOptions.DEFAULTS);
            assert Files.readString(file).equals(source);
        }
    }
    private static EmergencyAftermathOptions valid(Path file,String key,String value)throws Exception {
        Files.writeString(file,"moreDebugInfo = true\n"+key+" = "+value+"\n");var result=AddonConfigFile.read(file);
        assert result.failure()==null&&result.invalidKeys().isEmpty():key+"="+value+" "+result.failure()+result.invalidKeys();
        assert result.settings().moreDebugInfo();return result.settings().emergencyAftermath();
    }
    private static EmergencyAftermathOptions invalid(Path file,String key,String value)throws Exception {
        String original="moreDebugInfo = true\n"+key+" = "+value+"\n";Files.writeString(file,original);var result=AddonConfigFile.read(file);
        assert result.failure()==null&&result.invalidKeys().equals(List.of(key)):key+"="+value+" "+result.failure()+result.invalidKeys();
        assert result.settings().moreDebugInfo()&&containsLines(Files.readString(file),original);return result.settings().emergencyAftermath();
    }
    // Functional grouping can move old settings; every original value/comment line still survives.
    private static boolean containsLines(String updated,String original){
        return original.lines().allMatch(updated::contains);
    }

}
