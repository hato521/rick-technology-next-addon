package cn.zzydd.ricktechnology.addon.citadel.recovery;

public final class RecoveryCycle {
    public enum State { UNAVAILABLE, OPEN, GRACE, PROTECTION, REPAIRING, FAILED }
    enum Mode { AUTOMATIC, UPGRADE, RETRY, MANUAL }
    enum Signal { NONE, GRACE_WARNING, PROTECTION_STARTED, START }

    static final int GRACE_TICKS = 3 * 60 * 20;
    static final int PROTECTION_TICKS = 15 * 60 * 20;
    static final int ATTEMPT_TICKS = 3 * 60 * 20;
    private static final int MANUAL_TICKS = 5 * 60 * 20;
    private static final int MAX_AUTOMATIC_ATTEMPTS = 3;

    private State state = State.OPEN;
    private Mode mode = Mode.AUTOMATIC;
    private int remaining;
    private int elapsed;
    private int failures;
    private String failure = "";
    private long revision;
    private boolean occupied;
    private boolean initialFinished;

    RecoveryCycle() {}

    record Snapshot(State state, Mode mode, int remaining, int elapsed, int failures, String failure,
                    long revision, boolean occupied, boolean initialFinished) {}

    RecoveryCycle(Snapshot snapshot) {
        state = snapshot.state();
        mode = snapshot.mode();
        remaining = snapshot.remaining();
        elapsed = snapshot.elapsed();
        failures = snapshot.failures();
        failure = snapshot.failure();
        revision = snapshot.revision();
        occupied = snapshot.occupied();
        initialFinished = snapshot.initialFinished();
        int maxRemaining = state == State.PROTECTION ? PROTECTION_TICKS
            : state == State.GRACE ? GRACE_TICKS : 0;
        if (state == null || mode == null || state == State.UNAVAILABLE || remaining < 0 || remaining > maxRemaining
            || elapsed < 0 || elapsed > attemptTicks() || failures < 0 || revision < 0) {
            throw new IllegalArgumentException("Invalid Citadel recovery cycle");
        }
    }

    Snapshot snapshot() {
        return new Snapshot(state, mode, remaining, elapsed, failures, failure, revision, occupied, initialFinished);
    }

    State state() { return state; }
    Mode mode() { return mode; }
    long revision() { return revision; }
    int failures() { return failures; }
    String failure() { return failure; }
    int elapsed() { return elapsed; }
    int remaining() { return remaining; }
    boolean open() { return state == State.OPEN || state == State.GRACE || state == State.PROTECTION; }
    boolean repairing() { return state == State.REPAIRING; }
    boolean full() { return mode != Mode.AUTOMATIC; }
    boolean fast() { return mode == Mode.MANUAL; }
    boolean initialFinished() { return initialFinished; }

    boolean recordOccupied(boolean value) {
        if (occupied == value) return false;
        occupied = value;
        revision++;
        return true;
    }

    Signal waitTick(boolean effective, boolean occupiedNow, boolean blocks, boolean residue) {
        recordOccupied(occupiedNow);
        if (!open()) return Signal.NONE;
        if (occupiedNow || (!blocks && !residue)) {
            transition(State.OPEN, 0);
            return Signal.NONE;
        }
        if (state == State.OPEN) transition(State.GRACE, GRACE_TICKS);
        if (!effective) return Signal.NONE;
        if (state == State.GRACE) {
            if (--remaining == 60 * 20) return Signal.GRACE_WARNING;
            if (remaining > 0) return Signal.NONE;
            if (residue) {
                transition(State.PROTECTION, PROTECTION_TICKS);
                return Signal.PROTECTION_STARTED;
            }
        } else if (residue && --remaining > 0) {
            return Signal.NONE;
        }
        begin(Mode.AUTOMATIC);
        return Signal.START;
    }

    void begin(Mode requestedMode) {
        revision++;
        state = State.REPAIRING;
        mode = requestedMode;
        remaining = 0;
        elapsed = 0;
        initialFinished = false;
    }

    int attemptTicks() { return fast() ? MANUAL_TICKS : ATTEMPT_TICKS; }

    void workTick() { if (!initialFinished && elapsed < attemptTicks()) elapsed++; }

    boolean deadlineReached() { return !initialFinished && elapsed >= attemptTicks(); }

    void finishInitial() { initialFinished = true; }

    boolean fail(String cause, boolean usableTemplate) {
        failure = cause;
        failures++;
        if (usableTemplate && mode != Mode.MANUAL && failures < MAX_AUTOMATIC_ATTEMPTS) {
            begin(Mode.RETRY);
            return true;
        }
        transition(State.FAILED, 0);
        return false;
    }

    void complete() {
        mode = Mode.AUTOMATIC;
        failures = 0;
        failure = "";
        elapsed = 0;
        initialFinished = false;
        transition(State.OPEN, 0);
    }

    private void transition(State change, int ticks) {
        if (state != change) revision++;
        state = change;
        remaining = ticks;
    }
}
