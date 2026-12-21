package cn.zzydd.ricktechnology.addon.phase;

import cn.zzydd.ricktechnology.addon.config.*;
import io.netty.buffer.Unpooled;
import java.nio.file.Files;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;

public final class PhaseSpeedTest {
    private static void check(double value,double expected) {
        assert Math.abs(value-expected)<1e-10 : value+" expected "+expected;
    }
    public static void main(String[] args) throws Exception {
        PhaseSpeed speed=VoidOptions.DEFAULTS.speed();
        assert speed.equals(new PhaseSpeed(20,5,20,5,10));
        UUID id=UUID.randomUUID();
        for(int i=0;i<=250;i++) {
            double expected=Math.min(.20,-.20+i*.002);
            check(speed.reduction(i,false),expected);
            check(speed.reduction(i,true),expected+.10);
            check(speed.reduction(i,false),expected);
        }
        check(speed.reduction(Long.MAX_VALUE,true),.30);
        check(new PhaseSpeed(75,0,20,5,10).reduction(0,false),0);
        check(new PhaseSpeed(75,0,20,5,10).reduction(50,false),.1);
        check(new PhaseSpeed(50,10,60,0,0).reduction(100,true),-.25);
        check(new PhaseSpeed(50,10,60,0,0).reduction(400,true),0);
        check(new PhaseSpeed(0,0,0,0,0).reduction(Long.MAX_VALUE,true),0);
        check(new PhaseSpeed(0,5,20,5,0).reduction(99,false),0);
        check(new PhaseSpeed(100,3600,100,3600,100).reduction(144000,true),2);
        CompoundTag state=new CompoundTag();
        for(boolean fast : new boolean[]{false,true}) {
            PhaseCharge.paidExit(state,1000,80,fast);
            check(speed.reduction(PhaseCharge.load(state.copy(),1060),false),-.04);
            check(speed.reduction(PhaseCharge.load(state.copy(),1100),false),fast?-.20:-.12);
        }
        var flash=PhaseSpeedSample.capture(id,500,0,true,speed);
        check(flash.reduction(500,false),.2);
        check(flash.reduction(501,true),.3);
        var sample=PhaseSpeedSample.capture(id,503,80,false,speed);
        check(sample.reduction(502,false),-.04);
        check(sample.reduction(523,false),0);
        check(sample.reduction(Long.MAX_VALUE,true),.3);
        var buf=new FriendlyByteBuf(Unpooled.buffer());
        try {
            for(var s:new PhaseSpeedSample[]{flash,sample,PhaseSpeedSample.capture(id,1,Long.MAX_VALUE,false,
                    new PhaseSpeed(100,3600,100,3600,100))}) {
                s.write(buf);
                assert PhaseSpeedSample.read(buf).equals(s)&&!buf.isReadable();
            }
            sample.write(buf);
            buf.setByte(buf.writerIndex()-1,101);
            try {PhaseSpeedSample.read(buf);throw new AssertionError("invalid wall percent");}
            catch(IllegalArgumentException expected){}
        } finally {buf.release();}
        var file=Files.createTempFile("phase-speed",".toml");
        try {
            Files.writeString(file,"# mine\r\nvoidIncreaseIntervalSeconds = 0 # flat\r\nvoidBoostPercent = 45\r\n");
            var read=AddonConfigFile.read(file);
            assert read.failure()==null&&read.invalidKeys().isEmpty():read;
            var options=read.settings().voidPhase();
            check(options.rate(10000,false),1);
            check(options.speed().reduction(0,false),-.45);
            check(options.speed().reduction(200,false),.2);
            String upgraded=Files.readString(file);
            assert upgraded.contains("voidIncreaseIntervalSeconds = 0 # flat\r\n");
            assert upgraded.indexOf("voidBoostSeconds = 5")>upgraded.indexOf("voidIncreaseUsesPerSecond");
            assert upgraded.indexOf("voidWallSlowPercent = 10")<upgraded.indexOf("voidMaxWallDepth");
            assert AddonConfigFile.read(file).settings().voidPhase().equals(options);
            assert Files.readString(file).equals(upgraded);
            Files.writeString(file,"voidBoostPercent = -1\nvoidBoostSeconds = false\nvoidSlowPercent = 101\n"
                    +"voidSlowSeconds = 3601\nvoidWallSlowPercent = 1.5\n");
            var invalid=AddonConfigFile.read(file);
            assert invalid.invalidKeys().size()==5&&invalid.settings().voidPhase().speed().equals(speed):invalid;
        } finally {Files.deleteIfExists(file);}
        System.out.println("PASS phase speed: 251 ticks both surfaces, zero and maximum settings, recovery, flash and takeover, bounded owner codec, no escalation, migration and invalid fallback");
    }
}
