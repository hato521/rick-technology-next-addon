package cn.zzydd.ricktechnology.addon.network;

import cn.zzydd.mcmod.rick_technology.network.WaypointListPayload;
import cn.zzydd.ricktechnology.addon.wheel.WheelService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.network.NetworkDirection;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** The server supplies a player's own list. A gesture can only commit the saved address it displayed. */
public final class WheelPackets {
    public record Open(int token, InteractionHand hand, int menu) {}
    public record End(int token) {}
    public record Select(int token, UUID point, ResourceLocation dimension, int x, int y, int z, boolean horizontal) {}
    public record Layout(int capacity, boolean custom, List<UUID> order) {
        public Layout { order = List.copyOf(order); }
        static Layout read(FriendlyByteBuf b) {
            return new Layout(b.readUnsignedByte(),b.readBoolean(),
                    b.readCollection(FriendlyByteBuf.limitValue(java.util.ArrayList::new,1000),FriendlyByteBuf::readUUID));
        }
        void write(FriendlyByteBuf b) {
            b.writeByte(capacity);b.writeBoolean(custom);b.writeCollection(order,FriendlyByteBuf::writeUUID);
        }
    }
    public record Save(int token, int revision, Layout layout) {}
    public record Data(int token, int revision, Layout layout, WaypointListPayload favorites, boolean locked) {}
    static void register(Consumer<Object> client) {
        var server=NetworkDirection.PLAY_TO_SERVER;
        AddonNetwork.register(39,Open.class,(p,b)->{b.writeVarInt(p.token);b.writeEnum(p.hand);b.writeInt(p.menu);},
                b->new Open(b.readVarInt(),b.readEnum(InteractionHand.class),b.readInt()),server,(p,s)->WheelService.open(s,p));
        AddonNetwork.register(40,End.class,(p,b)->b.writeVarInt(p.token),b->new End(b.readVarInt()),server,(p,s)->WheelService.end(s,p.token));
        AddonNetwork.register(41,Select.class,(p,b)->{b.writeVarInt(p.token);b.writeUUID(p.point);b.writeResourceLocation(p.dimension);
            b.writeInt(p.x);b.writeInt(p.y);b.writeInt(p.z);b.writeBoolean(p.horizontal);},
                b->new Select(b.readVarInt(),b.readUUID(),b.readResourceLocation(),b.readInt(),b.readInt(),b.readInt(),b.readBoolean()),
                server,(p,s)->WheelService.select(s,p));
        AddonNetwork.register(42,Save.class,(p,b)->{b.writeVarInt(p.token);b.writeVarInt(p.revision);p.layout.write(b);},
                b->new Save(b.readVarInt(),b.readVarInt(),Layout.read(b)),server,(p,s)->WheelService.save(s,p));
        AddonNetwork.register(43,Data.class,(p,b)->{b.writeVarInt(p.token);b.writeVarInt(p.revision);p.layout.write(b);
            WaypointListPayload.encode(p.favorites,b);b.writeBoolean(p.locked);},
                b->new Data(b.readVarInt(),b.readVarInt(),Layout.read(b),WaypointListPayload.decode(b),b.readBoolean()),
                NetworkDirection.PLAY_TO_CLIENT,(p,s)->client.accept(p));
    }
    private WheelPackets() {}
}
