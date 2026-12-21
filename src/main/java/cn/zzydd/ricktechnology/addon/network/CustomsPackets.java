package cn.zzydd.ricktechnology.addon.network;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.parallel.ExpeditionService;
import cn.zzydd.ricktechnology.addon.parallel.ExpeditionRecord;
import cn.zzydd.ricktechnology.addon.research.Research;
import cn.zzydd.ricktechnology.addon.upgrade.CustomsSeal;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkDirection;

/** Server-thread snapshot for one viewer. Never use this display data for settlement. */
public final class CustomsPackets {
    private CustomsPackets() {}
    public static final int SIZE=32;
    private static final int MAX=4096, LIFE=90*20, NAME=96;
    private static final Map<UUID,View> VIEWS=new HashMap<>();
    // Only explicit inspection requests enter this queue. One expensive inventory walk per
    // server tick bounds bursts from simultaneous travellers. Cached pages bypass it.
    private static final Map<UUID,Query> PENDING=new LinkedHashMap<>();
    public record Row(ItemStack sample,long added,long loss,boolean selected) {}
    public record Control(String mode,ItemStack sample,long ticket) {
        static final Control NONE=new Control("",ItemStack.EMPTY,0);
        public boolean declared(){return mode.equals("declared")||mode.equals("absent")||mode.equals("unarmed");}
    }
    public record Page(String status,double chance,double loss,int page,int total,List<Row> rows,Control control) {
        public Page { rows=List.copyOf(rows); }
        public Page(String status,double chance,double loss,int page,int total,List<Row> rows){
            this(status,chance,loss,page,total,rows,Control.NONE);
        }
    }
    private record Query(int serial,int snapshot,int page,long ticket) {
        boolean scan(){return serial==snapshot&&page==0;}
    }
    private record Reply(int serial, Page data) {}
    // The only full sample is a bounded, server-only Offer. Neither the rows nor the
    // control label on the wire ever contain the source tag, capabilities or click events.
    private static String label(ItemStack stack){
        return stack.hasCustomHoverName()?stack.getHoverName().getString(NAME):"";
    }
    private static ItemStack display(Item item,String name){
        ItemStack stack=new ItemStack(item);
        if(!name.isEmpty())stack.setHoverName(Component.literal(name));
        return stack;
    }
    private record Line(Item item,String label,long added,long loss,boolean selected) {
        Row row() {
            return new Row(display(item,label),added,loss,selected);
        }
    }
    private static final class View {
        int created,serial,last,requests;
        boolean ready;
        Control control=Control.NONE;
        ExpeditionRecord.Offer offer;
        double chance,loss;
        List<Line> lines=List.of();
        View(int tick){ created=tick-10;last=tick; }
        Page page(int index) {
            int from=index*SIZE;
            if(from>0 && from>=lines.size())return empty("expired");
            return new Page("ok",chance,loss,index,lines.size(),
                    lines.subList(from,Math.min(lines.size(),from+SIZE)).stream().map(Line::row).toList(),control);
        }
    }
    private static Page empty(String status){return new Page(status,0,0,0,0,List.of());}
    public static void clear(ServerPlayer player){VIEWS.remove(player.getUUID());PENDING.remove(player.getUUID());}
    public static void stop(){VIEWS.clear();PENDING.clear();}
    public static void tick(net.minecraft.server.MinecraftServer server){
        if(VIEWS.isEmpty() && PENDING.isEmpty())return;
        int now=server.getTickCount();
        if(now%20==0)VIEWS.values().removeIf(v->now-v.created>=LIFE);
        if(PENDING.isEmpty())return;
        // An immediate click after opening waits out the normal ten-tick budget.
        // Don't delay another viewer who is already eligible.
        UUID id=null;
        for(UUID key:PENDING.keySet()){
            View v=VIEWS.get(key);
            if(v==null||now-v.created>=10){id=key;break;}
        }
        if(id==null)return;
        Query q=PENDING.remove(id);
        ServerPlayer player=server.getPlayerList().getPlayer(id);
        if(player!=null && player.isAlive() && !player.isRemoved() && !player.isSpectator())
            respond(q,player,VIEWS.computeIfAbsent(id,key->new View(now)),now);
    }

    // These counters are client-only, separate from integrated-server state. A late page cannot
    // replace the result of a newer refresh or land in a freshly reopened screen.
    private static int sequence,snapshot;
    public static void refresh(){snapshot=++sequence;AddonNetwork.send(new Query(sequence,snapshot,0,0));}
    public static void request(int page){AddonNetwork.send(new Query(++sequence,snapshot,page,0));}
    public static void change(long ticket){
        if(ticket==0)return;
        snapshot=++sequence;
        AddonNetwork.send(new Query(sequence,snapshot,0,ticket));
    }
    public static void register(Consumer<Object> client) {
        AddonNetwork.register(51,Query.class,(q,b)->{b.writeInt(q.serial);b.writeInt(q.snapshot);b.writeVarInt(q.page);b.writeLong(q.ticket);},
                b->new Query(b.readInt(),b.readInt(),b.readVarInt(),b.readLong()),NetworkDirection.PLAY_TO_SERVER,CustomsPackets::accept);
        AddonNetwork.register(52,Reply.class,(r,b)->{b.writeInt(r.serial);write(r.data,b);},
                b->new Reply(b.readInt(),read(b)),NetworkDirection.PLAY_TO_CLIENT,
                (r,p)->{if(r.serial==sequence)client.accept(r.data);});
    }

    private static void accept(Query q,ServerPlayer player) {
        if(q.page<0||q.page>=MAX/SIZE||player.isRemoved()||!player.isAlive()||player.isSpectator())return;
        int now=player.server.getTickCount();
        View view=VIEWS.computeIfAbsent(player.getUUID(),id->new View(now));
        if(view.last!=now){view.requests=0;view.last=now;}
        if(++view.requests>4)return;
        if(q.scan()){
            if((q.ticket==0&&now-view.created<10)||PENDING.containsKey(player.getUUID())||PENDING.size()>=32)
                AddonNetwork.send(player,new Reply(q.serial,empty("busy")));
            else PENDING.put(player.getUUID(),q);
            return;
        }
        respond(q,player,view,now);
    }
    private static void respond(Query q,ServerPlayer player,View view,int now) {
        Page result;
        try {
            if(!player.isHolding(CustomsSeal.ITEM.get())&&!Research.viewing(player)) result=empty("expired");
            else if(q.ticket!=0 && (!q.scan()||!view.ready||view.offer==null||q.ticket!=view.control.ticket()
                    ||now-view.created>=LIFE))result=empty("expired");
            else if(q.scan())result=scan(view,q,player,now);
            else if(!view.ready || q.snapshot!=view.serial || now-view.created>=LIFE || !ExpeditionService.active(player))
                result=empty("expired");
            else result=view.page(q.page);
        } catch(RuntimeException failure) {
            view.ready=false;
            Diagnostics.error("CUSTOMS_MANIFEST_FAILED",failure,"player",player.getUUID());
            result=empty("invalid");
        }
        AddonNetwork.send(player,new Reply(q.serial,result));
    }
    private static Page scan(View view,Query query,ServerPlayer player,int now) {
        var change=query.ticket==0?null:view.offer;
        view.created=now;view.ready=false;view.lines=List.of();
        view.offer=null;view.control=Control.NONE;
        var manifest=ExpeditionService.inspect(player,change);
        if(!manifest.status().equals("ok"))return empty(manifest.status());
        if(manifest.rows().size()>MAX)return empty("invalid");
        List<Line> lines=new ArrayList<>(manifest.rows().size());
        for(var row:manifest.rows()) {
            ItemStack stack=row.sample();
            lines.add(new Line(stack.getItem(),label(stack),row.added(),row.loss(),row.selected()));
        }
        view.offer=manifest.offer();
        long ticket=view.offer==null?0:java.util.concurrent.ThreadLocalRandom.current().nextLong(1,Long.MAX_VALUE);
        var sample=manifest.sample();
        view.control=new Control(manifest.mode(),display(sample.getItem(),label(sample)),ticket);
        view.lines=lines;view.serial=query.snapshot;view.chance=manifest.chance();view.loss=manifest.loss();view.ready=true;
        return view.page(0);
    }
    static void write(Page data,FriendlyByteBuf b) {
        b.writeUtf(data.status,16);b.writeDouble(data.chance);b.writeDouble(data.loss);
        b.writeVarInt(data.page);b.writeVarInt(data.total);b.writeVarInt(data.rows.size());
        for(Row row:data.rows){
            b.writeVarInt(Item.getId(row.sample.getItem()));
            b.writeUtf(row.sample.hasCustomHoverName()?row.sample.getHoverName().getString(NAME):"",NAME);
            b.writeVarLong(row.added);b.writeVarLong(row.loss);b.writeBoolean(row.selected);
        }
        var c=data.control;
        b.writeUtf(c.mode,16);b.writeVarInt(Item.getId(c.sample.getItem()));
        b.writeUtf(label(c.sample),NAME);b.writeLong(c.ticket);
    }
    static Page read(FriendlyByteBuf b) {
        String status=b.readUtf(16);double chance=b.readDouble(),loss=b.readDouble();
        int page=b.readVarInt(),total=b.readVarInt(),count=b.readVarInt();
        if(page<0||page>=MAX/SIZE||total<0||total>MAX||count<0||count>SIZE||
                count!=Math.min(SIZE,total-page*SIZE))throw new IllegalArgumentException("Invalid manifest page");
        List<Row> rows=new ArrayList<>(count);
        for(int i=0;i<count;i++) {
            Item item=Item.byId(b.readVarInt());
            rows.add(new Line(item,b.readUtf(NAME),b.readVarLong(),b.readVarLong(),b.readBoolean()).row());
        }
        var control=new Control(b.readUtf(16),display(Item.byId(b.readVarInt()),b.readUtf(NAME)),b.readLong());
        return new Page(status,chance,loss,page,total,rows,control);
    }
}
