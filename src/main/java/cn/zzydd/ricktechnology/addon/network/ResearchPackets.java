package cn.zzydd.ricktechnology.addon.network;

import cn.zzydd.ricktechnology.addon.research.Research;
import cn.zzydd.ricktechnology.addon.research.Study;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkDirection;

/** Only the server issues a session and its revision. Clients request one change at a time. */
public final class ResearchPackets {
    private ResearchPackets(){}
    public enum Action { OPEN, CLOSE, CHOOSE, TOGGLE, DOWNLOAD }
    public enum From { UPGRADE, ERASER, LAB }
    public enum Status { OPENED, OK, NO_POINT, NO_ERASER, BUSY, READING, LEARNED, EXPIRED, CHANGED, FINISHED, CONFIG, MOVING }
    public record Request(long session,int revision,Action action,int index,int value){
        void write(FriendlyByteBuf b){
            b.writeLong(session);b.writeVarInt(revision);b.writeEnum(action);b.writeVarInt(index);b.writeVarInt(value);
        }
        static Request read(FriendlyByteBuf b){
            return new Request(b.readLong(),b.readVarInt(),b.readEnum(Action.class),b.readVarInt(),b.readVarInt());
        }
    }
    public record View(long session,int revision,From from,int menu,Study study,int erasers,
                       int cooldown,int chance,int seconds,int heatSeconds,int normalLayerTicks,int fastLayerTicks,Status status){
        void write(FriendlyByteBuf b){
            b.writeLong(session);b.writeVarInt(revision);b.writeEnum(from);b.writeVarInt(menu);
            b.writeByte(study.earned());b.writeByte(study.choices());b.writeByte(study.usedFree());
            b.writeBoolean(study.automatic());b.writeVarInt(erasers);
            b.writeVarInt(cooldown);b.writeByte(chance);b.writeVarInt(seconds);b.writeByte(heatSeconds);
            b.writeVarInt(normalLayerTicks);b.writeVarInt(fastLayerTicks);
            b.writeEnum(status);
        }
        static View read(FriendlyByteBuf b){
            long token=b.readLong();int revision=b.readVarInt();From origin=b.readEnum(From.class);int menu=b.readVarInt();
            Study state=new Study(b.readUnsignedByte(),b.readUnsignedByte(),b.readUnsignedByte(),b.readBoolean());
            return new View(token,revision,origin,menu,state,b.readVarInt(),b.readVarInt(),b.readUnsignedByte(),
                    b.readVarInt(),b.readUnsignedByte(),b.readVarInt(),b.readVarInt(),b.readEnum(Status.class));
        }
    }
    public static void register(Consumer<Object> client){
        AddonNetwork.register(49,Request.class,Request::write,Request::read,NetworkDirection.PLAY_TO_SERVER,Research::accept);
        AddonNetwork.register(50,View.class,View::write,View::read,NetworkDirection.PLAY_TO_CLIENT,(v,s)->client.accept(v));
    }
}
