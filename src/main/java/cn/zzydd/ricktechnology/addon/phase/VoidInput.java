/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code phase/VoidPhase.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.phase;

/** Server-side input latch, including the first release after a lethal auto-entry. */
public final class VoidInput {
    public enum Action { NONE,ENTER,EXIT }
    private boolean down,releaseArmed;
    public void autoEntered(){releaseArmed=false;}
    public Action update(boolean pressed,boolean active,boolean toggle){
        if(pressed==down)return Action.NONE;
        down=pressed;
        if(toggle)return pressed?(active?Action.EXIT:Action.ENTER):Action.NONE;
        if(pressed){releaseArmed=true;return active?Action.NONE:Action.ENTER;}
        boolean exit=active&&releaseArmed;releaseArmed=false;
        return exit?Action.EXIT:Action.NONE;
    }
}
