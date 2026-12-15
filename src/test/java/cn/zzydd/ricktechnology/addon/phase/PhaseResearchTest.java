package cn.zzydd.ricktechnology.addon.phase;

import net.minecraft.nbt.CompoundTag;

/** Pure clock/charge regression. World movement and the damage callback require the trial server. */
public final class PhaseResearchTest {
    private PhaseResearchTest() {}
    public static void main(String[] args) {
        verify();
        System.out.println("PHASE_RESEARCH_CLOCK_PASS");
    }

    public static void verify() {
        CompoundTag state = new CompoundTag();
        assert PhaseCharge.needsSample(state, 0);
        assert !PhaseCharge.reflect(state, 0, false, 1, 160) : "No random fallback on a damage call";
        PhaseCharge.prepare(state, 0.15);
        assert !PhaseCharge.reflect(state, 5, false, 0.15, 160);
        assert !PhaseCharge.needsSample(state, 5) && PhaseCharge.needsSample(state, 6);
        assert PhaseCharge.remaining(state, 5) == 0;
        PhaseCharge.prepare(state, Math.nextDown(0.15));
        assert PhaseCharge.reflect(state, 6, false, 0.15, 160);
        assert !PhaseCharge.reflect(state, 6, false, 1, 160) : "No duplicate on the same hit";
        PhaseCharge.prepare(state, 0.09);
        state = state.copy();
        PhaseCharge.interrupted(state);
        assert !PhaseCharge.needsSample(state, 100);
        assert PhaseCharge.remaining(state, 165) == 1;
        assert !PhaseCharge.reflect(state, 165, false, 1, 160);
        assert PhaseCharge.ready(state, 166, false);
        assert PhaseCharge.reflect(state, 166, true, 0.15, 160) : "A blocked attempt preserves the draw";
        PhaseCharge.prepare(state, 0.99);
        for(long time=167;time<500;time++)PhaseCharge.heatTick(state, time, true);
        assert !PhaseCharge.ready(state, 500, true);
        assert PhaseCharge.ready(state, 500, false) : "Fire lock must not block unrelated valid damage";
        PhaseCharge.heatTick(state, 501, false);
        PhaseCharge.heatTick(state, 540, true);
        assert PhaseCharge.hot(state);
        PhaseCharge.heatTick(state, 541, false);
        PhaseCharge.heatTick(state, 580, false);
        assert PhaseCharge.hot(state);
        PhaseCharge.heatTick(state, 581, false);
        assert !PhaseCharge.hot(state);
        assert !PhaseCharge.reflect(state, 581, true, 0.15, 160);
        assert PhaseCharge.hot(state) : "A miss still spends this heat episode";
        PhaseCharge.heatTick(state, 582, false);
        PhaseCharge.interrupted(state);
        PhaseCharge.heatTick(state, 1200, false);
        assert PhaseCharge.hot(state) : "Offline time does not prove separation from lava";
        assert !PhaseCharge.echoReady(state, 1200);
        assert PhaseCharge.offerEcho(state, 1200);
        assert PhaseCharge.echoReady(state, 1259) && !PhaseCharge.echoReady(state, 1260);
        assert !PhaseCharge.useEcho(state, 1260);
        assert PhaseCharge.offerEcho(state, 1270);
        assert PhaseCharge.useEcho(state, 1280);
        assert !PhaseCharge.useEcho(state, 1280);
        assert !PhaseCharge.offerEcho(state, 1519);
        assert PhaseCharge.offerEcho(state, 1520);
        PhaseCharge.interrupted(state);
        assert !PhaseCharge.echoReady(state, 1521);
        PhaseCharge.prepare(state, 0);
        assert !PhaseCharge.reflect(state, 1522, false, 0, 0);
        PhaseCharge.prepare(state, Math.nextDown(1d));
        assert PhaseCharge.reflect(state, 1523, false, 1, 0);
        assert !PhaseCharge.reflect(state, 1523, false, 1, 0);
        assert PhaseCharge.FLASH_TICKS == 6 && PhaseCharge.HEAT_TAIL == 10;
    }
}
