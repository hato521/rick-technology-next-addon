/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code server/FailureFeedback.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.core;

/** One firing request can finish through a return value, a callback, or both. */
public final class FireOutcome {
    private boolean pending,complete,succeeded,claimed,heat,ignored;
    public void preparing() { if(!complete)pending=true; }
    public void success() { if(!complete){complete=true;succeeded=true;} }
    public void failure() { if(!complete)complete=true; }
    /** Native refresh/preparation guards absorb repeated input without making another shot. */
    public void ignore() { if(!complete){complete=true;ignored=true;} }
    public void overheated(){heat=true;failure();}
    public boolean heatFailure(){return heat&&!succeeded;}
    public void returned() { if(!pending&&!complete)failure(); }
    public boolean takeFailure() {
        if(!complete||succeeded||ignored||claimed)return false;
        claimed=true;return true;
    }
    public boolean pending() { return pending&&!complete; }
}
