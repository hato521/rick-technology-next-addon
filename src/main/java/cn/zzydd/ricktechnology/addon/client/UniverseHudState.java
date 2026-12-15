package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.network.UniversePackets;
import net.minecraft.resources.ResourceLocation;

/** Bounded connection-local state, independent of actionbar notices and world time.
 * Client ticks pause with the game; server time/moon traits cannot change the 15+2 second clock. */
public final class UniverseHudState {
    public static final int HOLD_TICKS = 300, FADE_TICKS = 40;
    private UniversePackets.Enter entry;
    private UniversePackets.Border border;
    private int age;
    public void enter(UniversePackets.Enter value) { entry = value.active() ? value : null; age = 0; }
    public void border(UniversePackets.Border value) { border = value.text().getString().isEmpty() ? null : value; }
    public UniversePackets.Enter entry(ResourceLocation dimension) {
        return entry != null && entry.dimension().equals(dimension) ? entry : null;
    }
    public UniversePackets.Border border(ResourceLocation dimension) {
        return border != null && border.dimension().equals(dimension) ? border : null;
    }
    public boolean outside(ResourceLocation dimension, double x, double z) {
        var value = border(dimension);
        return value != null && (x < value.minX() || x >= value.maxX() || z < value.minZ() || z >= value.maxZ());
    }
    public void tick(ResourceLocation dimension) {
        if (entry(dimension) != null && age < HOLD_TICKS + FADE_TICKS) age++;
    }
    public int age() { return age; }
    public float alpha(float partial) {
        return entry == null ? 0 : Math.max(0, Math.min(1, (HOLD_TICKS + FADE_TICKS - age - partial) / FADE_TICKS));
    }
    public void clear() { entry = null; border = null; age = 0; }
}
