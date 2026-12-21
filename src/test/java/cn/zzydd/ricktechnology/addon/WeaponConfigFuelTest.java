package cn.zzydd.ricktechnology.addon;

import cn.zzydd.ricktechnology.addon.config.*;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidMeter;
import java.nio.file.*;

/** Config and pure billing contract; transformed ItemStack coverage is in PortalFluidBillingIntegrationTest. */
public final class WeaponConfigFuelTest {
    public static void main(String[] args)throws Exception{
        laserCosts();config();balanceConfig();laserLinkage();pressureConfig();armorConfig();meter();
        System.out.println("PASS weapon options: reference laser percentage-point linkage and preserved config text, exact 80% costs for default/custom multipliers and bounded stages, 0..100 pressure/1..1200 hit bounds, strict armor flag, boss clamp/stages/IDs, legacy extension, fractional fuel carry and failed-charge immutability");
    }
    private static void laserCosts(){
        var w=WeaponOptions.DEFAULTS;
        double[] expected={.05984,.061952,.064064,.066176,.068288,.0704,.072512};
        for(int stage=0;stage<expected.length;stage++){
            near(w.laserFluidCostForStage(stage),expected[stage]);
            double oldCost=w.singleFluidCost()/w.singleIntervalTicks()*w.laserFluidMultiplier()*(.85+.03*stage);
            near(w.laserFluidCostForStage(stage)/oldCost,.8);
            if(stage>0)assert w.laserFluidCostForStage(stage)>w.laserFluidCostForStage(stage-1);
        }
        near(w.laserFluidCostForStage(-1),.05984);near(w.laserFluidCostForStage(7),.072512);
        near(w.laserFluidCostForStage(Integer.MAX_VALUE),.072512);
        var fractionPriced = new WeaponOptions(.3,.3,.5,.2,1.1,.4,WeaponOptions.BUILTIN_BOSSES,2,20,6);
        assert fractionPriced.projectileFluidCost(false) == 1 : "Single projectile uses one whole charge";
        assert fractionPriced.projectileFluidCost(true) == 2 : "Blast rounds its total 0.3 x 4 price once";
        near(fractionPriced.laserFluidCostForStage(0), .02244);
        var custom=new WeaponOptions(.3,2,.51,.2,2.2,.4,WeaponOptions.BUILTIN_BOSSES,2,1,100);
        assert custom.singleIntervalTicks()==11;
        near(custom.laserFluidCostForStage(0),.272);
        near(custom.laserFluidCostForStage(6),.3296);
        near(custom.laserFluidCostForStage(100),1.232);
        near(custom.laserFluidCostForStage(101),1.232);
        near(custom.laserDamageForStage(100),1);near(custom.bossLaserDamageForStage(100),1);
        custom=new WeaponOptions(.3,.1,60,.2,.1,.4,WeaponOptions.BUILTIN_BOSSES,2,1200,0);
        near(custom.laserFluidCostForStage(99),.000005666666666666667);
        near(custom.laserDamageForStage(99),.2);near(custom.bossLaserDamageForStage(99),.02);
        // Pay actual new fractional costs through the shared meter; simulate save/reload midway.
        var meter=new PortalFluidMeter(0);int whole=114;
        for(int tick=0;tick<1000;tick++){
            assert meter.canPayUses(whole,w.laserFluidCostForStage(6));
            whole-=meter.advanceUses(w.laserFluidCostForStage(6));
            if(tick%17==0)meter=new PortalFluidMeter(meter.remainder(),meter.fractionalUnit());
        }
        near(whole+(meter.remainder()+meter.fractionalUnit())/10000.0,41.488);
    }
    private static void balanceConfig()throws Exception{
        var w=WeaponOptions.DEFAULTS;
        assert w.weaponUseBossTag()&&w.blastFluidMultiplier()==4&&w.projectileFluidCost(true)==4;
        near(w.laserFluidMultiplier(),.88);near(w.highHealthScaling(),.8);
        for(double[] sample:new double[][]{{20,6},{40,12},{41,12.24},{100,26.4},{500,122.4},{2000,482.4}})
            near(w.ordinaryHealth(sample[0])*w.singleDamage(),sample[1]);
        Path file=Files.createTempFile("rtaddon-weapon-config-", ".toml");
        try{
            String old="laserFluidMultiplier = 1.10 # retain\n";
            Files.writeString(file,old+"highHealthScaling=0\nweaponUseBossTag=false\nblastFluidMultiplier=100\nsingleShotFluidCost=0.14\n");
            var result=AddonConfigFile.read(file);w=result.settings().weapons();
            assert result.invalidKeys().isEmpty()&&!w.weaponUseBossTag()&&w.ordinaryHealth(2000)==40;
            assert w.projectileFluidCost(true)==14&&w.projectileFluidCost(false)==1;
            near(w.laserFluidMultiplier(),1.1);
            String upgraded=Files.readString(file);assert upgraded.contains(old);
            assert upgraded.indexOf("highHealthScaling=")>upgraded.indexOf("singleShotDamage =");
            assert upgraded.indexOf("weaponUseBossTag=")>upgraded.indexOf("bossEntityIds =");
            assert upgraded.indexOf("blastFluidMultiplier=")<upgraded.indexOf("blastInnerRadius =");
            AddonConfigFile.read(file);assert Files.readString(file).equals(upgraded);
            Files.writeString(file,"highHealthScaling=1\nblastFluidMultiplier=1\n");
            w=AddonConfigFile.read(file).settings().weapons();
            assert w.projectileFluidCost(true)==1&&w.ordinaryHealth(2000)==2000;
            for(String[] bad:new String[][]{{"0","-0.01","1"},{"101","1.01","\"true\""},{"1.5","\"0.8\"","0"},
                {"18446744073709551620","nan","\"false\""}}){
                Files.writeString(file,"blastFluidMultiplier="+bad[0]+"\nhighHealthScaling="+bad[1]+"\nweaponUseBossTag="+bad[2]+"\n");
                result=AddonConfigFile.read(file);
                assert result.failure()==null&&result.invalidKeys().containsAll(java.util.List.of(
                    "blastFluidMultiplier","highHealthScaling","weaponUseBossTag")):result;
                assert result.settings().weapons().equals(WeaponOptions.DEFAULTS);
            }
        }finally{Files.deleteIfExists(file);}
    }
    private static void pressureConfig()throws Exception{
        Path file=Files.createTempFile("rtaddon-pressure-", ".toml");
        try{
            for(String values:new String[]{"laserHitsPerStage = 1\nlaserMaxStage = 0\n", "laserHitsPerStage = 1200\nlaserMaxStage = 100\n"}){
                Files.writeString(file,values);var result=AddonConfigFile.read(file);
                assert result.invalidKeys().isEmpty();assert containsLines(Files.readString(file),values);
                var w=result.settings().weapons();
                assert w.laserHitsPerStage()==(values.contains("1200")?1200:1);
                assert w.laserMaxStage()==(values.contains("100")?100:0);
            }
            for(String invalid:new String[]{"-1","1201","1.5","\"20\"","true","18446744073709551636"}){
                Files.writeString(file,"laserHitsPerStage = "+invalid+"\n");var result=AddonConfigFile.read(file);
                assert result.invalidKeys().contains("laserHitsPerStage")&&result.settings().weapons().laserHitsPerStage()==20;
            }
            for(String invalid:new String[]{"-1","101","6.0","\"6\"","true","18446744073709551622"}){
                Files.writeString(file,"laserMaxStage = "+invalid+"\n");var result=AddonConfigFile.read(file);
                assert result.invalidKeys().contains("laserMaxStage")&&result.settings().weapons().laserMaxStage()==6;
            }
        }finally{Files.deleteIfExists(file);}
    }
    private static void config()throws Exception{
        Path file=Files.createTempFile("rtaddon-weapon-", ".toml");
        try{
            Files.writeString(file,"# existing player settings\r\nmoduleFuelExtraUses = 4\r\n");
            var result=AddonConfigFile.read(file);var w=result.settings().weapons();
            assert result.failure()==null&&w.equals(WeaponOptions.DEFAULTS);
            assert w.singleDamage()==.30&&w.laserDamage()==.20&&w.singleIntervalTicks()==10&&w.singleFluidCost()==1;
            near(w.bossSingleDamage(),.12);near(w.bossLaserDamage(),.02);near(w.bossLaserDamageForStage(6),.08);
            assert result.settings().modules().fuelExtraUses()==4;
            String upgraded=Files.readString(file);AddonConfigFile.read(file);assert upgraded.equals(Files.readString(file));
            assert upgraded.contains("# existing player settings\r\nmoduleFuelExtraUses = 4\r\n");
            String oldMultiplier="# 激光耗液倍率：0.1～100，默认1.10；每tick费用=单发耗液/单发间隔tick×本倍率×(0.85+0.03×当前层数)，空射同样收费。\nlaserFluidMultiplier = 2.20 # keep my multiplier\n";
            Files.writeString(file,oldMultiplier);var configured=AddonConfigFile.read(file);
            near(configured.settings().weapons().laserFluidCostForStage(0),.1496);
            assert Files.readString(file).contains("laserFluidMultiplier = 2.20 # keep my multiplier")
                &&Files.readString(file).contains("本倍率×0.8×"):"Formula comments refresh without rewriting a legal custom value";
            Files.writeString(file,"singleShotDamage = 0.20\nlaserDamage = 0.11\n");
            w=AddonConfigFile.read(file).settings().weapons();assert w.singleDamage()==.2&&w.laserDamage()==.01;
            Files.writeString(file,"singleShotDamage = 0.01\nlaserDamage = 0.20\n");
            w=AddonConfigFile.read(file).settings().weapons();assert w.singleDamage()==.01&&w.laserDamage()==.01;
            Files.writeString(file,"singleShotDamage = 0.20\nlaserDamage = 0.09\nsingleShotIntervalSeconds = 0.51\nbossDamageMultiplier = 99\nbossEntityIds = [\"custom:boss\", \"invalid\"]\n");
            result=AddonConfigFile.read(file);w=result.settings().weapons();
            assert w.laserDamage()==.01&&w.singleIntervalTicks()==11&&w.bossSingleDamage()==.20;
            assert w.bossEntityIds().contains("custom:boss")&&w.bossEntityIds().containsAll(WeaponOptions.BUILTIN_BOSSES);
            assert result.invalidKeys().contains("bossEntityIds[1]");
            Files.writeString(file,"singleShotDamage = 0.009\nsingleShotFluidCost = 0.09\nsingleShotIntervalSeconds = 0.39\nlaserFluidMultiplier = 101\nbossDamageMultiplier = -1\nblastInnerRadius = 17\n");
            w=AddonConfigFile.read(file).settings().weapons();assert w.equals(WeaponOptions.DEFAULTS);
            Files.writeString(file,"singleShotFluidCost = 0.099999999999999999999999999\n");
            assert AddonConfigFile.read(file).settings().weapons().singleFluidCost()==1:"Exact token below minimum must not round into range";
            Files.writeString(file,"laserDamage = \"0.2\"\n");assert AddonConfigFile.read(file).invalidKeys().contains("laserDamage");
            Files.writeString(file,"singleShotDamage = 0.80\nlaserDamage = -1\n");
            assert AddonConfigFile.read(file).settings().weapons().laserDamage()==.70:"Bad laser value derives from configured single damage";
        }finally{Files.deleteIfExists(file);}
    }
    private static void laserLinkage()throws Exception{
        Path file=Files.createTempFile("rtaddon-laser-reference-", ".toml");
        try{
            double[][] cases={{.30,.20,.20},{.40,.20,.30},{.20,.20,.10},{.01,.20,.01},
                {.40,.15,.25},{.80,-1,.70},{.30,.90,.20},{1,.20,.90},{.50,.01,.21}};
            for(double[] values:cases){
                String text="# player values stay literal\r\nsingleShotDamage = "+values[0]+"\r\nlaserDamage = "+values[1]+"\r\n";
                Files.writeString(file,text);var result=AddonConfigFile.read(file);var w=result.settings().weapons();
                assert result.failure()==null;near(w.laserDamage(),values[2]);
                near(w.laserDamageForStage(6),Math.min(1,values[2]+.06));
                near(w.bossSingleDamage(),Math.max(.10,Math.min(.20,values[0]*.4)));
                near(w.bossLaserDamage(),Math.max(.01,w.bossSingleDamage()-.10));
                assert containsLines(Files.readString(file),text):"Existing values and comments cannot be rewritten";
                String upgraded=Files.readString(file);AddonConfigFile.read(file);assert upgraded.equals(Files.readString(file));
                assert result.invalidKeys().contains("laserDamage")== (values[1]<0);
            }
            for(String invalid:new String[]{"\"bad\"","true","nan","inf","0","1.001"}){
                Files.writeString(file,"singleShotDamage = 0.8\nlaserDamage = "+invalid+"\n");
                var result=AddonConfigFile.read(file);assert result.invalidKeys().contains("laserDamage");
                near(result.settings().weapons().laserDamage(),.7);
            }
            Files.writeString(file,"singleShotDamage = 0.4\n");near(AddonConfigFile.read(file).settings().weapons().laserDamage(),.3);
        }finally{Files.deleteIfExists(file);}
    }
    private static void armorConfig()throws Exception{
        Path file=Files.createTempFile("rtaddon-armor-", ".toml");
        try{
            assert !WeaponOptions.DEFAULTS.weaponIgnoreArmor();
            for(boolean value:new boolean[]{false,true}){
                String text="weaponIgnoreArmor = "+value+"\n";Files.writeString(file,text);
                var result=AddonConfigFile.read(file);assert result.invalidKeys().isEmpty();
                assert result.settings().weapons().weaponIgnoreArmor()==value&&containsLines(Files.readString(file),text);
            }
            for(String value:new String[]{"\"true\"","1","0","1.0","[]"}){
                Files.writeString(file,"weaponIgnoreArmor = "+value+"\n");var result=AddonConfigFile.read(file);
                assert result.invalidKeys().contains("weaponIgnoreArmor")&&!result.settings().weapons().weaponIgnoreArmor();
            }
        }finally{Files.deleteIfExists(file);}
    }
    private static void meter(){
        // Repeated fractional payments: 100 ticks * .11 = 11 uses, without per-tick integer rounding.
        var meter=new PortalFluidMeter(0);int whole=11;
        for(int tick=0;tick<100;tick++){
            assert meter.canPayUses(whole,.11);whole-=meter.advanceUses(.11);
            meter=new PortalFluidMeter(meter.remainder(),meter.fractionalUnit());
        }
        assert whole==0&&meter.remainder()==0&&meter.fractionalUnit()==0&&!meter.canPayUses(whole,.0001);
        // 11-tick period produces a recurring fraction smaller than one internal unit.
        meter=new PortalFluidMeter(0);whole=100;
        for(int tick=0;tick<11000;tick++){
            assert meter.canPayUses(whole,.1/11);whole-=meter.advanceUses(.1/11);
            if(tick%17==0)meter=new PortalFluidMeter(meter.remainder(),meter.fractionalUnit());
        }
        assert whole==0&&meter.remainder()==0&&meter.fractionalUnit()==0;
        meter=new PortalFluidMeter(1234,.25);long before=meter.remainder();double sub=meter.fractionalUnit();
        assert !meter.canPayUses(0,.1235)&&meter.remainder()==before&&meter.fractionalUnit()==sub;
        assert !meter.canPayUses(1,Double.NaN)&&!meter.canPayUses(1,-1)&&!meter.canPayUses(1,Double.POSITIVE_INFINITY);
        var other=new PortalFluidMeter(0);assert other.remainder()==0&&meter.remainder()==1234;
    }
    private static void near(double a,double b){assert Math.abs(a-b)<1e-12:a+" != "+b;}
    // Functional grouping can move old settings; every original value/comment line still survives.
    private static boolean containsLines(String updated,String original){
        return original.lines().allMatch(updated::contains);
    }

}
