package cn.zzydd.ricktechnology.addon;

import cn.zzydd.ricktechnology.addon.config.AddonConfigFile;
import cn.zzydd.ricktechnology.addon.config.ConfigWatcher;
import cn.zzydd.ricktechnology.addon.config.ModuleOptions;
import cn.zzydd.ricktechnology.addon.core.PreloadMode;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Exercise the real TOML parser and files, including failures that precede Forge config events. */
public final class ConfigFallbackTest {
    public static void main(String[] args) throws Exception {
        Path directory=Files.createTempDirectory("rick-config-test-");
        Path file=directory.resolve("common.toml");
        try {
            assert AddonConfigFile.read(file).settings().equals(AddonConfigFile.DEFAULTS);
            String generated=Files.readString(file);
            assert !generated.contains("\ndebug =") && generated.contains("config/rick_technology/log/");
            testDebugMigration(file);
            assert generated.contains("moreDebugInfo = false") && generated.contains("maxBindingsPerPlayer = 256");
            assert generated.contains("#Y 轴修正的额外出口精查次数上限，整数 1~128，默认 15。原坐标和快速排除的封闭层不计。");
            assert generated.contains("#Y 轴修正的最大 tick 预算，整数 1~200，默认 20。另有单次 12 毫秒保护，提前截止回退原坐标。");
            assert generated.contains("“释放票据”是指撤销本附属维持区块加载的请求。");
            for (int count:new int[]{1,2,128,255,256}) {
                Files.writeString(file,"moreDebugInfo = true\nmaxBindingsPerPlayer = "+count+"\n");
                var result=AddonConfigFile.read(file);
                assert result.failure()==null && result.invalidKeys().isEmpty();
                assert result.settings().moreDebugInfo() && result.settings().maxBindingsPerPlayer()==count;
            }
            for (String invalid:List.of("0","-1","257","2147483648","9223372036854775807","999999999999999999999999",
                    "18446744073709551617","0x10","1.0","nan","inf","true","\"5\"","\"abc\"","[]","{}")) {
                Files.writeString(file,"moreDebugInfo = true\nmaxBindingsPerPlayer = "+invalid+"\n");
                var result=AddonConfigFile.read(file);
                assert result.failure()==null : invalid;
                assert result.settings().moreDebugInfo() && result.settings().maxBindingsPerPlayer()==256 : invalid;
                assert result.invalidKeys().equals(List.of("maxBindingsPerPlayer")) : invalid;
            }
            for (String invalid:List.of("0","1","\"true\"","\"false\"","\"yes\"","[]","{}","1.5")) {
                Files.writeString(file,"moreDebugInfo = "+invalid+"\nmaxBindingsPerPlayer = 7\n");
                var result=AddonConfigFile.read(file);
                assert !result.settings().moreDebugInfo() && result.settings().maxBindingsPerPlayer()==7 : invalid;
                assert result.invalidKeys().equals(List.of("moreDebugInfo")) : invalid;
            }
            for (String invalid:List.of("moreDebugInfo = abc","moreDebugInfo = TRUE","moreDebugInfo = false\nmaxBindingsPerPlayer = max",
                    "moreDebugInfo =", "moreDebugInfo = true\nmoreDebugInfo = false",
                    "[broken", "moreDebugInfo = \"unterminated", "maxBindingsPerPlayer = [1,")) {
                Files.writeString(file,invalid);
                var result=AddonConfigFile.read(file);
                assert result.failure()!=null : invalid;
                assert result.settings().equals(AddonConfigFile.DEFAULTS) : invalid;
                assert Files.readString(file).equals(invalid) : "Broken original must be preserved";
            }
            Files.writeString(file,"# 保留旧注释 ハト\nmoreDebugInfo = true\n");
            assert AddonConfigFile.read(file).settings().moreDebugInfo();
            String upgraded=Files.readString(file);
            assert upgraded.contains("maxBindingsPerPlayer = 256") && upgraded.contains("# 保留旧注释 ハト");
            AddonConfigFile.read(file);assert Files.readString(file).equals(upgraded);
            Files.writeString(file,"\ufeffmoreDebugInfo = false\nmaxBindingsPerPlayer = 1\nunknown = 123\n");
            assert AddonConfigFile.read(file).settings().maxBindingsPerPlayer()==1;
            Files.writeString(file,"moreDebugInfo = true\n[other]\nmaxBindingsPerPlayer = 8\n");
            assert AddonConfigFile.read(file).settings().equals(new AddonConfigFile.Settings(true,256,15,20,Set.of(),PreloadMode.WEAK,3,Set.of(),5,15));
            assert !Files.readString(file).contains("maxBindingsPerPlayer = 256"); // Don't append root keys inside a table.
            assert AddonConfigFile.read(directory).settings().equals(AddonConfigFile.DEFAULTS);
            Path blocked=directory.resolve("plain-file");Files.writeString(blocked,"do not replace");
            assert AddonConfigFile.read(blocked.resolve("common.toml")).settings().equals(AddonConfigFile.DEFAULTS);
            assert Files.readString(blocked).equals("do not replace");
            testModuleOptions(file);
            testDynamicIntervals(file);
            testOverloadIncrement(file);
            testOwnership(file);
            testHeightOptions(file);
            testHeightPair(file);
            testLoadingOptions(file);
            testEmergencyOpening(file);
            testEmergencyFall(file);
            testPingOptions(file);
            testCommentLayout(file);
            testPingBlockOptions(file);
            testReload(file);
            System.out.println("PASS config: 1..256 bounds, strict booleans/types, overflow/letters/duplicate keys/broken TOML defaults, original-file preservation, older-config upgrade, I/O fallback, watched reload");
        } finally {
            try (var paths=Files.walk(directory)) {
                for (Path path:paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }
    private static void testModuleOptions(Path file)throws Exception {
        for(int extra:new int[]{0,1,2,9999,10000}) {
            Files.writeString(file,"moduleFuelExtraUses = "+extra+"\n");
            var loaded=AddonConfigFile.read(file);
            assert loaded.failure()==null&&loaded.invalidKeys().isEmpty();
            assert loaded.settings().modules().fuelExtraUses()==extra&&loaded.settings().modules().fuelCost()==1+extra;
        }
        for(String value:List.of("-1","10001","2147483647","18446744073709551618","1.0","true","\"2\"","[]","{}","0x2")) {
            Files.writeString(file,"moreDebugInfo = true\nmoduleFuelExtraUses = "+value+"\n");
            var loaded=AddonConfigFile.read(file);
            assert loaded.failure()==null&&loaded.settings().moreDebugInfo();
            assert loaded.settings().modules().fuelExtraUses()==2&&loaded.settings().modules().fuelCost()==3:value;
            assert loaded.invalidKeys().equals(List.of("moduleFuelExtraUses")):value;
        }
        Files.writeString(file,"# 我的周期\n# 补液周期：游戏运行分钟，整数 1~10080；默认/非法值 20（正常 20 TPS 时一 MC 日）。\nmoduleRefillMinutes = 20\n");
        assert AddonConfigFile.read(file).settings().modules().refillMaxIntervalMinutes()==20;
        String revisedMinutes=Files.readString(file);
        assert revisedMinutes.contains("# 我的周期")&&revisedMinutes.contains("moduleRefillMinutes = 20");
        assert revisedMinutes.contains("默认/非法值 20（正常 20 TPS 时一 MC 日）"):"Existing comments belong to the player";
        assert revisedMinutes.contains("#代偿发射消耗的额外次数;默认发射一次消耗1，填2则计算为1+2=3次。");
        AddonConfigFile.read(file);assert Files.readString(file).equals(revisedMinutes);
        for(int value:new int[]{1,10,100,10000}) {
            Files.writeString(file,"moduleOverloadCapacity = "+value+"\n");assert AddonConfigFile.read(file).settings().modules().overloadCapacity()==value;
        }
        for(String value:List.of("0","-1","10001","true","1.0","\"10\"","18446744073709551626","[]")) {
            Files.writeString(file,"moduleOverloadCapacity = "+value+"\n");assert AddonConfigFile.read(file).settings().modules().overloadCapacity()==10:value;
        }
        for(boolean enabled:new boolean[]{false,true})for(boolean debug:new boolean[]{false,true})for(int added:new int[]{0,1,2}) {
            var options=new cn.zzydd.ricktechnology.addon.config.ModuleOptions(20,0,2,.2,enabled);
            assert options.showRefillNotice(added,debug)==(enabled&&(added>0||debug));
        }
        Files.writeString(file,"# 自定义提示\n# 补液绿字提示：true/false，默认/非法值 true；还须 debug=true 才会显示，0 次也提示。\nmoduleRefillToast = false\n");
        assert !AddonConfigFile.read(file).settings().modules().refillToast();
        String revised=Files.readString(file);
        assert revised.contains("还须 debug=true"):"Do not rewrite an existing comment";
        assert revised.contains("# 自定义提示");
        AddonConfigFile.read(file);assert Files.readString(file).equals(revised);
        for(String values:List.of("moduleRefillMin = 0\nmoduleRefillMax = 0", "moduleRefillMin = 7\nmoduleRefillMax = 7", "moduleRefillMin = 0\nmoduleRefillMax = 1000000")) {
            Files.writeString(file,values+"\nmoduleRefillMinutes = 1\nmoduleRefillToast = false\n");
            var loaded=AddonConfigFile.read(file);assert loaded.invalidKeys().isEmpty()&&loaded.failure()==null;
            assert loaded.settings().modules().periodTicks()==1200L&&!loaded.settings().modules().refillToast();
        }
        Files.writeString(file,"moreDebugInfo = true\nmoduleRefillMin = 3\nmoduleRefillMax = 2\n");
        var pair=AddonConfigFile.read(file);assert pair.settings().modules().refillMin()==0&&pair.settings().modules().refillMax()==2;
        assert pair.invalidKeys().equals(List.of("moduleRefillMin/moduleRefillMax"))&&pair.settings().moreDebugInfo();
        for(String value:List.of("0","-1","10081","1.0","true","\"20\"","18446744073709551636")) {
            Files.writeString(file,"moduleRefillMinutes = "+value+"\n");
            assert AddonConfigFile.read(file).settings().modules().refillMaxIntervalMinutes()==10:value;
        }
        for(String value:List.of("-1","1000001","1.5","true","\"2\"","18446744073709551617")) {
            Files.writeString(file,"moduleRefillMin = "+value+"\nmoduleRefillMax = "+value+"\n");
            var m=AddonConfigFile.read(file).settings().modules();assert m.refillMin()==0&&m.refillMax()==2:value;
        }
        for(String value:List.of("0","0.2","50","5e-1")) {
            Files.writeString(file,"antiCrushAncientCityChance = "+value+"\n");var loaded=AddonConfigFile.read(file);
            assert loaded.invalidKeys().isEmpty()&&loaded.settings().modules().ancientCityChancePercent()==Double.parseDouble(value):value;
        }
        for(String value:List.of("-0.1","50.01","51","nan","inf","true","\"0.2\"","[]","18446744073709551616")) {
            Files.writeString(file,"antiCrushAncientCityChance = "+value+"\n");var loaded=AddonConfigFile.read(file);
            assert loaded.settings().modules().ancientCityChancePercent()==1&&!loaded.invalidKeys().isEmpty():value;
        }
        for(String value:List.of("1","\"false\"","[]")) {
            Files.writeString(file,"moduleRefillToast = "+value+"\n");assert AddonConfigFile.read(file).settings().modules().refillToast();
        }
        Files.writeString(file,"# keep old options\nmoreDebugInfo = true\npingTeleportSeconds = 900\n");
        var upgraded=AddonConfigFile.read(file);String written=Files.readString(file);
        assert upgraded.settings().modules().equals(cn.zzydd.ricktechnology.addon.config.ModuleOptions.DEFAULTS);
        assert written.contains("moduleRefillToast = true")&&written.contains("moduleRefillMaxIntervalMinutes = 10.0");
        assert written.contains("moduleFuelExtraUses = 2")&&upgraded.settings().modules().periodTicks()==12000;
        AddonConfigFile.read(file);assert written.equals(Files.readString(file));
        System.out.println("PASS module config: migrated custom maximum, extra fuel uses 0/1/2/10000 and strict fallbacks; count ranges/equal bounds/inverted pair, percent 0/0.2/50, overflow/wrong types, toast fallback and idempotent old-config grouping");
    }
    private static void testDynamicIntervals(Path file)throws Exception {
        String min=AddonConfigFile.INTERVAL_MIN_KEY,max=AddonConfigFile.INTERVAL_MAX_KEY;
        var defaults=ModuleOptions.DEFAULTS;
        assert !defaults.fixedInterval()&&defaults.periodTicks()==12000;
        for(int[] sample:new int[][]{{0,600},{25,1313},{50,3450},{75,7013},{100,12000}})
            assert defaults.periodTicks(sample[0])==sample[1]:Arrays.toString(sample);
        for(int bucket=1;bucket<=100;bucket++)assert defaults.periodTicks(bucket)>=defaults.periodTicks(bucket-1);
        var halfTick=new ModuleOptions(.1,.125,0,2,1,true);
        assert halfTick.periodTicks(0)==120&&halfTick.periodTicks(50)==128&&halfTick.periodTicks(100)==150:
            "50% interpolates to 127.5 ticks, rounded upward";
        var maximum=new ModuleOptions(.1,10080,0,2,1,true);
        assert maximum.periodTicks(0)==120&&maximum.periodTicks(50)==3024090&&maximum.periodTicks(100)==12096000;
        for(double minutes:new double[]{.1,.12345,1,10,10080}){
            Files.writeString(file,min+" = "+minutes+"\n"+max+" = "+minutes+"\n");
            var result=AddonConfigFile.read(file);var options=result.settings().modules();
            assert result.failure()==null&&result.invalidKeys().isEmpty():minutes;
            assert options.fixedInterval()&&options.periodTicks()==Math.round(minutes*1200):minutes;
            for(int bucket=0;bucket<=100;bucket++)assert options.periodTicks(bucket)==options.periodTicks();
            String once=Files.readString(file);assert AddonConfigFile.read(file).settings().equals(result.settings());
            assert Files.readString(file).equals(once);
        }
        var old=new ModuleOptions(7,0,2,1,true);
        assert old.fixedInterval()&&old.periodTicks(0)==8400&&old.periodTicks(100)==8400;
        for(String value:List.of("0.1","1","1.23456","1e1","1_000.5","10080")){
            Files.writeString(file,min+" = 0.1\n"+max+" = "+value+"\n");var result=AddonConfigFile.read(file);
            assert result.failure()==null&&result.invalidKeys().isEmpty():value;
            assert result.settings().modules().periodTicks()==Math.round(Double.parseDouble(value.replace("_",""))*1200):value;
        }
        for(String key:List.of(min,max))for(String value:List.of("0","-1","0.09999999999999999999","10080.0000000000000001","10081","nan","inf","-inf","1e309","1e-999","true","\"2\"","[]","{}","0x2","18446744073709551618")){
            Files.writeString(file,"moreDebugInfo = true\n"+key+" = "+value+"\n");var result=AddonConfigFile.read(file);
            assert result.failure()==null&&result.settings().moreDebugInfo():key+"="+value;
            assert result.invalidKeys().equals(List.of(key)):key+"="+value+result.invalidKeys();
            assert result.settings().modules().equals(defaults):key+"="+value;
            assert Files.readString(file).contains(key+" = "+value):"Preserve invalid user input";
        }
        Files.writeString(file,min+" = 8.0\n"+max+" = 2.0\n");var inverted=AddonConfigFile.read(file);
        assert inverted.invalidKeys().equals(List.of(AddonConfigFile.INTERVAL_PAIR_KEY));
        assert inverted.settings().modules().equals(defaults);
        for(String newline:List.of("\n","\r\n"))for(String bom:List.of("","\ufeff")){
            String original=bom+"# 我的周期"+newline+"'moduleRefillMinutes' = 20 # 原注释"+newline+"pingTeleportSeconds = 7"+newline;
            Files.writeString(file,original);var result=AddonConfigFile.read(file);String migrated=Files.readString(file);
            assert result.failure()==null&&result.invalidKeys().isEmpty();
            assert result.settings().modules().refillMinIntervalMinutes()==.5&&result.settings().modules().refillMaxIntervalMinutes()==20;
            assert migrated.startsWith(bom)&&migrated.contains("# 我的周期"+newline)&&migrated.contains("# 原注释")&&migrated.contains(max+" = 20.0");
            assert !migrated.contains(newline+"'moduleRefillMinutes' =");
            if(newline.equals("\r\n"))assert !migrated.replace("\r\n","").contains("\n");
            assert AddonConfigFile.read(file).settings().equals(result.settings());assert Files.readString(file).equals(migrated);
        }
        Files.writeString(file,"moduleRefillMinutes = 20\n"+min+" = 2.0\n"+max+" = 3.0\n");
        var preferred=AddonConfigFile.read(file).settings().modules();
        assert preferred.refillMinIntervalMinutes()==2&&preferred.refillMaxIntervalMinutes()==3;
        for(String legacy:List.of("1","10080","+20","1_000")){
            Files.writeString(file,"moduleRefillMinutes = "+legacy+"\n"+min+" = 0.1\n");
            var result=AddonConfigFile.read(file);var options=result.settings().modules();
            assert result.failure()==null&&result.invalidKeys().isEmpty():legacy;
            assert options.refillMinIntervalMinutes()==.1&&options.refillMaxIntervalMinutes()==Integer.parseInt(legacy.replace("_",""));
            String once=Files.readString(file);assert AddonConfigFile.read(file).settings().equals(result.settings());
            assert Files.readString(file).equals(once):"Migration must stop interpreting the retired legacy value";
        }
        Files.writeString(file,"moduleRefillMinutes = 20\n"+max+" = \"bad\"\n");var explicitBad=AddonConfigFile.read(file);
        assert explicitBad.settings().modules().equals(defaults)&&explicitBad.invalidKeys().equals(List.of(max));
        for(String oldValue:List.of("0","10081","1.5","true","\"20\"","18446744073709551636")){
            Files.writeString(file,"moduleRefillMinutes = "+oldValue+"\n");var result=AddonConfigFile.read(file);
            assert result.failure()==null&&result.invalidKeys().equals(List.of("moduleRefillMinutes")):oldValue;
            assert result.settings().modules().equals(defaults):oldValue;
        }
        String fake="custom = \"\"\"\nmoduleRefillMinutes = 30\n"+max+" = 40\n\"\"\"\n";
        Files.writeString(file,fake+"# "+max+" = 50\n");assert AddonConfigFile.read(file).settings().modules().equals(defaults);
        assert Files.readString(file).startsWith(fake);
        for(String quote:List.of("\"\"\"","'''")){
            String misleading="custom = "+quote+"\nmoduleRefillMinutes = 999\n"+min+" = 70\n"+max+" = 80\n"+quote+"\n";
            Files.writeString(file,misleading+"\"moduleRefillMinutes\" = 12 # real legacy root key\n");
            var result=AddonConfigFile.read(file);String migrated=Files.readString(file);
            assert result.failure()==null&&result.invalidKeys().isEmpty():quote;
            assert result.settings().modules().refillMinIntervalMinutes()==.5&&result.settings().modules().refillMaxIntervalMinutes()==12;
            assert migrated.startsWith(misleading)&&!migrated.contains("\n\"moduleRefillMinutes\" = 12");
            assert migrated.contains(max+" = 12.0");
            assert AddonConfigFile.read(file).settings().equals(result.settings())&&Files.readString(file).equals(migrated);
        }
        String nested="moduleRefillMinutes = 20\n[other]\n"+max+" = 5\n";
        Files.writeString(file,nested);var nestedResult=AddonConfigFile.read(file);
        assert nestedResult.settings().modules().refillMaxIntervalMinutes()==20;
        assert "non_flat_file_preserved".equals(nestedResult.rewriteIssue())&&Files.readString(file).equals(nested);
        var rewrite=AddonConfigFile.class.getDeclaredMethod("rewriteIfUnchanged",Path.class,String.class,String.class);rewrite.setAccessible(true);
        Files.writeString(file,"newer editor contents\n");
        assert Boolean.FALSE.equals(rewrite.invoke(null,file,"older contents\n","do not write\n"));
        assert Files.readString(file).equals("newer editor contents\n");
        try(var files=Files.list(file.getParent())){assert files.noneMatch(p->p.getFileName().toString().startsWith(".rtaddon-config-"));}
        System.out.println("PASS dynamic interval config: shared 101-bucket square table, nearest-tick quantization, 0.1..10080 decimal bounds, fixed legacy constructors, exact overflow checks, paired defaults, old max migration/new priority, BOM/CRLF/comments/fake keys, idempotence and concurrent-edit protection");
    }
    private static void testOverloadIncrement(Path file)throws Exception {
        String key="moduleOverloadCapacityPerLevel";
        var cases=new LinkedHashMap<String,Integer>();
        cases.put("0",0);cases.put("2",2);cases.put("114514",114514);cases.put("114515",114514);
        cases.put("-1",0);cases.put("-0.9",0);cases.put("0.99",0);cases.put("1.99",1);
        cases.put("114513.99",114513);cases.put("114514.99",114514);
        cases.put("2.99e1",29);cases.put("1_000.99",1000);
        cases.put("18446744073709551618",114514);cases.put("-18446744073709551618",0);
        cases.put("1e309",114514);cases.put("-1e309",0);
        for(var entry:cases.entrySet()){
            String original="# 玩家增量\nmoreDebugInfo = true\n"+key+" = "+entry.getKey()+"\n";
            Files.writeString(file,original);var result=AddonConfigFile.read(file);
            assert result.failure()==null&&result.invalidKeys().isEmpty():entry;
            assert result.settings().moreDebugInfo()&&result.settings().modules().overloadCapacityPerLevel()==entry.getValue():entry;
            assert Files.readString(file).contains(key+" = "+entry.getKey()+"\n"):"Preserve user's exact spelling";
        }
        for(String invalid:List.of("true","false","\"2\"","[]","{}","nan","inf","-inf","0x2")){
            Files.writeString(file,"moreDebugInfo = true\n"+key+" = "+invalid+"\n");var result=AddonConfigFile.read(file);
            assert result.failure()==null&&result.settings().moreDebugInfo():invalid;
            assert result.settings().modules().overloadCapacityPerLevel()==2:invalid;
            assert result.invalidKeys().equals(List.of(key)):invalid;
        }
        Files.delete(file);AddonConfigFile.read(file);String fresh=Files.readString(file);
        assert fresh.contains("#每次升级增加x次超载容量\n");
        assert fresh.contains("antiCrushAncientCityChance = 1");
        assert fresh.contains("默认/非法值 1");
        for(String newline:List.of("\n","\r\n"))for(String bom:List.of("","\ufeff")){
            String old=bom+"# 用户基础容量\nmoduleOverloadCapacity = 31\n\n# 自定义概率\nantiCrushAncientCityChance = 0.37\n";
            old=old.replace("\n",newline);Files.writeString(file,old);
            var result=AddonConfigFile.read(file);String upgraded=Files.readString(file);
            assert result.settings().modules().overloadCapacity()==31&&result.settings().modules().ancientCityChancePercent()==.37;
            int capacity=upgraded.indexOf("moduleOverloadCapacity = 31"),increment=upgraded.indexOf(key+" = 2"),chance=upgraded.indexOf("antiCrushAncientCityChance = 0.37");
            assert capacity>=0&&increment>capacity&&increment<chance:"Increment must be inserted near overload, never at end";
            assert upgraded.startsWith(bom)&&upgraded.contains("# 用户基础容量"+newline+"moduleOverloadCapacity = 31")
                &&upgraded.contains("# 自定义概率"+newline):"Generated refund block may move above capacity; custom comments remain attached";
            if(newline.equals("\r\n"))assert !upgraded.replace("\r\n","").contains("\n");
            AddonConfigFile.read(file);assert upgraded.equals(Files.readString(file));
        }
        Files.writeString(file,"moduleOverloadCapacityPerLevel = broken");
        assert AddonConfigFile.read(file).settings().modules().overloadCapacityPerLevel()==2;
        assert Files.readString(file).equals("moduleOverloadCapacityPerLevel = broken");
        System.out.println("PASS overload increment config: 0..114514 clamp, decimal truncation, giant/negative/exponent/underscore numbers, invalid fallback2; ancient chance default/fallback1 and retained decimals; adjacent insertion/newline/BOM/idempotence");
    }
    private static void testEmergencyFall(Path file)throws Exception {
        for(String value:List.of("15","16","128","500","2147483647")) {
            Files.writeString(file,"emergencyFallMinHeight = "+value+"\n");
            var result=AddonConfigFile.read(file);
            assert result.failure()==null&&result.invalidKeys().isEmpty();
            assert result.settings().emergencyFallMinHeight()==Integer.parseInt(value);
        }
        for(String bad:List.of("0","1","14","-15","2147483648","18446744073709551631",
                "15.0","0x10","true","\"15\"","[]","{}")) {
            Files.writeString(file,"moreDebugInfo = true\nemergencyFallMinHeight = "+bad+"\n");
            var result=AddonConfigFile.read(file);
            assert result.failure()==null&&result.settings().moreDebugInfo();
            assert result.settings().emergencyFallMinHeight()==15:bad;
            assert result.invalidKeys().equals(List.of("emergencyFallMinHeight")):bad;
            assert Files.readString(file).contains("emergencyFallMinHeight = "+bad);
        }
        Files.writeString(file,"# 自定义\nemergencyOpenTicks = 1\n");
        var result=AddonConfigFile.read(file);String upgraded=Files.readString(file);
        assert result.settings().emergencyOpenTicks()==1&&result.settings().emergencyFallMinHeight()==15;
        assert upgraded.contains("emergencyFallMinHeight = 15")&&upgraded.contains("# 自定义");
        AddonConfigFile.read(file);assert Files.readString(file).equals(upgraded);
        System.out.println("PASS fall height config: minimum/default 15, larger decimal values, invalid type/range/overflow fallback, existing animation preserved, idempotent upgrade");
    }
    private static void testEmergencyOpening(Path file)throws Exception {
        for(int ticks=1;ticks<=5;ticks++) {
            Files.writeString(file,"moreDebugInfo = true\nemergencyOpenTicks = "+ticks+"\n");
            var result=AddonConfigFile.read(file);
            assert result.failure()==null&&result.invalidKeys().isEmpty();
            assert result.settings().emergencyOpenTicks()==ticks;
        }
        for(String bad:List.of("0","-1","6","15","200","2147483648","18446744073709551617",
                "0x3","3.0","true","\"3\"","\"abc\"","[]","{}")) {
            Files.writeString(file,"moreDebugInfo = true\nemergencyOpenTicks = "+bad+"\n");
            var result=AddonConfigFile.read(file);
            assert result.failure()==null&&result.settings().moreDebugInfo();
            assert result.settings().emergencyOpenTicks()==5:bad;
            assert result.invalidKeys().equals(List.of("emergencyOpenTicks")):bad;
            assert Files.readString(file).contains("emergencyOpenTicks = "+bad):"Do not overwrite user input";
        }
        Files.writeString(file,"# 保留设置\nmoreDebugInfo = false\npingTeleportSeconds = 900\n");
        var upgraded=AddonConfigFile.read(file);
        assert upgraded.settings().emergencyOpenTicks()==5&&upgraded.settings().pingTeleportSeconds()==900;
        String text=Files.readString(file);
        assert text.contains("emergencyOpenTicks = 5")&&text.contains("# 保留设置");
        AddonConfigFile.read(file);assert Files.readString(file).equals(text);
        Files.writeString(file,"emergencyOpenTicks = oops\n");
        assert AddonConfigFile.read(file).settings().equals(AddonConfigFile.DEFAULTS);
        assert Files.readString(file).equals("emergencyOpenTicks = oops\n");
        System.out.println("PASS emergency animation config: default 5, 1..5, invalid type/range/overflow fallback, malformed file preserved, idempotent old-config upgrade");
    }
    private static void testPingOptions(Path file)throws Exception {
        for(int seconds:new int[]{1,3,60,120,121,899,900}) {
            Files.writeString(file,"pingTeleportSeconds = "+seconds+"\n");
            var result=AddonConfigFile.read(file);
            assert result.failure()==null&&result.invalidKeys().isEmpty();
            assert result.settings().pingTeleportSeconds()==seconds;
            String upgraded=Files.readString(file);AddonConfigFile.read(file);
            assert Files.readString(file).equals(upgraded);
        }
        for(String bad:List.of("0","-1","901","1.5","true","\"900\"","\"max\"","[]","{}","18446744073709551619","9223372036854775808")) {
            Files.writeString(file,"moreDebugInfo = true\npingTeleportSeconds = "+bad+"\n");
            var result=AddonConfigFile.read(file);
            assert result.settings().moreDebugInfo()&&result.settings().pingTeleportSeconds()==3:bad;
            assert result.invalidKeys().equals(List.of("pingTeleportSeconds")):bad;
        }
        Files.writeString(file,"pingTeleportSeconds = broken");
        assert AddonConfigFile.read(file).settings().equals(AddonConfigFile.DEFAULTS);
        System.out.println("PASS ping config: 1..900 seconds, default 3, wrong types/overflow/invalid TOML, duplicate-free upgrade");
    }
    private static void testLoadingOptions(Path file) throws Exception {
        for(var option:Map.of("\"弱加载\"",PreloadMode.WEAK,"\"weak\"",PreloadMode.WEAK,
                "\"强加载\"",PreloadMode.STRONG,"\"strong\"",PreloadMode.STRONG,
                "false",PreloadMode.OFF,"\"false\"",PreloadMode.OFF).entrySet()) {
            Files.writeString(file,"moreDebugInfo = true\nemergencyChunkLoading = "+option.getKey()+"\n");
            var loaded=AddonConfigFile.read(file);
            assert loaded.failure()==null&&loaded.invalidKeys().isEmpty();
            assert loaded.settings().emergencyChunkLoading()==option.getValue();
            assert AddonConfigFile.read(file).settings().equals(loaded.settings());
        }
        for(String invalid:List.of("true","1","-1","1.0","[]","{}","\"off\"","\"STRONG\"","\"其他\"","\"\"")) {
            Files.writeString(file,"moreDebugInfo = true\nemergencyChunkLoading = "+invalid+"\n");
            var loaded=AddonConfigFile.read(file);
            assert loaded.settings().emergencyChunkLoading()==PreloadMode.WEAK;
            assert loaded.invalidKeys().equals(List.of("emergencyChunkLoading"));
        }
        Files.writeString(file,"emergencyChunkLoading = 弱加载\n");
        assert AddonConfigFile.read(file).settings().equals(AddonConfigFile.DEFAULTS);
        assert PreloadMode.WEAK.distance()==0&&!PreloadMode.WEAK.ticking();
        assert PreloadMode.STRONG.distance()==2&&PreloadMode.STRONG.ticking();
        System.out.println("PASS loading config: strong/weak/false, invalid types and names default weak, malformed TOML safe defaults, duplicate-free upgrade");
    }
    private static void testPingBlockOptions(Path file)throws Exception {
        Files.writeString(file,"moreDebugInfo = true\npingBlockedBlocks = \"water minecraft:stone minecraft:lava minecraft:stone modid:danger BAD:ID\"\n");
        var result=AddonConfigFile.read(file);
        assert result.failure()==null&&result.settings().moreDebugInfo();
        assert result.settings().pingBlockedBlocks().equals(Set.of("minecraft:water","minecraft:stone","modid:danger"));
        assert result.invalidKeys().equals(List.of("pingBlockedBlocks:BAD:ID"));
        String upgraded=Files.readString(file);AddonConfigFile.read(file);assert Files.readString(file).equals(upgraded);
        for(String invalid:List.of("15","false","[]","{}","\""+"stone ".repeat(257)+"\"","\""+"a".repeat(8193)+"\"")) {
            Files.writeString(file,"moreDebugInfo = true\npingTeleportSeconds = 7\npingBlockedBlocks = "+invalid+"\n");
            var read=AddonConfigFile.read(file);
            assert read.failure()==null&&read.settings().pingBlockedBlocks().isEmpty();
            assert read.settings().moreDebugInfo()&&read.settings().pingTeleportSeconds()==7;
            assert read.invalidKeys().equals(List.of("pingBlockedBlocks"));
        }
        Files.writeString(file,"pingBlockedBlocks = \"air cave_air void_air\"\n");
        assert AddonConfigFile.read(file).settings().pingBlockedBlocks().equals(Set.of("minecraft:void_air"));
        for(String prefix:List.of("","minecraft:")) {
            String assignment="pingBlockedBlocks = \""+prefix+"air "+prefix+"cave_air "+prefix+"void_air water stone\"\n";
            Files.writeString(file,assignment);var loaded=AddonConfigFile.read(file);
            assert loaded.failure()==null&&loaded.invalidKeys().isEmpty();
            assert loaded.settings().pingBlockedBlocks().equals(Set.of("minecraft:void_air","minecraft:water","minecraft:stone"));
            assert Files.readString(file).contains(assignment):"Ignored locked air must not overwrite a player's setting text";
        }
        Files.writeString(file,"pingBlockedBlocks = \"air cave_air\"\n");
        assert AddonConfigFile.read(file).settings().pingBlockedBlocks().isEmpty();
        Files.writeString(file,"# old flat config\nmoreDebugInfo = false\npingTeleportSeconds = 3\n");
        AddonConfigFile.read(file);String expanded=Files.readString(file);
        assert expanded.contains("pingBlockedBlocks = \"\"")&&expanded.contains("熔岩（含流动熔岩）内置锁死");
        AddonConfigFile.read(file);assert Files.readString(file).equals(expanded);
        Files.writeString(file,"pingBlockedBlocks = water\n");assert AddonConfigFile.read(file).settings().equals(AddonConfigFile.DEFAULTS);
        System.out.println("PASS ping blacklist config: locked lava and allowed air/cave-air, void-air opt-in only, bare/full IDs, player text retained, water retained, types/limits/malformed TOML defaults, duplicate-free upgrade");
    }
    private static void testOwnership(Path file)throws Exception{
        // Never insert root defaults into an array of tables or an inline table.
        for(String extra:List.of("[[custom]]\na = 1\n","custom = [{ a = 1 }]\n","[custom]\na = 1\n")){
            String input="moreDebugInfo = true\n"+extra;
            Files.writeString(file,input);
            for(int i=0;i<3;i++){
                var result=AddonConfigFile.read(file);
                assert result.failure()==null&&result.settings().moreDebugInfo();
                assert Files.readString(file).equals(input);
            }
        }
        String extra="custom-extra = 9\n";
        Files.writeString(file,"parallelNetherBridgeWidth = 51 # keep this note\n"+extra);
        var loaded=AddonConfigFile.read(file);
        assert loaded.failure()==null&&loaded.rewriteIssue()==null;
        String revised=Files.readString(file);
        assert !revised.contains("parallelNetherBridgeWidth = 51")&&revised.contains(extra)&&revised.contains("# keep this note");
        assert AddonConfigFile.read(file).failure()==null&&Files.readString(file).equals(revised);
    }
    private static void testHeightOptions(Path file) throws Exception {
        Files.writeString(file,"moreDebugInfo = true\nySearchMaxAttempts = 128\nySearchMaxTicks = 200\nySafeBlocks = \"cobblestone minecraft:water minecraft:air minecraft:lava modid:floor modid:floor BAD:ID\"\n");
        var loaded=AddonConfigFile.read(file);
        assert loaded.settings().ySearchMaxAttempts()==128&&loaded.settings().ySearchMaxTicks()==200;
        assert loaded.settings().ySafeBlocks().equals(Set.of("minecraft:cobblestone","modid:floor"));
        assert loaded.invalidKeys().contains("ySafeBlocks:BAD:ID");
        assert AddonConfigFile.read(file).failure()==null : "Upgrade must not append duplicate keys";
        for(String invalid:List.of("0","-5","201","18446744073709551617","\"15\"","true","4.5")) {
            Files.writeString(file,"ySearchMaxAttempts = "+invalid+"\nySearchMaxTicks = "+invalid+"\nySafeBlocks = 17\n");
            var settings=AddonConfigFile.read(file).settings();
            assert settings.ySearchMaxAttempts()==15&&settings.ySearchMaxTicks()==20&&settings.ySafeBlocks().isEmpty():invalid;
        }
        Files.writeString(file,"ySafeBlocks = \""+"stone ".repeat(257)+"\"\n");
        assert AddonConfigFile.read(file).settings().ySafeBlocks().isEmpty();
        Files.writeString(file,"ySafeBlocks = \""+"a".repeat(8193)+"\"\n");
        assert AddonConfigFile.read(file).settings().ySafeBlocks().isEmpty();
        Files.writeString(file,"moreDebugInfo = true\nySearchMaxAttempts = 8\n");
        AddonConfigFile.read(file);
        assert AddonConfigFile.read(file).settings().ySearchMaxAttempts()==8;
        System.out.println("PASS Y config: bounded attempts/ticks, malformed types and overflow, ID normalization, locked air/water, lava excluded, token/length limits, duplicate-free upgrade");
    }
    private static void testReload(Path file) throws Exception {
        Files.writeString(file,"moreDebugInfo = true\nmaxBindingsPerPlayer = 10\n");
        var bad=new CompletableFuture<AddonConfigFile.Settings>();
        var good=new CompletableFuture<AddonConfigFile.Settings>();
        try (var watcher=new ConfigWatcher(file,() -> {
                var result=AddonConfigFile.read(file);
                if (result.failure()!=null) bad.complete(result.settings());
                if (result.settings().maxBindingsPerPlayer()==3) good.complete(result.settings());
            },error -> { bad.completeExceptionally(error);good.completeExceptionally(error); })) {
            Files.writeString(file,"moreDebugInfo = not_a_boolean");
            assert bad.get(10,TimeUnit.SECONDS).equals(AddonConfigFile.DEFAULTS);
            Path replacement=file.resolveSibling("editor-save.tmp");
            Files.writeString(replacement,"moreDebugInfo = true\nmaxBindingsPerPlayer = 3\n");
            Files.move(replacement,file,StandardCopyOption.REPLACE_EXISTING);
            assert good.get(10,TimeUnit.SECONDS).equals(new AddonConfigFile.Settings(true,3,15,20,Set.of(),PreloadMode.WEAK,3,Set.of(),5,15));
        }
    }
    private static void testHeightPair(Path file) throws Exception {
        for (int[] pair:new int[][]{{1,1},{16,1},{35,20},{128,113},{128,200},{1,200},{15,20}}) {
            Files.writeString(file,"ySearchMaxAttempts = "+pair[0]+"\nySearchMaxTicks = "+pair[1]+"\n");
            var result=AddonConfigFile.read(file);
            assert result.failure()==null&&result.invalidKeys().isEmpty():Arrays.toString(pair);
            assert result.settings().ySearchMaxAttempts()==pair[0]&&result.settings().ySearchMaxTicks()==pair[1];
        }
        for (int[] pair:new int[][]{{17,1},{36,20},{128,1},{128,112}}) {
            String original="# 玩家注释\nmoreDebugInfo = true\nmaxBindingsPerPlayer = 7\npingTeleportSeconds = 120\n"
                +"ySearchMaxAttempts = "+pair[0]+"\nySearchMaxTicks = "+pair[1]+"\n";
            Files.writeString(file,original);
            var result=AddonConfigFile.read(file);
            assert result.failure()==null&&result.invalidKeys().equals(List.of(AddonConfigFile.HEIGHT_PAIR_KEY));
            assert result.settings().ySearchMaxAttempts()==15&&result.settings().ySearchMaxTicks()==20;
            assert result.settings().moreDebugInfo()&&result.settings().maxBindingsPerPlayer()==7&&result.settings().pingTeleportSeconds()==120;
            String upgraded=Files.readString(file);
            for(String line:original.split("\n"))assert upgraded.contains(line+"\n"):"Do not replace player values or custom comments";
            assert upgraded.contains("“释放票据”是指撤销本附属维持区块加载的请求。");
            assert AddonConfigFile.read(file).settings().equals(result.settings());
            assert Files.readString(file).equals(upgraded):"Notes must not repeat on reload";
        }
        Files.writeString(file,"ySearchMaxAttempts = 128\n"); // Missing ticks become 20 before the pair check.
        assert AddonConfigFile.read(file).settings().ySearchMaxAttempts()==15;
        Files.writeString(file,"ySearchMaxAttempts = 128\nySearchMaxTicks = \"1\"\n");
        var invalid=AddonConfigFile.read(file);
        assert invalid.settings().ySearchMaxAttempts()==15&&invalid.settings().ySearchMaxTicks()==20;
        assert invalid.invalidKeys().equals(List.of("ySearchMaxTicks",AddonConfigFile.HEIGHT_PAIR_KEY));
        System.out.println("PASS Y config coupling: attempts <= ticks + 15, boundary/excess, 128 attempts with 1 tick defaults both, large budgets allowed, other settings preserved, idempotent comment upgrade");
    }
    private static void testDebugMigration(Path file)throws Exception {
        for (String old : List.of("debug", "\"debug\"", "'debug'")) {
            String source="\ufeff# 自定义\r\n"+old+"  =  true  # old value\r\n";
            Files.writeString(file, source);
            var result=AddonConfigFile.read(file);
            assert result.settings().moreDebugInfo() && result.rewriteIssue()==null;
            String once=Files.readString(file);
            assert once.startsWith("\ufeff# 自定义\r\n"+old.replace("debug","moreDebugInfo")+"  =  true  # old value\r\n");
            assert AddonConfigFile.read(file).settings().moreDebugInfo() && Files.readString(file).equals(once);
        }
        for (String value:List.of("false","7")) {
            Files.writeString(file,"debug = true # old\nmoreDebugInfo = "+value+" # new\n");
            var result=AddonConfigFile.read(file);
            assert !result.settings().moreDebugInfo() && result.rewriteIssue()==null;
            assert result.invalidKeys().contains("moreDebugInfo")==value.equals("7");
            String text=Files.readString(file);
            assert !text.contains("\ndebug =") && text.contains("# old") && text.contains("# new");
            assert !AddonConfigFile.read(file).settings().moreDebugInfo() && Files.readString(file).equals(text);
        }
        String table="debug = true\n[foreign]\nmoreDebugInfo = false\n";
        Files.writeString(file,table);
        assert AddonConfigFile.read(file).settings().moreDebugInfo() && Files.readString(file).equals(table);
        String literal="note = \"\"\"\ndebug = true\n\"\"\"\n";
        Files.writeString(file,literal);
        assert !AddonConfigFile.read(file).settings().moreDebugInfo() && Files.readString(file).contains(literal);
        System.out.println("PASS moreDebugInfo migration: quoted keys, BOM/CRLF, comments, repeated loads, invalid and conflicting keys, foreign tables and multiline literals");
    }
    private static void testCommentLayout(Path file)throws Exception {
        Files.delete(file);AddonConfigFile.read(file);
        String fresh=Files.readString(file);
        assert fresh.contains("#Y轴搜索总开关\nySearchEnabled = true");
        assert fresh.contains("ySearchMaxDistance = 256");
        for(String value:List.of("0","1025","2.5","false","1","1024","37")) {
            Files.writeString(file,"ySearchMaxDistance = "+value+"\n");
            int expected=switch(value){case "1"->1;case "1024"->1024;case "37"->37;default->256;};
            assert AddonConfigFile.read(file).settings().ySearchMaxDistance()==expected;
        }
        assert fresh.contains("#Y 轴修正的额外出口精查次数上限，整数 1~128，默认 15。原坐标和快速排除的封闭层不计。\nySearchMaxAttempts = 15");
        assert fresh.contains("#Y 轴修正的最大 tick 预算，整数 1~200，默认 20。另有单次 12 毫秒保护，提前截止回退原坐标。\nySearchMaxTicks = 20");
        assert fresh.contains("最多比 ySearchMaxTicks 大 15");
        assert fresh.contains("moduleRefillMaxIntervalMinutes = 10.0")&&fresh.contains("pingTeleportSeconds = 3");
        assert !fresh.contains("# 1.2.")&&!fresh.contains("预算 1 tick 时");
        for(String newline:List.of("\n","\r\n"))for(String bom:List.of("","\ufeff")) {
            String original=bom+fresh.replace("# Rick Technology Addon - 本地配置","# 玩家旧注释 1.2.4")
                .replace("moduleRefillMaxIntervalMinutes = 10.0","moduleRefillMaxIntervalMinutes = 20.0")
                .replace("pingTeleportSeconds = 3","pingTeleportSeconds = 6")
                .replace("ySearchEnabled = true","ySearchEnabled = false").replace("\n",newline);
            Files.writeString(file,original);
            var result=AddonConfigFile.read(file);
            assert result.settings().modules().refillMaxIntervalMinutes()==20&&result.settings().pingTeleportSeconds()==6;
            assert !result.settings().ySearchEnabled();
            assert Files.readString(file).equals(original):"Complete old config must be byte-preserved";
            String old=original.replace("#Y轴搜索总开关"+newline+"ySearchEnabled = false"+newline,"");
            Files.writeString(file,old);
            assert AddonConfigFile.read(file).settings().ySearchEnabled();
            String upgraded=Files.readString(file);
            assert upgraded.contains("#Y轴搜索总开关"+newline+"ySearchEnabled = true"+newline);
            AddonConfigFile.read(file);assert Files.readString(file).equals(upgraded);
        }
        String quoted="custom = \"\"\"\n#Y轴搜索总开关\nySearchEnabled = false\n\"\"\"\n";
        Files.writeString(file,quoted);assert AddonConfigFile.read(file).settings().ySearchEnabled();
        assert Files.readString(file).startsWith(quoted);
        for(String value:List.of("true","false","1","0","\"false\"","[]","{}","\"abc\"")) {
            Files.writeString(file,"ySearchEnabled = "+value+"\n");
            var loaded=AddonConfigFile.read(file);
            assert loaded.settings().ySearchEnabled()==!value.equals("false"):value;
            assert loaded.invalidKeys().isEmpty()==List.of("true","false").contains(value):value;
        }
        Files.writeString(file,"broken = [");AddonConfigFile.read(file);assert Files.readString(file).equals("broken = [");
        System.out.println("PASS config comments/switch: concise first-install defaults, Y enable/disable/invalid fallback, existing values/comments/newlines/BOM byte-preserved, missing options inserted into related groups, multiline strings and broken-file safety");
    }
}
