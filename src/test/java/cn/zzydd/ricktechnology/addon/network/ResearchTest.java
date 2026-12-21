package cn.zzydd.ricktechnology.addon.network;

import cn.zzydd.ricktechnology.addon.config.AddonConfigFile;
import cn.zzydd.ricktechnology.addon.config.VoidOptions;
import cn.zzydd.ricktechnology.addon.config.EmergencyAftermathOptions;
import cn.zzydd.ricktechnology.addon.emergency.HeatLedger;
import cn.zzydd.ricktechnology.addon.network.ResearchPackets.*;
import cn.zzydd.ricktechnology.addon.phase.PhaseResearchTest;
import cn.zzydd.ricktechnology.addon.research.Study;
import io.netty.buffer.Unpooled;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;

public final class ResearchTest {
    public static void main(String[] args)throws Exception{
        PhaseResearchTest.verify();
        tests();
        packets();
        timings();
        options();
        System.out.println("PASS research: milestones, choices, eraser costs, retired gate refund, capacitor and echo, persistence, settings and protocol");
    }
    private static void tests(){
        int combos=0;
        for(int mask=0;mask<8;mask++){
            Study start=Study.EMPTY.earn(mask);
            assert start.equals(start.earn(mask));
            for(int route=0;route<4;route++){
                int awards=Study.returnAwards((route&1)!=0,(route&2)!=0);
                int expected=switch(route){case 0->0;case 1->Study.RETURN;case 2->Study.SURVEY;default->Study.RETURN|Study.SURVEY;};
                Study once=start.earn(awards);
                assert once.earned()==(mask|expected) && once.equals(once.earn(awards));
            }
            assert start.equals(start.choose(3,1))&&start.equals(start.choose(-1,2));
            for(int choice=0;choice<27;choice++){
                Study current=start;
                int remaining=choice,count=0;
                for(int row=0;row<3;row++,remaining/=3){
                    int side=remaining%3;
                    if(side!=0)count++;
                    current=current.choose(row,side);
                    assert current.points()==Math.max(start.total()-count,0);
                }
                if(mask==7&&current.points()==0)combos++;
                {
                    Study mode=current;
                    var legacy=new CompoundTag();
                    current.write(legacy);
                    legacy.putInt("gate",4);legacy.putInt("usedFree",7);
                    Study migrated=Study.read(legacy);
                    assert migrated.choice(0)==0 && migrated.free(0);
                    assert migrated.choice(1)==current.choice(1)&&migrated.choice(2)==current.choice(2);
                    assert migrated.points()==current.points()+(current.choice(0)>0?1:0);
                    migrated.write(legacy);
                    assert !legacy.contains("gate")&&migrated.equals(Study.read(legacy));
                    for(int row=0;row<3;row++){
                        if(mode.choice(row)==0)continue;
                        Study changed=mode.choose(row,3-mode.choice(row));
                        assert mode.free(row)&&!changed.free(row)&&changed.points()==mode.points();
                        Study cleared=changed.choose(row,0);
                        assert cleared.points()==mode.points()+1;
                        Study again=cleared.choose(row,mode.choice(row));
                        assert !again.free(row)&&again.points()==mode.points();
                        assert again.choice(row)==mode.choice(row);
                        CompoundTag tag=new CompoundTag();
                        again.write(tag);
                        assert again.equals(Study.read(tag));
                    }
                }
            }
        }
        assert combos==8;
        var one=Study.EMPTY.earn(Study.LAB).choose(1,1);
        assert one.choose(0,2).equals(one);
        assert !one.toggle().automatic()&&one.toggle().toggle().equals(one);
        assert Study.EMPTY.toggle().equals(Study.EMPTY);
        CompoundTag broken=new CompoundTag();
        broken.putInt("choices",63);broken.putInt("gate",4);
        assert Study.read(broken).equals(Study.EMPTY);
    }
    private static void timings(){
        var def=VoidOptions.DEFAULTS;
        for(int t=20;t<=100;t+=20){
            assert def.rate(t,false,true)==(t<=60?.5:1);
            assert def.rate(t,true,true)==(t<=60?1.5:2);
            assert def.rate(t,true,false)==def.rate(t,true);
        }
        var changed=new VoidOptions(.01,.75,1,.25);
        assert Math.abs(changed.rate(40,true,true)-1.255)<1e-10;
        assert Math.abs(changed.rate(80,true,true)-1.76)<1e-10;
        var heat=EmergencyAftermathOptions.DEFAULTS;
        assert HeatLedger.State.layerTicks(heat,0)==4000;
        assert HeatLedger.State.layerTicks(heat,1)==3200;
        assert HeatLedger.State.layerTicks(heat,2)==4000;
        heat=new EmergencyAftermathOptions(true,7,11,java.util.List.of());
        assert HeatLedger.State.layerTicks(heat,0)==764;
        assert HeatLedger.State.layerTicks(heat,1)==611;
        assert HeatLedger.State.layerTicks(new EmergencyAftermathOptions(false,5,2,java.util.List.of()),1)==0;
    }
    private static void packets(){
        var buf=new FriendlyByteBuf(Unpooled.buffer());
        try {
            for(var action:Action.values()){
                var request=new Request(-2L,92,action,2,1);
                request.write(buf);assert request.equals(Request.read(buf))&&!buf.isReadable();
            }
            var picked=Study.EMPTY.earn(7).choose(0,2).choose(1,1).choose(2,2).toggle();
            for(var status:Status.values()){
                var data=new View(-7L,84,From.UPGRADE,7,picked,16,5979,100,300,10,4000,3200,status);
                data.write(buf);assert data.equals(View.read(buf))&&!buf.isReadable();
            }
        }finally{buf.release();}
    }
    private static void options()throws Exception {
        Path dir=Files.createTempDirectory(Path.of("build"),"research-options-");
        Path config=dir.resolve("common.toml");
        try{
            Files.writeString(config,"voidReflexPercent = 100\nvoidReflexCooldownSeconds = 1\nvoidReflexThermalSeconds = 10\n");
            var a=AddonConfigFile.read(config);
            var o=a.settings().voidPhase();
            assert a.invalidKeys().isEmpty()&&o.reflexPercent()==100&&o.reflexCooldownSeconds()==1&&o.reflexThermalSeconds()==10;
            Files.writeString(config,"voidReflexPercent = -1\nvoidReflexCooldownSeconds = false\nvoidReflexThermalSeconds = 11\n");
            var b=AddonConfigFile.read(config);
            assert b.invalidKeys().containsAll(java.util.List.of("voidReflexPercent","voidReflexCooldownSeconds","voidReflexThermalSeconds"));
            assert b.settings().voidPhase().equals(AddonConfigFile.DEFAULTS.voidPhase());
        }finally{Files.deleteIfExists(config);Files.deleteIfExists(dir);}
    }
}
