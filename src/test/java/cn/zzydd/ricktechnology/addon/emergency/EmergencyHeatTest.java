package cn.zzydd.ricktechnology.addon.emergency;

import cn.zzydd.ricktechnology.addon.config.EmergencyAftermathOptions;
import cn.zzydd.ricktechnology.addon.core.EmergencyHeatMeter;
import net.minecraft.nbt.*;
import java.util.*;

/** Exact user examples, offline/chest intervals and persisted independent gun identities. */
public final class EmergencyHeatTest {
    private static void quoteBoundaries() {
        int checks=0;
        for(int cap=1;cap<=1_000_001;cap++) {
            int first=(cap+2)/3, second=(2*cap+2)/3;
            for(int h:new int[]{-1,0,first-1,first,second-1,second,cap,cap+1}) {
                assert EmergencyHeat.surcharge(h,cap)==(h<first?0:h<second?2:4) : "heat "+h+"/"+cap;
                checks++;
            }
        }
        System.out.println("PASS emergency quotes: "+checks+" integer boundaries including reserve research");
    }

    public static void main(String[] args) throws Exception {
        EmergencyPassageTest.run();
        quoteBoundaries();
        research();
        var m=EmergencyHeatMeter.empty(100,12000,2);
        assert m.layers()==0&&m.opacity()==0;
        m=m.enter();assert m.layers()==1&&m.opacity()==5000;
        assert m.at(6099).layers()==1&&m.at(6100).layers()==0;
        m=m.at(1100).enter();assert m.layers()==2&&m.opacity()==10000&&m.overheats();
        assert m.at(6100).layers()==1 : "second crossing must not restart the cooling phase";
        assert m.at(1100).enter().layers()==0 : "third crossing resets heat";
        m=EmergencyHeatMeter.empty(0,12000,10);
        for(int i=0;i<10;i++)m=m.enter();
        assert m.layers()==10&&m.opacity()==10000;
        m=m.at(1200);assert m.layers()==9&&m.opacity()==9000&&!m.overheats();
        m=m.enter();assert m.layers()==10 : "cooled eleventh crossing is tenth, not aftermath";
        assert m.enter().layers()==0;
        m=EmergencyHeatMeter.empty(0,12000,3).enter();assert m.opacity()==3300;
        m=m.enter();assert m.opacity()==6700;
        assert m.percent()==67 && m.at(200).percent()==65 && m.at(400).percent()==63 && m.at(600).percent()==62;
        assert m.at(3999).layers()==2 && m.at(4000).layers()==1 && m.at(4000).percent()==33;
        assert m.at(7999).percent()==1 && m.at(8000).percent()==0;
        m=m.enter();assert m.opacity()==10000;
        assert m.percent()==100 && m.at(1000).percent()==92 && m.at(1000).overheats();
        // Fractional per-layer periods carry exactly, never round the timer percentage into time.
        m=EmergencyHeatMeter.empty(0,121,7);
        for(int i=0;i<7;i++)m=m.enter();
        assert m.at(17).layers()==7&&m.at(18).layers()==6&&m.at(120).layers()==1&&m.at(121).layers()==0;
        assert EmergencyHeatMeter.empty(0,120,1000000).enter().at(1).layers()==0;
        assert EmergencyHeatMeter.empty(0,12096000,1000000).enter().at(Long.MAX_VALUE).layers()==0;
        var options=new EmergencyAftermathOptions(true,10,2,EmergencyAftermathOptions.DEFAULTS.effects(),3);var ledger=new HeatLedger();UUID first=UUID.randomUUID(),second=UUID.randomUUID();
        ledger.put(first,new HeatLedger.State(EmergencyHeatMeter.empty(0,12000,2).enter(),0));
        assert ledger.read(second,100,options).empty();
        CompoundTag saved=ledger.save(new CompoundTag());ledger=HeatLedger.load(saved);
        // No inventory tick, world/entity reference or online player between write and read.
        assert ledger.read(first,5999,options).meter().layers()==1;
        assert ledger.read(first,6000,options).empty();
        ledger.put(first,new HeatLedger.State(EmergencyHeatMeter.empty(200,12000,2),3800));
        ledger=HeatLedger.load(ledger.save(new CompoundTag()));
        assert ledger.read(first,3799,options).penalty()==3800&&ledger.read(first,3800,options).empty();
        ledger.put(first,new HeatLedger.State(EmergencyHeatMeter.empty(0,12000,2).enter(),3600));
        var off=new EmergencyAftermathOptions(false,10,2,options.effects(),3);
        assert ledger.read(first,1,off).empty();
        ledger.put(first,new HeatLedger.State(EmergencyHeatMeter.empty(0,12000,2).enter(),0));
        ledger.tick(12000,options);assert ledger.save(new CompoundTag()).getList("guns",10).isEmpty();
        var bad=new CompoundTag();var list=new ListTag();var row=new CompoundTag();row.putUUID("gun",first);row.putLong("debt",Long.MAX_VALUE);
        row.putLong("period",12000);row.putLong("tick",0);row.putInt("capacity",2);list.add(row);bad.put("guns",list);
        assert HeatLedger.load(bad).read(first,0,options).empty();
        System.out.println("PASS emergency heat: 50/100/reset, 5-minute step, 10-layer cooled eleventh, integer-percent rounding, fractional tick carry, zero/large bounds, independent gun IDs, chest/offline lazy cooling, NBT round-trip, penalty expiry, disabled reset and expired-record cleanup");
    }

    private static void research() {
        var options=EmergencyAftermathOptions.DEFAULTS;
        var ledger=new HeatLedger();var id=UUID.randomUUID();
        // Relative quarter units also handle a total window not divisible by the number of layers.
        var fast=ledger.read(id,100,options).crossed(1,options,100);
        assert fast.meter().layers()==1&&fast.meter().capacity()==3&&fast.meter().remainingTicks()==3200;
        assert fast.expires()==3300;
        ledger.put(id,fast);
        ledger=HeatLedger.load(ledger.save(new CompoundTag()));
        assert ledger.read(id,3299,options).meter().layers()==1;
        assert ledger.read(id,3300,options).empty();
        ledger.put(id,ledger.read(id,3500,options).crossed(2,options,3500));
        var reserve=ledger.read(id,3500,options);
        assert reserve.meter().remainingTicks()==4000&&reserve.meter().capacity()==4;
        for(int i=0;i<3;i++)reserve=reserve.crossed(2,options,3500);
        assert reserve.meter().layers()==4&&reserve.penalty()==0&&reserve.meter().remainingTicks()==16000;
        ledger.put(id,reserve);
        ledger=HeatLedger.load(ledger.save(new CompoundTag()));
        var transferred=ledger.read(id,3501,options);
        for(int i=0;i<12;i++){
            var display=transferred.forHolder(i%3);
            assert display.capacity()==(i%3==2?4:3);
            assert display.layers()==4&&display.percent()<=100&&display.opacity()==10000&&display.overheats();
            assert display.remainingTicks()==15999;
        }
        assert ledger.read(id,3501,options).meter().debt()==transferred.meter().debt();
        assert ledger.read(id,7500,options).forHolder(0).overheats();
        assert !ledger.read(id,7500,options).forHolder(2).overheats();
        var locked=transferred.crossed(0,options,3501);
        assert locked.meter().debt()==0&&locked.penalty()==3501+options.penaltyTicks();
        ledger.put(id,locked);
        assert ledger.read(id,3502,options).penalty()==locked.penalty();
        assert ledger.read(id,locked.penalty(),options).empty();
        // A schema-1 row uses one unit per old tick and layer until the read anchor.
        var body=new CompoundTag();var rows=new ListTag();var old=new CompoundTag();
        old.putUUID("gun",id);old.putLong("debt",24000);old.putLong("period",12000);old.putInt("capacity",3);
        old.putLong("tick",200);rows.add(old);body.put("guns",rows);body.putInt("schema",1);
        var prior=HeatLedger.load(body).read(id,4200,options);
        assert prior.meter().layers()==1&&prior.meter().remainingTicks()==4000;
        var peak=new EmergencyAftermathOptions(true,10080,1_000_000,options.effects(),10000);
        var hot=ledger.read(id,0,peak).crossed(2,peak,0);
        assert hot.meter().capacity()==1_000_001&&hot.meter().remainingTicks()==13;
        ledger.put(id,hot);assert HeatLedger.load(ledger.save(new CompoundTag())).read(id,0,peak).equals(hot);
        var odd=new EmergencyAftermathOptions(true,121/1200.0,7,options.effects(),3);
        var result=new HeatLedger().read(id,0,odd);
        for(int i=0;i<7;i++)result=result.crossed(1,odd,0);
        assert result.meter().at(96).layers()==1&&result.meter().at(97).layers()==0;
        System.out.println("RESEARCH_HEAT_METER_PASS speed=3200 reserve=4000 cap=4 full=16000 borrowed=preserved oldSchema=ok");
    }
}
