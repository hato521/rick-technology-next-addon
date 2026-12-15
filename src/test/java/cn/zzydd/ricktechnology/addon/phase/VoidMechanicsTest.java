package cn.zzydd.ricktechnology.addon.phase;

import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidMeter;

import cn.zzydd.ricktechnology.addon.config.*;
import cn.zzydd.ricktechnology.addon.server.PortalLedger;
import net.minecraft.nbt.CompoundTag;
import java.nio.file.*;
import java.util.*;

/** Behavior contracts: prepaid intervals, exact fractional carry, preflight and persisted split refunds. */
public final class VoidMechanicsTest {
    public static void verify()throws Exception {
        var defaults=VoidOptions.DEFAULTS;
        PortalFluidMeter meter=new PortalFluidMeter(0);
        assert !meter.canPay(0,PortalFluidBilling.wholeUses(defaults.base()))&&meter.canPay(1,PortalFluidBilling.wholeUses(defaults.base()));
        assert meter.advance(10000)==1&&meter.remainder()==0;
        assert meter.advance(PortalFluidBilling.wholeUses(defaults.rate(20,false)))==1;
        assert meter.advance(PortalFluidBilling.wholeUses(defaults.rate(40,true)))==2;
        assert PortalFluidBilling.wholeUses(defaults.rate(199,false))==10000&&PortalFluidBilling.wholeUses(defaults.rate(200,false))==15000;
        var slow=new VoidOptions(.1,0,0,0);
        meter=new PortalFluidMeter(0);int stock=1;
        for(int i=0;i<10;i++){
            assert meter.canPay(stock,1000);
            stock-=meter.advance(1000);
            assert stock==0&&meter.remainder()==9000-i*1000;
            meter=new PortalFluidMeter(meter.remainder());
        }
        assert stock==0&&meter.remainder()==0&&!meter.canPay(stock,PortalFluidBilling.wholeUses(slow.base()));
        meter=new PortalFluidMeter(9000);assert !meter.canPay(0,PortalFluidBilling.wholeUses(defaults.base()))&&meter.canPay(0,PortalFluidBilling.wholeUses(slow.base()));
        int before=stock;long credit=meter.remainder(); // exit has no billing method/transaction
        meter=new PortalFluidMeter(credit);assert stock==before&&meter.remainder()==9000;
        assert meter.advance(10000)==1&&meter.remainder()==9000; // integer entry preserves old fractional credit
        assert meter.advance(1000)==0&&meter.remainder()==8000; // subsequent boundary consumes saved credit
        var growth=new VoidOptions(1,2,2,.5,30);
        assert growth.rate(39,false)==1&&growth.rate(40,false)==1.5&&growth.rate(80,true)==4;
        assert new VoidOptions(.01,0,0,100).rate(100000,false)==.01;
        assert new PortalFluidMeter(Long.MAX_VALUE).remainder()==9999;
        input();
        config();presentation();ledger();
        String result="PASS void contracts: prepaid first/next second, exact ten-thousandth remaining credit/floored stock, saved credit and zero exit fee, insufficient entry, hold/toggle/lethal input latch, strict boolean/precision/zero escalation/depth/mode defaults, persisted split overload refund receipts";
        Files.writeString(Path.of("build/test-void.result.txt"),result+"\n");System.out.println(result);
    }
    private static void config()throws Exception {
        Path file=Files.createTempFile("rtaddon-void-", ".toml");
        try {
            for(String bad:List.of("1","0","\"true\"","\"false\"","[]","{}","nan","1.0","TRUE","yes")) {
                Files.writeString(file,"moduleOverloadRefund = "+bad+"\n");
                assert !AddonConfigFile.read(file).settings().moduleOverloadRefund():bad;
            }
            Files.writeString(file,"moduleOverloadRefund = true\nvoidMaxWallDepth = 30\nvoidBaseUsesPerSecond = 0.1\nvoidIncreaseUsesPerSecond = 0\n");
            var settings=AddonConfigFile.read(file).settings();
            assert settings.moduleOverloadRefund()&&settings.voidPhase().maxWallDepth()==30&&settings.voidPhase().base()==.1;
            assert FeatureSwitch.values().length==4&&FeatureSwitch.OVERLOAD_REFUND.read(settings);
            for(String bad:List.of("0","31","1.5","\"8\"","true","18446744073709551617")) {
                Files.writeString(file,"voidMaxWallDepth = "+bad+"\n");
                assert AddonConfigFile.read(file).settings().voidPhase().maxWallDepth()==8:bad;
            }
            for(String bad:List.of("-1","0","nan","inf","\"0.1\"","10001","1e99","0.001","1.111")) {
                Files.writeString(file,"voidBaseUsesPerSecond = "+bad+"\n");
                assert AddonConfigFile.read(file).settings().voidPhase().base()==1:bad;
            }
            Files.writeString(file,"voidActivationMode = \"切换\"\nvoidAllowBlockBreaking = true\nvoidIncreaseIntervalSeconds = 0\n");
            var mode=AddonConfigFile.read(file).settings().voidPhase();
            assert mode.toggle()&&mode.allowBreaking()&&mode.increaseSeconds()==0;
            Files.writeString(file,"voidActivationMode = \"unknown\"\nvoidAllowBlockBreaking = \"true\"\n");
            mode=AddonConfigFile.read(file).settings().voidPhase();assert mode.toggle()&&!mode.allowBreaking();
            Files.writeString(file,"# keep me\r\nmoduleOverloadRefund = false\r\nySearchEnabled = false\r\nmoduleRefillToast = false\r\n");
            var result=AddonConfigFile.read(file);
            assert !result.settings().moduleOverloadRefund()&&!result.settings().ySearchEnabled()&&!result.settings().modules().refillToast();
            String once=Files.readString(file);AddonConfigFile.read(file);assert once.equals(Files.readString(file));
        }finally{Files.deleteIfExists(file);}
    }
    private static void input(){
        var i=new VoidInput();
        assert i.update(true,false,false)==VoidInput.Action.ENTER;
        assert i.update(true,true,false)==VoidInput.Action.NONE;
        assert i.update(false,true,false)==VoidInput.Action.EXIT;
        i.autoEntered();assert i.update(false,true,false)==VoidInput.Action.NONE;
        assert i.update(true,true,false)==VoidInput.Action.NONE;
        assert i.update(false,true,false)==VoidInput.Action.EXIT;
        assert i.update(true,false,true)==VoidInput.Action.ENTER;
        assert i.update(false,true,true)==VoidInput.Action.NONE;
        assert i.update(true,true,true)==VoidInput.Action.EXIT;
        var origin=net.minecraft.world.phys.Vec3.ZERO;
        assert !VoidMotion.beyond(origin,origin,new net.minecraft.world.phys.Vec3(8,0,0),8);
        assert VoidMotion.beyond(origin,origin,new net.minecraft.world.phys.Vec3(8.01,0,0),8);
        assert !VoidMotion.beyond(origin,new net.minecraft.world.phys.Vec3(50,0,0),new net.minecraft.world.phys.Vec3(49,0,0),8);
    }
    private static void presentation()throws Exception{
        Path file=Files.createTempFile("rtaddon-void-layout-", ".toml");
        try{
            for(String nl:List.of("\n","\r\n"))for(String bom:List.of("","\ufeff")){
                String quoted="custom = \"\"\"\nvoidBaseUsesPerSecond = 9\nmoduleOverloadRefund = false\n\"\"\"\n";
                String old=quoted+"\n# 无尽传送液模块的超载容量：自定义保留\nmoduleOverloadCapacity = 7\n\n# refund note\nmoduleOverloadRefund = true\n\n# 基础秒费最低0.01，最多两位小数。\nvoidBaseUsesPerSecond = 0.1 # keep value\n# 穿墙附加秒费，可为零。\nvoidWallUsesPerSecond = 0\nvoidActivationMode = \"按下\"\n";
                Files.writeString(file,bom+old.replace("\n",nl));
                var read=AddonConfigFile.read(file);assert read.failure()==null;
                assert read.settings().moduleOverloadRefund()&&read.settings().modules().overloadCapacity()==7;
                assert read.settings().voidPhase().base()==.1&&!read.settings().voidPhase().toggle();
                String once=Files.readString(file);
                assert once.startsWith(bom+quoted.replace("\n",nl));
                assert once.contains("# refund note"+nl+"moduleOverloadRefund = true"+nl+nl+"# 无尽传送液模块的超载容量：自定义保留");
                assert once.contains("# 虚空升级基础秒费，最低0.01，最多两位小数;每秒消耗。"+nl+"voidBaseUsesPerSecond = 0.1 # keep value");
                assert once.contains("# 虚空穿墙额外秒费，可为零。"+nl+"voidWallUsesPerSecond = 0");
                assert once.contains("voidIncreaseIntervalSeconds = 10.0")&&once.contains("voidIncreaseUsesPerSecond = 0.5");
                AddonConfigFile.read(file);assert once.equals(Files.readString(file));
            }
        }finally{Files.deleteIfExists(file);}
    }
    private static void ledger(){
        var ledger=new PortalLedger();UUID owner=UUID.randomUUID(),gun=UUID.randomUUID(),pair=UUID.randomUUID();
        ledger.charged(pair,owner,gun,500,0,1);
        ledger=PortalLedger.load(ledger.save(new CompoundTag()));
        assert ledger.closed(pair)&&!ledger.closed(pair);
        var wallet=new PortalLedger.Wallet(owner,gun);
        var amount=ledger.credits(owner).get(wallet);assert amount.energy()==500&&amount.fluid()==0&&amount.overload()==1;
        ledger.paid(wallet,500,0,1);assert ledger.credits(owner).isEmpty();
        pair=UUID.randomUUID();ledger.charged(pair,owner,gun,0,0,1);ledger.traversed(pair);assert !ledger.closed(pair);
        pair=UUID.randomUUID();ledger.charged(pair,owner,gun,5,1);ledger.closed(pair);
        assert ledger.credits(owner).get(wallet).overload()==0;
    }
}
