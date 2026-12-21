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
        int reflexPercent,int reflexCooldownSeconds,int reflexThermalSeconds,PhaseSpeed speed) {
    public VoidOptions(double base,double wall,double interval,double increase,int depth,boolean toggle,boolean breaking,int opacity){
        this(base,wall,interval,increase,depth,toggle,breaking,opacity,15,8,3,PhaseSpeed.DEFAULTS);
    }
    public VoidOptions(double base,double wall,double interval,double increase,int depth,boolean toggle,boolean breaking){
        this(base,wall,interval,increase,depth,toggle,breaking,50);
    }
    public VoidOptions(double base,double wall,double interval,double increase){this(base,wall,interval,increase,8,true,false);}
    public VoidOptions(double base,double wall,double interval,double increase,int depth){this(base,wall,interval,increase,depth,true,false);}
    public static final VoidOptions DEFAULTS=new VoidOptions(1,1,10,.5);
    private static final double MAX_RATE = 1_000_000_000d;
    private static final double RESCUE_MINIMUM = 10d;
    public long intervalTicks(){return Math.max(1,Math.round(increaseSeconds*20));}
    public double rate(long ticks,boolean inside){return rate(ticks,ticks,inside,false);}
    public double rate(long ticks,boolean inside,boolean echo){return rate(ticks,ticks,inside,echo);}

    /** Load sets the price tier. Only this session's clock grants discounts and schedules renewals.
     * Multiplication is in double, clamped before conversion to the base's 1/10000-use units. */
    public double rate(long loadTicks,long sessionTicks,boolean inside,boolean echo){
        long steps=increaseSeconds==0||increaseUses==0?0:Math.max(0,loadTicks)/intervalTicks();
        double baseFee=base;
        if(echo){
            if(sessionTicks==0)baseFee=0;
            else if(sessionTicks==20||sessionTicks==40||sessionTicks==60)baseFee=base*.5d;
        }
        return Math.min(MAX_RATE,baseFee+(inside?wall:0)+steps*increaseUses);
    }
    public double rescueRate(long loadTicks){return Math.max(RESCUE_MINIMUM,rate(loadTicks,false));}
    public static boolean toggleMode(Object raw,java.util.List<String> invalid){
        if(raw==null||"切换".equals(raw))return true;
        if("按下".equals(raw))return false;
        invalid.add("voidActivationMode");return DEFAULTS.toggle();
    }
}
