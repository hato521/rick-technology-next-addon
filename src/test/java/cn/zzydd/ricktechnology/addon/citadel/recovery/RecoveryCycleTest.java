package cn.zzydd.ricktechnology.addon.citadel.recovery;

public final class RecoveryCycleTest {
    public static void main(String[] arguments) {
        waitAndProtect();
        currentTimers();
        itemOnlyAndReentry();
        retriesAndRestart();
        occupancyAndDeadline();
        System.out.println("PASS RecoveryCycleTest");
    }

    private static void waitAndProtect() {
        RecoveryCycle cycle = new RecoveryCycle();
        equal(RecoveryCycle.Signal.NONE, cycle.waitTick(false, false, true, true));
        equal(RecoveryCycle.State.GRACE, cycle.state());
        equal(3600, cycle.remaining());
        for (int tick = 0; tick < 2399; tick++) cycle.waitTick(true, false, true, true);
        equal(1201, cycle.remaining());
        equal(RecoveryCycle.Signal.GRACE_WARNING, cycle.waitTick(true, false, true, true));
        for (int tick = 0; tick < 1199; tick++) cycle.waitTick(true, false, true, true);
        equal(RecoveryCycle.Signal.PROTECTION_STARTED, cycle.waitTick(true, false, true, true));
        equal(18000, cycle.remaining());
        for (int tick = 0; tick < 17999; tick++) cycle.waitTick(true, false, true, true);
        equal(1, cycle.remaining());
        cycle = new RecoveryCycle(cycle.snapshot());
        equal(RecoveryCycle.Signal.NONE, cycle.waitTick(false, false, true, true));
        equal(RecoveryCycle.Signal.START, cycle.waitTick(true, false, true, true));
    }

    private static void itemOnlyAndReentry() {
        RecoveryCycle cycle = new RecoveryCycle();
        for (int tick = 0; tick < 3600; tick++) cycle.waitTick(true, false, false, true);
        equal(RecoveryCycle.State.PROTECTION, cycle.state());
        cycle.waitTick(true, true, false, true);
        equal(RecoveryCycle.State.OPEN, cycle.state());
        cycle.waitTick(true, false, false, true);
        equal(3599, cycle.remaining());
        for (int tick = 0; tick < 3599; tick++) cycle.waitTick(true, false, false, true);
        equal(RecoveryCycle.Signal.NONE, cycle.waitTick(true, false, false, false));
        equal(RecoveryCycle.State.OPEN, cycle.state());
        for (int tick = 0; tick < 3600; tick++) cycle.waitTick(true, false, true, true);
        equal(RecoveryCycle.Signal.START, cycle.waitTick(true, false, true, false));
        equal(RecoveryCycle.Mode.AUTOMATIC, cycle.mode());
    }

    private static void retriesAndRestart() {
        RecoveryCycle cycle = new RecoveryCycle();
        cycle.begin(RecoveryCycle.Mode.UPGRADE);
        equal(true, cycle.fail("template-read", true));
        cycle = new RecoveryCycle(cycle.snapshot());
        equal(1, cycle.failures());
        equal(RecoveryCycle.Mode.RETRY, cycle.mode());
        equal(true, cycle.fail("chunk-save", true));
        cycle = new RecoveryCycle(cycle.snapshot());
        equal(false, cycle.fail("timeout", true));
        equal(3, cycle.failures());
        equal(RecoveryCycle.State.FAILED, cycle.state());
        cycle.begin(RecoveryCycle.Mode.MANUAL);
        equal(false, cycle.fail("chunk-save", true));
        equal(RecoveryCycle.State.FAILED, cycle.state());
        cycle.begin(RecoveryCycle.Mode.MANUAL);
        cycle.complete();
        equal(RecoveryCycle.State.OPEN, cycle.state());
        equal(0, cycle.failures());
    }

    private static void occupancyAndDeadline() {
        RecoveryCycle cycle = new RecoveryCycle();
        cycle.begin(RecoveryCycle.Mode.AUTOMATIC);
        long workRevision = cycle.revision();
        for (int tick = 0; tick < 3599; tick++) {
            cycle.workTick();
            equal(false, cycle.deadlineReached());
        }
        equal(workRevision, cycle.revision());
        cycle.recordOccupied(true);
        equal(workRevision + 1, cycle.revision());
        cycle = new RecoveryCycle(cycle.snapshot());
        cycle.workTick();
        equal(true, cycle.deadlineReached());
        cycle.finishInitial();
        for (int tick = 0; tick < 6000; tick++) cycle.workTick();
        equal(false, cycle.deadlineReached());
    }

    private static void currentTimers() {
        var saved = new RecoveryCycle.Snapshot(RecoveryCycle.State.PROTECTION, RecoveryCycle.Mode.AUTOMATIC,
            15600, 0, 0, "", 4, false, false);
        equal(saved, new RecoveryCycle(saved).snapshot());
        var manual = new RecoveryCycle.Snapshot(RecoveryCycle.State.REPAIRING, RecoveryCycle.Mode.MANUAL,
            0, 4800, 0, "", 7, false, false);
        equal(manual, new RecoveryCycle(manual).snapshot());
    }

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
