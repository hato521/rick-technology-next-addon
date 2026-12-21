package cn.zzydd.ricktechnology.addon.phase;

import cn.zzydd.ricktechnology.addon.config.VoidOptions;
import cn.zzydd.mcmod.rick_technology.api.GunDisplay;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** Pure clock/charge regression. World movement and the damage callback require the trial server. */
public final class PhaseResearchTest {
    private PhaseResearchTest() {}
    public static void main(String[] args) {
        verify();
        System.out.println("PHASE_RESEARCH_CLOCK_PASS");
    }

    private static void cueTiming() {
        var data = new CompoundTag();
        PhaseCharge.paidExit(data, 10, 20, false);
        assert !PhaseCharge.watching(data); // save copy only
        PhaseCharge.arm(data, PhaseCharge.SHORT);
        PhaseCharge.rescued(data, 12);
        PhaseCharge.arm(data, PhaseCharge.LONG);
        assert PhaseCharge.takeReady(data,69)==0;
        assert PhaseCharge.takeReady(data,70)==PhaseCharge.SHORT;
        assert PhaseCharge.takeReady(data,70)==0;
        PhaseCharge.paidExit(data,100,20,true);
        PhaseCharge.arm(data, PhaseCharge.SHORT);
        assert PhaseCharge.offerEcho(data,100);
        assert PhaseCharge.takeReady(data,160)==0;
        assert PhaseCharge.takeReady(data,3611)==0;
        assert PhaseCharge.takeReady(data,3612)==PhaseCharge.LONG;
        assert !PhaseCharge.watching(data);
        PhaseCharge.paidExit(data,4000,0,true);
        PhaseCharge.arm(data, PhaseCharge.SHORT);
        assert PhaseCharge.offerEcho(data,4000) && PhaseCharge.useEcho(data,4010);
        PhaseCharge.paidExit(data,4020,20,true);
        PhaseCharge.arm(data, PhaseCharge.SHORT);
        assert !PhaseCharge.offerEcho(data,4020);
        assert PhaseCharge.takeReady(data,4060)==0;
        assert PhaseCharge.takeReady(data,4080)==PhaseCharge.SHORT;
        PhaseCharge.rescued(data,5000);
        PhaseCharge.arm(data, PhaseCharge.LONG);
        PhaseCharge.paidExit(data,8540,10,false);
        PhaseCharge.arm(data, PhaseCharge.SHORT);
        assert PhaseCharge.takeReady(data,8600)==PhaseCharge.LONG;
        assert !PhaseCharge.watching(data);
        System.out.println("PHASE_SFX_TIMING_PASS");
    }

    public static void verify() {
        cueTiming();
        recovery();
        receipts();
        prices();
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

    private static void recovery() {
        CompoundTag old = new CompoundTag();
        assert PhaseCharge.load(old, 0) == 0 && PhaseCharge.reentryRemaining(old, 0) == 0;
        assert PhaseCharge.rescueRemaining(old, 0) == 0;
        PhaseCharge.rescued(old, 10);
        assert PhaseCharge.offerEcho(old, 10);
        assert PhaseCharge.rescueRemaining(old, 10) == 3600 && PhaseCharge.echoReady(old, 10);
        assert PhaseCharge.useEcho(old, 69) && PhaseCharge.remaining(old, 69) == 240;
        assert PhaseCharge.rescueRemaining(old, 3609) == 1 && PhaseCharge.rescueRemaining(old, 3610) == 0;
        for (int speed : new int[]{1, 2}) {
            PhaseCharge.paidExit(old, 4000, 500, speed == 2);
            CompoundTag reloaded = old.copy();
            PhaseCharge.interrupted(reloaded);
            for (int rest = 0; rest <= 600; rest++) {
                assert PhaseCharge.reentryRemaining(reloaded, 4000 + rest) == Math.max(0, 60 - rest);
                assert PhaseCharge.load(reloaded, 4000 + rest) == Math.max(0, 500 - speed * Math.max(0, rest - 60));
            }
        }
        PhaseCharge.paidExit(old, 0, Long.MAX_VALUE, true);
        assert PhaseCharge.load(old, Long.MAX_VALUE) == 0;
        assert PhaseCharge.load(old, Long.MAX_VALUE / 2) == 121;
        PhaseCharge.paidExit(old, 0, Long.MAX_VALUE, false);
        assert PhaseCharge.load(old, Long.MAX_VALUE) == 60;
        PhaseCharge.paidExit(old, 300, 0, true);
        assert PhaseCharge.reentryRemaining(old, 300) == 60 : "Zero-tick paid entry still counts";
        PhaseCharge.rescued(old, Long.MAX_VALUE - 1200);
        assert PhaseCharge.rescueRemaining(old, Long.MAX_VALUE - 1199) == 1199;
    }

    private static void receipts() {
        assert PhaseReadout.EXIT.time(61).equals("3.0s");
        assert PhaseReadout.EXIT.time(60).equals("3.0s");
        assert PhaseReadout.EXIT.time(59).equals("3.0s");
        assert PhaseReadout.EXIT.time(58).equals("2.9s");
        assert PhaseReadout.EXIT.time(1).equals("0.1s");
        assert PhaseReadout.EXIT.time(0).isEmpty();
        assert PhaseReadout.RESCUE.time(3601).equals("3:00");
        assert PhaseReadout.RESCUE.time(3600).equals("3:00");
        assert PhaseReadout.RESCUE.time(1200).equals("1:00");
        assert PhaseReadout.RESCUE.time(1180).equals("0:59");
        assert PhaseReadout.RESCUE.time(1).equals("0:01");
        assert PhaseReadout.RESCUE.time(0).isEmpty();
        var state=new CompoundTag();
        var first=new java.util.UUID(1,1);
        var second=new java.util.UUID(1,2);
        var later=new java.util.UUID(1,3);
        var bills=new java.util.ArrayList<>(java.util.List.of(first,second));
        PhaseCharge.rescued(state,1000);
        assert !PhaseReadout.RESCUE.paid(state,first) : "Old timers have no implied payer";
        PhaseReadout.RESCUE.save(state,bills);
        bills.add(later);
        PhaseCharge.paidExit(state,1100,100,false);
        PhaseReadout.EXIT.save(state,bills);
        PhaseReadout.previewAfterExit(state,true);
        state=state.copy();
        for(var id:bills) {
            assert PhaseReadout.EXIT.paid(state,id);
            assert PhaseReadout.RESCUE.paid(state,id)!=id.equals(later) : "Only the rescue bill qualifies";
        }
        for(int now=1000;now<=4600;now++) {
            int remaining=PhaseCharge.rescueRemaining(state,now);
            int expected=now<1060?1060-now:now>=1160 && now<1220?1220-now:now>=4500?4600-now:0;
            assert PhaseReadout.focusTicks(state,now,remaining)==expected : "Focus edge "+now;
        }
        PhaseReadout.EXIT.save(state,java.util.List.of());
        PhaseReadout.previewAfterExit(state,false);
        assert !PhaseReadout.EXIT.paid(state,first) : "A free re-entry replaces the previous receipt";
        assert PhaseReadout.RESCUE.paid(state,first);
        assert PhaseReadout.focusTicks(state,1160,3440)==0;
    }

    /** Called by the mapped and packaged inventory fixtures with a real upgraded green gun. */
    public static void physicalReceipts(Inventory inventory,ItemStack gun) {
        var player=(ServerPlayer)inventory.player;
        inventory.clearContent();
        var id=RefundService.identify(gun);
        var copy=gun.copy();
        PortalGunData.setFluid(copy,3,PortalGunTier.RICK);
        PortalGunData.setFluid(gun,20,PortalGunTier.RICK);
        inventory.setItem(0,copy);
        inventory.setItem(9,gun);
        var draws=VoidGunSelection.quote(inventory,ItemStack.EMPTY,PortalFluidBilling.wholeUses(10));
        assert draws.size()==1 && draws.get(0).gun()==gun;
        PortalFluidBilling.begin(gun);
        try { assert VoidGunSelection.debit(draws.get(0))==10; }
        finally { PortalFluidBilling.finish(gun); }
        assert PortalGunData.fluid(gun)==10 && PortalGunData.fluid(copy)==3;
        var state=new CompoundTag();
        PhaseCharge.rescued(state,100);
        var receipt=PhaseReadout.RESCUE;
        receipt.record(player,state,java.util.Map.of(gun,id));
        inventory.setItem(9,ItemStack.EMPTY);
        inventory.setItem(40,gun);
        var saved=state.copy();
        PhaseReadout.snapshot(player,saved,150,null);
        assert !state.equals(saved) : "Only the save copy carries the slot hint";
        inventory.setItem(0,copy.copy());
        inventory.setItem(40,gun.copy());
        PhaseReadout.restore(player,saved);
        assert state.equals(saved);
        var paid=inventory.getItem(40);
        var unpaid=inventory.getItem(0);
        assert receipt.matches(new GunDisplay(player,paid,InteractionHand.OFF_HAND),saved,id);
        assert !receipt.matches(new GunDisplay(player,unpaid,InteractionHand.MAIN_HAND),saved,id);
        inventory.setItem(0,paid);
        inventory.setItem(40,unpaid);
        assert receipt.matches(new GunDisplay(player,paid,InteractionHand.MAIN_HAND),saved,id);
        assert !receipt.matches(new GunDisplay(player,unpaid,InteractionHand.OFF_HAND),saved,id);
        inventory.clearContent();
        System.out.println("PASS phase receipts: 3 vs 20, real 10 debit, unpaid same-ID copy, save at slot 40 and swap after reload");
    }

    private static void prices() {
        VoidOptions options = VoidOptions.DEFAULTS;
        assert options.rate(500, 0, false, true) == 1;
        assert options.rate(500, 0, false, false) == 2;
        for (int tick : new int[]{20, 40, 60}) {
            assert options.rate(500 + tick, tick, true, true) == 2.5;
        }
        assert options.rate(580, 80, true, true) == 3;
        assert options.rescueRate(3599) == 10;
        assert options.rescueRate(3800) == 10.5;
        assert new VoidOptions(10.01, 1, 10, .5).rescueRate(401) == 11.01;
        assert new VoidOptions(.01, 0, 0, 10_000).rate(Long.MAX_VALUE, 20, false, true) == .005;
        assert new VoidOptions(1, 1, .01, 0).rate(Long.MAX_VALUE, true) == 2;
        assert new VoidOptions(10_000, 10_000, .01, 10_000).rate(Long.MAX_VALUE, true) == 1_000_000_000d;
    }
}
