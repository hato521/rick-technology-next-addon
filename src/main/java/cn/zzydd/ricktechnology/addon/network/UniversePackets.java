package cn.zzydd.ricktechnology.addon.network;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import java.util.Objects;

/** UniverseNetwork protocol 4. Display facts are server snapshots, never client generation inputs.
 * Linked: UniverseHud/UniverseVisuals consume Enter, UniverseHudState consumes Border. */
public final class UniversePackets {
    private UniversePackets() {}
    public record PortalWait(long request, boolean waiting) {
        public PortalWait { if (request <= 0) throw new IllegalArgumentException("Invalid portal request"); }
    }
    public record PortalCancel(long request) {
        public PortalCancel { if (request <= 0) throw new IllegalArgumentException("Invalid portal request"); }
    }
    public static void writePortalWait(PortalWait p, FriendlyByteBuf b) {
        b.writeLong(p.request()); b.writeBoolean(p.waiting());
    }
    public static PortalWait readPortalWait(FriendlyByteBuf b) { return new PortalWait(b.readLong(), b.readBoolean()); }
    public record Enter(ResourceLocation dimension, boolean active, Component title,
            Component description, int rgb, boolean visualTrait, CompoundTag traits) {
        public Enter {
            Objects.requireNonNull(dimension); Objects.requireNonNull(title);
            Objects.requireNonNull(description); Objects.requireNonNull(traits);
            rgb &= 0xFFFFFF;
            traits = traits.copy();
        }
    }
    /** Physical bounds, not the enlarged personal-pass wall sent to vanilla clients. */
    public record Border(ResourceLocation dimension, Component text,
            double minX, double minZ, double maxX, double maxZ) {
        public Border {
            Objects.requireNonNull(dimension); Objects.requireNonNull(text);
            if (!Double.isFinite(minX) || !Double.isFinite(minZ) || !Double.isFinite(maxX)
                    || !Double.isFinite(maxZ) || minX > maxX || minZ > maxZ)
                throw new IllegalArgumentException("Invalid universe HUD boundary");
        }
    }
    public static void writeRequest(UniverseNetwork.Request p, FriendlyByteBuf b) {
        b.writeVarInt(p.menu()); b.writeByte(p.hand()); b.writeUtf(p.action(), 16);
        b.writeUtf(p.argument(), 128); b.writeLong(p.revision()); b.writeVarInt(p.offset());
        b.writeBoolean(p.management()); b.writeByte(p.pageSize()); b.writeByte(p.dimension());
        b.writeUtf(p.tab(), 10); b.writeVarLong(p.sequence());
    }
    public static UniverseNetwork.Request readRequest(FriendlyByteBuf b) {
        return new UniverseNetwork.Request(b.readVarInt(), b.readUnsignedByte(), b.readUtf(16), b.readUtf(128),
            b.readLong(), b.readVarInt(), b.readBoolean(), b.readUnsignedByte(), b.readUnsignedByte(), b.readUtf(10), b.readVarLong());
    }
    public static void writeEnter(Enter p, FriendlyByteBuf b) {
        b.writeResourceLocation(p.dimension()); b.writeBoolean(p.active()); b.writeComponent(p.title());
        b.writeComponent(p.description()); b.writeInt(p.rgb()); b.writeBoolean(p.visualTrait()); b.writeNbt(p.traits());
    }
    public static Enter readEnter(FriendlyByteBuf b) {
        return new Enter(b.readResourceLocation(), b.readBoolean(), b.readComponent(),
            b.readComponent(), b.readInt(), b.readBoolean(), Objects.requireNonNull(b.readNbt()));
    }
    public static void writeBorder(Border p, FriendlyByteBuf b) {
        b.writeResourceLocation(p.dimension()); b.writeComponent(p.text());
        b.writeDouble(p.minX()); b.writeDouble(p.minZ()); b.writeDouble(p.maxX()); b.writeDouble(p.maxZ());
    }
    public static Border readBorder(FriendlyByteBuf b) {
        return new Border(b.readResourceLocation(), b.readComponent(),
            b.readDouble(), b.readDouble(), b.readDouble(), b.readDouble());
    }
}
