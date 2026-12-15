package cn.zzydd.ricktechnology.addon.core;

/** FailureFeedback uses one server-clock window for both sound and smoke.
 * A rejected repeat never extends the active animation; there is no periodic task or saved NBT.
 */
public final class FailureWindow {
    public static final int TICKS=20;
    private long started=Long.MIN_VALUE;
    public boolean begin(long now){
        if(started!=Long.MIN_VALUE&&now>=started&&now-started<TICKS)return false;
        started=now;return true;
    }
}
