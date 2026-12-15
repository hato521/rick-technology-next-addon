/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code config/AddonConfigFile.java}、{@code phase/VoidGunSelection.java}
 * {@code phase/VoidPhase.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.config;

/** Immutable server policy; all configured decimals have hundredth precision. */
public record VoidOptions(double base,double wall,double increaseSeconds,double increaseUses,
        int maxWallDepth,boolean toggle,boolean allowBreaking,int opacityPercent,
        int reflexPercent,int reflexCooldownSeconds,int reflexThermalSeconds) {
    public VoidOptions(double base,double wall,double interval,double increase,int depth,boolean toggle,boolean breaking,int opacity){
        this(base,wall,interval,increase,depth,toggle,breaking,opacity,15,8,3);
    }
    public VoidOptions(double base,double wall,double interval,double increase,int depth,boolean toggle,boolean breaking){
        this(base,wall,interval,increase,depth,toggle,breaking,50);
    }
    public VoidOptions(double base,double wall,double interval,double increase){this(base,wall,interval,increase,8,true,false);}
    public VoidOptions(double base,double wall,double interval,double increase,int depth){this(base,wall,interval,increase,depth,true,false);}
    public static final VoidOptions DEFAULTS=new VoidOptions(1,1,10,.5);
    public long intervalTicks(){return Math.max(1,Math.round(increaseSeconds*20));}
    public double rate(long elapsedTicks,boolean inside){return rate(elapsedTicks,inside,false);}
    /** At 20, 40 and 60 ticks the echo capacitor covers half of the base price only.
     * Preserve time spent in phase across changes of gun or server configuration. */
    public double rate(long elapsedTicks,boolean inside,boolean echo){
        long steps=increaseSeconds==0||increaseUses==0?0:elapsedTicks/intervalTicks();
        double baseFee=echo && elapsedTicks>=20 && elapsedTicks<=60 ? base*.5d : base;
        return Math.min(1_000_000_000d,baseFee+(inside?wall:0)+steps*increaseUses);
    }
    public static boolean toggleMode(Object raw,java.util.List<String> invalid){
        if(raw==null||"切换".equals(raw))return true;
        if("按下".equals(raw))return false;
        invalid.add("voidActivationMode");return DEFAULTS.toggle();
    }
}
