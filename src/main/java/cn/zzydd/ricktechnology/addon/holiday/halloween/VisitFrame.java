package cn.zzydd.ricktechnology.addon.holiday.halloween;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** An appearance only. No remote inventory, entity id, interaction target or player input is transmitted. */
public record VisitFrame(long window, ResourceLocation level, UUID owner, Vec3 foot, float yaw, float pitch,
                         float head, float step, float stride, boolean crouch, boolean airborne,
                         int age, int life, Act act) {
    public enum Act { FOLLOW, WAIT, GREET, CURIOUS, CHECK, BECKON, WAVE, END }
    public record Glimpse(long window, boolean rescue) {}

    public void write(FriendlyByteBuf b) {
        b.writeLong(window);
        b.writeResourceLocation(level);
        b.writeUUID(owner);
        b.writeDouble(foot.x).writeDouble(foot.y).writeDouble(foot.z);
        b.writeFloat(yaw).writeFloat(pitch).writeFloat(head).writeFloat(step).writeFloat(stride);
        b.writeBoolean(crouch).writeBoolean(airborne);
        b.writeShort(age).writeShort(life);
        b.writeEnum(act);
    }

    public static VisitFrame read(FriendlyByteBuf b) {
        return new VisitFrame(b.readLong(), b.readResourceLocation(), b.readUUID(),
            new Vec3(b.readDouble(),b.readDouble(),b.readDouble()), b.readFloat(),b.readFloat(),b.readFloat(),
            b.readFloat(),b.readFloat(),b.readBoolean(),b.readBoolean(),b.readUnsignedShort(),b.readUnsignedShort(),b.readEnum(Act.class));
    }
}
