package cn.zzydd.ricktechnology.addon.network;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.AdministratorOptions;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Only the current connection's checked preferences live on the server. Respawns keep the UUID. */
public final class GearSettings {
    private GearSettings(){}
    private static final Map<UUID,Personal> PLAYERS=new HashMap<>();
    public record Personal(int ping,int emergency,int gesture){
        public Personal{
            if(ping<1||ping>900)ping=0;
            if(emergency<1||emergency>5)emergency=0;
            if(gesture<0||gesture>2)gesture=0;
        }
        public void write(FriendlyByteBuf b){b.writeVarInt(ping).writeVarInt(emergency).writeVarInt(gesture);}
        public static Personal read(FriendlyByteBuf b){return new Personal(b.readVarInt(),b.readVarInt(),b.readVarInt());}
    }
    private static final Personal FOLLOW=new Personal(0,0,0);
    public static void received(Personal request,ServerPlayer p){
        if(!request.equals(PLAYERS.getOrDefault(p.getUUID(),FOLLOW))){
            PLAYERS.put(p.getUUID(),request);
            Diagnostics.info("GEAR_PREFERENCES","player",p.getUUID(),"ping",request.ping,"emergency",request.emergency,"gesture",request.gesture);
        }
    }
    public static void logout(ServerPlayer p){PLAYERS.remove(p.getUUID());}
    public static int ping(ServerPlayer p){
        int value=PLAYERS.getOrDefault(p.getUUID(),FOLLOW).ping;
        return value==0?AddonConfig.settings().pingTeleportSeconds():value;
    }
    public static int emergency(ServerPlayer p){
        int value=PLAYERS.getOrDefault(p.getUUID(),FOLLOW).emergency;
        return value==0?AddonConfig.settings().emergencyOpenTicks():value;
    }
    public static boolean toggle(ServerPlayer p){
        return switch(PLAYERS.getOrDefault(p.getUUID(),FOLLOW).gesture){
            case 1->false;case 2->true;default->AddonConfig.settings().voidPhase().toggle();
        };
    }
    public static boolean administrator(ServerPlayer p){
        return p.hasPermissions(2)||p.server.isSingleplayerOwner(p.getGameProfile());
    }
    public static Map<String,String> serverValues(ServerPlayer p){
        return administrator(p)?AdministratorOptions.snapshot(AddonConfig.settings()):Map.of();
    }
    public static void writeValues(FriendlyByteBuf b,Map<String,String> values){
        b.writeVarInt(values.size());
        values.forEach((key,value)->{b.writeUtf(key,64);b.writeUtf(value,48);});
    }
    public static Map<String,String> readValues(FriendlyByteBuf b){
        int size=b.readVarInt();
        if(size<0||size>AdministratorOptions.values().length)throw new IllegalArgumentException("Invalid settings count");
        var values=new LinkedHashMap<String,String>();
        for(int i=0;i<size;i++)if(values.put(b.readUtf(64),b.readUtf(48))!=null)throw new IllegalArgumentException("Duplicate setting");
        return Map.copyOf(values);
    }
    public record Save(int menu,int request,Map<String,String> changes){
        public void write(FriendlyByteBuf b){b.writeVarInt(menu).writeVarInt(request);writeValues(b,changes);}
        public static Save read(FriendlyByteBuf b){return new Save(b.readVarInt(),b.readVarInt(),readValues(b));}
    }
    public record Reply(int menu,int request,String error,Map<String,String> values){
        public void write(FriendlyByteBuf b){b.writeVarInt(menu).writeVarInt(request).writeUtf(error,160);writeValues(b,values);}
        public static Reply read(FriendlyByteBuf b){return new Reply(b.readVarInt(),b.readVarInt(),b.readUtf(160),readValues(b));}
    }
    public static void save(Save message,ServerPlayer p){
        String error="";
        boolean held=p.containerMenu instanceof UpgradeMenu menu&&menu.containerId==message.menu()
            &&menu.stillValid(p)&&p.getItemInHand(menu.hand())==menu.gun();
        if(!held||!administrator(p))error="管理权限或当前传送枪已改变";
        else try {
            AddonConfig.saveGear(message.changes());
            Diagnostics.info("GEAR_ADMIN_SAVED","owner",p.getUUID(),"fields",message.changes().keySet());
        }catch(IllegalArgumentException e){error=e.getMessage();}
        catch(java.io.IOException e){error="服务器配置写入失败";Diagnostics.error("GEAR_ADMIN_WRITE_FAILED",e,"owner",p.getUUID());}
        AddonNetwork.send(p,new Reply(message.menu(),message.request(),error,held?serverValues(p):Map.of()));
    }
}
