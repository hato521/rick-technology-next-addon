/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/EmergencyAftermathOptions.java}、{@code core/EmergencyHeatMeter.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code emergency/EmergencyEvents.java}、{@code emergency/EmergencyHeat.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */

package cn.zzydd.ricktechnology.addon.emergency;

import cn.zzydd.ricktechnology.addon.config.EmergencyAftermathOptions;
import cn.zzydd.ricktechnology.addon.core.EmergencyHeatMeter;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** Gun UUID state, linked to RefundService.identify and PortalHooks.moduleGun.
 * Continues in unloaded chests, dropped items and offline inventories without world searches.
 * Only heat/penalty changes write SavedData; expiry bounds retention after a gun disappears.
 */
public final class HeatLedger extends SavedData {
    public static final String NAME="rick_technology_addon_heat";
    public record State(EmergencyHeatMeter meter,long penalty,int path) {
        public State(EmergencyHeatMeter meter,long penalty){this(meter,penalty,0);}
        public long expires(){return Math.max(penalty,meter.tick()+meter.remainingTicks());}
        public boolean empty(){return meter.debt()==0&&penalty==0;}
        // 统一用四分之一热量单位。快速冷却每刻减 5N，储备仅改上限，每刻仍减 4N。
        private static int cooling(int threshold,int path){return threshold*(path==1?5:4);}
        private static int bonus(int path){return path==2?1:0;}
        /** Nominal duration of one new layer. Share the exact integer tick rounding with the live meter. */
        public static int layerTicks(EmergencyAftermathOptions settings,int path){
            if(!settings.enabled())return 0;
            long period=settings.windowTicks()*4;
            return Math.toIntExact(new EmergencyHeatMeter(period,0,period,settings.threshold()+bonus(path),
                    cooling(settings.threshold(),path)).remainingTicks());
        }
        public EmergencyHeatMeter forHolder(int selected) {
            return meter.forHolder(meter.capacity()-bonus(path)+bonus(selected));
        }
        /** 仅真实首次实穿改变后续冷却；借枪、浏览或改选只重算显示和此次判满门槛。 */
        public State crossed(int selected,EmergencyAftermathOptions options,long now){
            var next=forHolder(selected).enter();
            long until=penalty;
            if(next.debt()==0 && options.penaltyTicks()>0)until=Math.max(until,now+options.penaltyTicks());
            var charged=next.reconfigure(options.windowTicks()*4,options.threshold()+bonus(selected),cooling(options.threshold(),selected));
            return new State(charged,until,selected);
        }
    }
    private record Expiry(long tick,UUID gun) implements Comparable<Expiry> {
        public int compareTo(Expiry other){int c=Long.compare(tick,other.tick);return c==0?gun.compareTo(other.gun):c;}
    }
    private final Map<UUID,State> guns=new HashMap<>();
    private final NavigableSet<Expiry> deadlines=new TreeSet<>();
    private EmergencyAftermathOptions previous;
    public static HeatLedger get(MinecraftServer server){return server.overworld().getDataStorage().computeIfAbsent(HeatLedger::load,HeatLedger::new,NAME);}
    public boolean contains(UUID gun){return guns.containsKey(gun);}
    public State read(UUID gun,long now,EmergencyAftermathOptions options) {
        State old=guns.get(gun);
        if(old==null)return new State(new EmergencyHeatMeter(0,now,options.windowTicks()*4,options.threshold(),options.threshold()*4),0);
        State next=settle(old,now,options);
        if(next.empty()||old.meter().layers()!=next.meter().layers()||old.penalty()!=next.penalty()
                ||old.meter().period()!=next.meter().period()||old.meter().capacity()!=next.meter().capacity())put(gun,next);
        return next;
    }
    private static State settle(State state,long now,EmergencyAftermathOptions options) {
        if(!options.enabled())return new State(EmergencyHeatMeter.empty(now,options.windowTicks(),options.threshold()),0);
        var meter=state.meter().at(now).reconfigure(options.windowTicks()*4,
                options.threshold()+State.bonus(state.path()),State.cooling(options.threshold(),state.path()));
        return new State(meter,state.penalty()>now&&options.penaltyTicks()>0?state.penalty():0,state.path());
    }
    public void put(UUID gun,State state) {
        State old=guns.remove(gun);if(old!=null)deadlines.remove(new Expiry(old.expires(),gun));
        if(!state.empty()){guns.put(gun,state);deadlines.add(new Expiry(state.expires(),gun));}
        if(old!=null||!state.empty())setDirty();
    }
    public void tick(long now,EmergencyAftermathOptions options) {
        if(previous!=options) {
            previous=options;
            for(UUID id:List.copyOf(guns.keySet()))put(id,settle(guns.get(id),now,options));
        }
        for(int n=0;n<256&&!deadlines.isEmpty()&&deadlines.first().tick()<=now;n++) {
            Expiry expired=deadlines.pollFirst();guns.remove(expired.gun());setDirty();
        }
    }
    @Override public CompoundTag save(CompoundTag root) {
        ListTag list=new ListTag();guns.forEach((id,state)->{
            CompoundTag row=new CompoundTag();row.putUUID("gun",id);row.putLong("debt",state.meter().debt());
            row.putLong("tick",state.meter().tick());row.putLong("period",state.meter().period());row.putInt("capacity",state.meter().capacity());
            row.putInt("cooling",state.meter().cooling());row.putInt("research",state.path());
            row.putLong("penalty",state.penalty());list.add(row);
        });root.putInt("schema",2);root.put("guns",list);return root;
    }
    public static HeatLedger load(CompoundTag root) {
        HeatLedger ledger=new HeatLedger();
        for(Tag value:root.getList("guns",Tag.TAG_COMPOUND))try {
            CompoundTag row=(CompoundTag)value;
            if(!row.hasUUID("gun")||!row.contains("debt",4)||!row.contains("tick",4)||!row.contains("period",4)||!row.contains("capacity",3))continue;
            long period=row.getLong("period"),tick=row.getLong("tick");int capacity=row.getInt("capacity");
            // 旧档缺 cooling 时速率即 capacity，先按原锚点结算，再在 settle 等比转为四分单位。
            int path=row.getInt("research"),cooling=row.contains("cooling")?row.getInt("cooling"):capacity;
            if(path<0||path>2||period<1||period>12096000L*4||capacity<1||capacity>1000001||tick<0)continue;
            int threshold=capacity-State.bonus(path);
            if(threshold<1||threshold>1000000||cooling!=State.cooling(threshold,path)
                    &&!(path==0&&cooling==capacity&&period<=12096000))continue;
            if(row.getLong("debt")>period*capacity)continue;
            var meter=new EmergencyHeatMeter(row.getLong("debt"),tick,period,capacity,cooling);long penalty=row.getLong("penalty");
            if(penalty<0||penalty-tick>12000000)penalty=0;
            ledger.put(row.getUUID("gun"),new State(meter,penalty,path));
        }catch(IllegalArgumentException ignored){}
        return ledger;
    }
}
