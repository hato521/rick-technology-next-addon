package cn.zzydd.ricktechnology.addon.phase;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The capacitor belongs to the player, including across gun changes, relog and re-selection.
 * Use the server overworld clock; write only on edges, never decrement timers in live NBT.
 */
final class PhaseCharge {
    static final int FLASH_TICKS = 6, HEAT_TAIL = 10, SAFE_TICKS = 40;
    static final int ECHO_WINDOW = 60, ECHO_RECHARGE = 240;
    private static final String NEXT = "sample", PREPARE = "prepareAfter", RECHARGE = "readyAt";
    private static final String HEAT = "hot", DRY = "clearSince", ECHO = "echoUntil";

    private PhaseCharge() {}

    static int remaining(CompoundTag state, long now) {
        return (int)Math.min(Integer.MAX_VALUE, Math.max(0, state.getLong(RECHARGE) - now));
    }

    static boolean pending(CompoundTag state) { return state.contains(PREPARE, Tag.TAG_LONG); }

    static boolean needsSample(CompoundTag state, long now) {
        return !state.contains(NEXT, Tag.TAG_DOUBLE) && now >= state.getLong(PREPARE);
    }

    static void prepare(CompoundTag state, double sample) {
        state.putDouble(NEXT, sample);
        state.remove(PREPARE);
    }

    static boolean ready(CompoundTag state, long now, boolean hot) {
        return state.contains(NEXT, Tag.TAG_DOUBLE) && remaining(state, now) == 0 && !(hot && hot(state));
    }

    /** Consume one pre-drawn value. An uncharged capacitor or a repeated heat hit spends nothing. */
    static boolean reflect(CompoundTag state, long now, boolean hot, double probability, int recharge) {
        if (!ready(state, now, hot)) return false;
        double sample = state.getDouble(NEXT);
        state.remove(NEXT);
        // Do not move the next RNG draw onto the same damage tick, even for nested damage callbacks.
        state.putLong(PREPARE, now + 1);
        if (hot) {
            state.putBoolean(HEAT, true);
            state.remove(DRY);
        }
        if (!(sample < probability)) return false;
        state.putLong(RECHARGE, now + recharge);
        return true;
    }

    static boolean hot(CompoundTag state) { return state.getBoolean(HEAT); }

    static void heatTick(CompoundTag state, long now, boolean danger) {
        if (!hot(state)) return;
        if (danger) {
            if (state.contains(DRY)) state.remove(DRY);
        } else if (!state.contains(DRY)) {
            state.putLong(DRY, now);
        } else if (now - state.getLong(DRY) >= SAFE_TICKS) {
            state.remove(HEAT);
            state.remove(DRY);
        }
    }

    static boolean offerEcho(CompoundTag state, long now) {
        if (remaining(state, now) != 0 || echoReady(state, now)) return false;
        state.putLong(ECHO, now + ECHO_WINDOW);
        return true;
    }

    static boolean echoReady(CompoundTag state, long now) { return now < state.getLong(ECHO); }

    static boolean useEcho(CompoundTag state, long now) {
        if (!echoReady(state, now)) return false;
        state.remove(ECHO);
        state.putLong(RECHARGE, now + ECHO_RECHARGE);
        return true;
    }

    static void interrupted(CompoundTag state) {
        // A disconnect is not 40 ticks of proven safety, and the free re-entry is a live gesture.
        state.remove(DRY);
        state.remove(ECHO);
    }
}
