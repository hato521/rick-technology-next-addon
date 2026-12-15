package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import java.util.ArrayList;
import com.electronwill.nightconfig.toml.TomlParser;

/** Configuration contract; no Minecraft runtime is needed. */
public final class UniverseOptionsTest {
    public static void main(String[] args) {
        var invalid=new ArrayList<String>();
        assert UniverseOptions.limit("max",4096,"border",invalid)==Long.MAX_VALUE;
        assert UniverseOptions.limit(8192L,4096,"border",invalid)==8192;
        assert UniverseOptions.limit(0,4096,"border",invalid)==4096;
        assert invalid.equals(java.util.List.of("border"));
        assert UniverseOptions.DEFAULTS.ordinaryRetention()==.80;
        assert UniverseOptions.DEFAULTS.baseRetention()==.30;
        assert UniverseOptions.DEFAULTS.ordinaryContainerChance()==.90;
        assert UniverseOptions.DEFAULTS.ordinaryItemCap()==32;
        String text="parallelMaxRetained = 3\nparallelMaxMounted = 9\nparallelMaxChunks = \"max\"\nparallelBorderRadius = \"max\"\n"
            +"parallelOrdinaryRetention = 0.30\nparallelBaseRetention = 0.10\nparallelMirrorChance = 1.0\n"
            +"parallelExtraOres = [\"example:ore\", \"#example:ores\", \"Bad ID\"]\n";
        invalid.clear();
        var parsed=UniverseOptions.parse(new TomlParser().parse(text),text,invalid);
        assert parsed.ordinaryRetention()==.30:"An existing legal custom value is retained";
        assert parsed.maxRetained()==3&&parsed.maxMounted()==2:"Conflicting mounted budget falls back safely";
        assert !parsed.hasChunkLimit()&&!parsed.hasBorder();
        assert parsed.extraOres().equals(java.util.Set.of("example:ore","#example:ores"));
        assert parsed.mirrorChance()==.5:"Both discovery branches remain possible";
        assert invalid.containsAll(java.util.List.of("parallelMaxMounted","parallelMirrorChance","parallelExtraOres[2]"));
        assert parsed.ruinRareChance()==.05:"Missing new setting uses the default independent ruin chance";
        for(String token:new String[]{"0.0","0.35","1.0"}){
            String rare="parallelRuinRareChance = "+token+"\n";invalid.clear();
            assert UniverseOptions.parse(new TomlParser().parse(rare),rare,invalid).ruinRareChance()==Double.parseDouble(token);
            assert invalid.isEmpty():"Legal ruin chance stays unchanged";
        }
        for(String token:new String[]{"-0.01","1.01","\"oops\""}){
            String rare="parallelRuinRareChance = "+token+"\n";invalid.clear();
            assert UniverseOptions.parse(new TomlParser().parse(rare),rare,invalid).ruinRareChance()==.05;
            assert invalid.equals(java.util.List.of("parallelRuinRareChance"));
        }
        String overflow="parallelMaxChunks = 18446744073709551617\n";
        invalid.clear();
        assert UniverseOptions.parse(new TomlParser().parse(overflow),overflow,invalid).maxChunks()==32768;
        assert invalid.contains("parallelMaxChunks"):"Wrapped TOML integer cannot bypass limit validation";
        String work="parallelCaptureConcurrent = 0\nparallelCaptureWaiting = 12\nparallelSnapshotMillis = 350\nparallelSnapshotMiB = 32\n";
        invalid.clear();
        var capture=UniverseOptions.parse(new TomlParser().parse(work),work,invalid).capture();
        assert capture.concurrent()==4&&capture.waiting()==12&&capture.snapshotMillis()==350&&capture.snapshotMiB()==32;
        assert invalid.equals(java.util.List.of("parallelCaptureConcurrent"));
        String template=String.join("\n",UniverseOptions.templates().values());
        invalid.clear();
        assert UniverseOptions.parse(new TomlParser().parse(template),template,invalid).equals(UniverseOptions.DEFAULTS);
        assert invalid.isEmpty();
        String illegal="parallelOrdinaryRetention = -0.1\nparallelBaseRetention = 2.0\n";
        invalid.clear();
        var fallback=UniverseOptions.parse(new TomlParser().parse(illegal),illegal,invalid);
        assert fallback.ordinaryRetention()==.80&&fallback.baseRetention()==.30;
        String old="parallelOrdinaryRetention = 0.70\nparallelBaseRetention = 0.20\n";invalid.clear();
        var oldOptions=UniverseOptions.parse(new TomlParser().parse(old),old,invalid);
        assert oldOptions.ordinaryRetention()==.70&&oldOptions.baseRetention()==.20;
        assert ParallelLootPolicy.forContainer(oldOptions,true).presenceChance()==1.0;
        assert ParallelLootPolicy.forContainer(oldOptions,true).quantityRetention()==.20;
        for(String key:java.util.List.of("parallelOrdinaryContainerChance","parallelMirrorDenseOreRetention",
                "parallelFreshDenseOreRetention","parallelDifferentDenseOreRetention")){
            for(String token:java.util.List.of("-0.1","1.1","nan","inf","true","\"bad\"")){
                String bad=key+" = "+token+"\n";invalid.clear();
                assert UniverseOptions.parse(new TomlParser().parse(bad),bad,invalid).equals(UniverseOptions.DEFAULTS);
                assert invalid.equals(java.util.List.of(key)):key+" "+token;
            }
            for(String token:java.util.List.of("0.0","0.42","1.0")){
                String valid=key+" = "+token+"\n";invalid.clear();
                var changed=UniverseOptions.parse(new TomlParser().parse(valid),valid,invalid);
                double value=switch(key){
                    case "parallelOrdinaryContainerChance"->changed.ordinaryContainerChance();
                    case "parallelMirrorDenseOreRetention"->changed.mirrorDenseOreRetention();
                    case "parallelFreshDenseOreRetention"->changed.freshDenseOreRetention();
                    default->changed.differentDenseOreRetention();
                };
                assert value==Double.parseDouble(token)&&invalid.isEmpty();
            }
        }
        for(String token:java.util.List.of("0","-1","32.5","true","2147483648")){
            String bad="parallelOrdinaryItemCap = "+token+"\n";invalid.clear();
            assert UniverseOptions.parse(new TomlParser().parse(bad),bad,invalid).ordinaryItemCap()==32;
            assert invalid.equals(java.util.List.of("parallelOrdinaryItemCap"));
        }
        System.out.println("PASS universe config: max removes custom limit, positive limit retained, invalid fallback, current defaults, legal old values retained");
    }
}
