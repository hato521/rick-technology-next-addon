package cn.zzydd.ricktechnology.addon.phase;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The capacitor belongs to the player, including across gun changes, relog and re-selection.
 * Use the server overworld clock; write only on edges, never decrement timers in live NBT.
 */
final class PhaseCharge {
    static final int FLASH_TICKS = 6, HEAT_TAIL = 10, SAFE_TICKS = 40;
    static final int REENTRY_TICKS = 60, RESCUE_TICKS = 180 * 20;
    static final int ECHO_WINDOW = REENTRY_TICKS, ECHO_RECHARGE = 240;
    private static final String NEXT = "sample", PREPARE = "prepareAfter", RECHARGE = "readyAt";
    private static final String HEAT = "hot", DRY = "clearSince", ECHO = "echoUntil";
    private static final String RESCUE = "rescueUntil", EXIT = "paidExit", LOAD = "loadTicks", FAST = "fastRecovery";

    private PhaseCharge() {}

    // Arm once per real transition, never from a save snapshot or a gun being picked up.
    // The existing clocks are authoritative. No ticking values are written to disk.
    private static final String CUES = "readyCues";
    static final int SHORT = 1, LONG = 2;
    static void arm(CompoundTag state, int bit) {
        state.putByte(CUES, (byte)(state.getByte(CUES) | bit));
    }
    private static void disarm(CompoundTag state, int bits) {
        int left = state.getByte(CUES) & ~bits;
        if (left == 0) state.remove(CUES);
        else state.putByte(CUES, (byte)left);
    }
    static boolean watching(CompoundTag state) { return state.contains(CUES); }

    static int takeReady(CompoundTag state, long now) {
        int armed = state.getByte(CUES), due = 0;
        if ((armed & SHORT) != 0 && reentryRemaining(state, now) == 0) due |= SHORT;
        if ((armed & LONG) != 0 && rescueRemaining(state, now) == 0) due |= LONG;
        if (due != 0) disarm(state, due);
        return (due & LONG) != 0 ? LONG : due; // Simultaneous expiry uses the louder cue once.
    }

    // Only non-negative overworld game time is meaningful here. Saturate instead of wrapping.
    private static long later(long now, int ticks) {
        return Math.min(Math.max(0, now), Long.MAX_VALUE - ticks) + ticks;
    }

    private static int until(long deadline, long now) {
        return deadline <= Math.max(0, now) ? 0
                : (int)Math.min(Integer.MAX_VALUE, deadline - Math.max(0, now));
    }

    static int remaining(CompoundTag state, long now) {
        return until(state.getLong(RECHARGE), now);
    }

    // Rescue does not spend either research skill's shared charge or an open echo window.
    static int rescueRemaining(CompoundTag state, long now) {
        return until(state.getLong(RESCUE), now);
    }

    static void rescued(CompoundTag state, long now) {
        state.putLong(RESCUE, later(now, RESCUE_TICKS));
    }

    static void paidExit(CompoundTag state, long now, long ticks, boolean fast) {
        state.putLong(EXIT, Math.max(0, now));
        state.putLong(LOAD, Math.max(0, ticks));
        // Changing research during rest must not reprice time already spent out of phase.
        state.putBoolean(FAST, fast);
    }

    static long rest(CompoundTag state, long now) {
        if (!state.contains(EXIT, Tag.TAG_LONG) || state.getLong(EXIT) < 0) return -1;
        return Math.max(0, Math.max(0, now) - state.getLong(EXIT));
    }

    static int reentryRemaining(CompoundTag state, long now) {
        long rest = rest(state, now);
        return rest < 0 ? 0 : (int)Math.max(0, REENTRY_TICKS - rest);
    }

    static long load(CompoundTag state, long now) {
        long ticks = Math.max(0, state.getLong(LOAD));
        long rest = rest(state, now);
        if (rest < 0) return 0;
        long recovery = Math.max(0, rest - REENTRY_TICKS);
        // Two bounded subtractions also work beyond Long.MAX_VALUE / 2.
        ticks = Math.max(0, ticks - recovery);
        return state.getBoolean(FAST) ? Math.max(0, ticks - recovery) : ticks;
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
        state.putLong(PREPARE, later(now, 1));
        if (hot) {
            state.putBoolean(HEAT, true);
            state.remove(DRY);
        }
        if (!(sample < probability)) return false;
        state.putLong(RECHARGE, later(now, recharge));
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
        state.putLong(ECHO, later(now, ECHO_WINDOW));
        // The window and reentry delay end on the very same tick. Decide at grant time.
        disarm(state, SHORT);
        return true;
    }

    static boolean echoReady(CompoundTag state, long now) { return until(state.getLong(ECHO), now) != 0; }

    static boolean useEcho(CompoundTag state, long now) {
        if (!echoReady(state, now)) return false;
        state.remove(ECHO);
        state.putLong(RECHARGE, later(now, ECHO_RECHARGE));
        return true;
    }

    static void interrupted(CompoundTag state) {
        // A disconnect is not 40 ticks of proven safety. Echo requires a live input window.
        state.remove(DRY);
        state.remove(ECHO);
    }
}
