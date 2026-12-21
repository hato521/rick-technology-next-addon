package cn.zzydd.ricktechnology.addon.phase;

import cn.zzydd.ricktechnology.addon.config.PhaseSpeed;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;

/** Owner-only movement prediction. Never expose billing load past the end of the curve. */
public record PhaseSpeedSample(UUID player, long tick, int load, PhaseSpeed speed) {
    public PhaseSpeedSample {
        if (tick < 0 || load < 0 || load > speed.endTicks()) throw new IllegalArgumentException("Invalid phase clock");
    }

    public static PhaseSpeedSample capture(UUID player, long now, long load, boolean flash, PhaseSpeed speed) {
        // A pure reflex keeps the configured final penalty. Paid takeover takes a fresh load sample.
        int start = flash ? speed.endTicks() : (int)Math.max(0, Math.min(load, speed.endTicks()));
        return new PhaseSpeedSample(player, now, start, speed);
    }

    public double reduction(long now, boolean wall) {
        long elapsed = now <= tick ? 0 : Math.min(now - tick, speed.endTicks() - load);
        return speed.reduction(load + elapsed, wall);
    }

    public void write(FriendlyByteBuf b) {
        b.writeUUID(player);
        b.writeLong(tick);
        b.writeVarInt(load);
        b.writeByte(speed.boostPercent());
        b.writeVarInt(speed.boostSeconds());
        b.writeByte(speed.slowPercent());
        b.writeVarInt(speed.slowSeconds());
        b.writeByte(speed.wallPercent());
    }

    public static PhaseSpeedSample read(FriendlyByteBuf b) {
        return new PhaseSpeedSample(b.readUUID(), b.readLong(), b.readVarInt(),
                new PhaseSpeed(b.readUnsignedByte(), b.readVarInt(), b.readUnsignedByte(), b.readVarInt(), b.readUnsignedByte()));
    }
}
