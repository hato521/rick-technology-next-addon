/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/ConfigPresentation.java}、{@code config/ConfigValues.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code config/AddonConfigFile.java}、{@code emergency/AftermathEffects.java}
 * {@code emergency/EffectBundle.java}、{@code emergency/HeatLedger.java}、{@code emergency/AftermathMilkProtection.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.config;

import java.math.BigDecimal;
import java.util.*;

/** Immutable server policy; registry resolution is deferred until the server can resolve effects. */
public record EmergencyAftermathOptions(boolean enabled,double windowMinutes,int threshold,
        List<EffectSpec> effects,double penaltyMinutes) {
    public static final String MINUTES_KEY="emergencyAftermathMinutes",USES_KEY="emergencyAftermathUses",
        EFFECTS_KEY="emergencyAftermathEffects",PENALTY_KEY="emergencyOverheatPenaltyMinutes";
    public static final int MAX_EFFECTS=64,MAX_USES=1_000_000,MAX_EFFECT_SECONDS=1_000_000;
    public static final double MIN_MINUTES=.1,MAX_MINUTES=10080,MAX_PENALTY_MINUTES=10000;
    public static final EmergencyAftermathOptions DEFAULTS=new EmergencyAftermathOptions(true,10,3,List.of(
        new EffectSpec("minecraft:slowness",4,180),new EffectSpec("minecraft:blindness",1,60),
        new EffectSpec("minecraft:nausea",2,180),new EffectSpec("minecraft:hunger",2,180),
        new EffectSpec("minecraft:weakness",2,180),new EffectSpec("minecraft:mining_fatigue",2,180),
        new EffectSpec("minecraft:poison",2,120)),3);

    /** Level is user-facing (I=1); the vanilla amplifier is zero-based. */
    public record EffectSpec(String id,int level,int seconds) {
        public int amplifier(){return level-1;}
        public int durationTicks(){return seconds*20;}
    }
    public EmergencyAftermathOptions { effects=List.copyOf(effects); }
    public EmergencyAftermathOptions(boolean enabled,double minutes,int threshold,List<EffectSpec> effects) {
        this(enabled,minutes,threshold,effects,3);
    }
    public long windowTicks(){return Math.max(1,Math.round(windowMinutes*1200));}
    public long penaltyTicks(){return penaltyMinutes<=0?0:Math.max(1,Math.round(penaltyMinutes*1200));}

    static EmergencyAftermathOptions parse(Object minutes,Object uses,Object effects,Object penalty,String source,List<String> invalid) {
        boolean enabled=!Boolean.FALSE.equals(minutes);
        double duration=enabled?minutes(MINUTES_KEY,minutes,source,10,MIN_MINUTES,MAX_MINUTES,invalid):10;
        int threshold=ConfigValues.integer(USES_KEY,uses,source,DEFAULTS.threshold(),1,MAX_USES,invalid);
        double penaltyMinutes=Boolean.FALSE.equals(penalty)?0:
            minutes(PENALTY_KEY,penalty,source,3,0,MAX_PENALTY_MINUTES,invalid);
        return new EmergencyAftermathOptions(enabled,duration,threshold,effects(effects,invalid),penaltyMinutes);
    }
    /** Exact bounds reject decimals that would round into range and wrapped NightConfig integers. */
    private static double minutes(String key,Object raw,String source,double fallback,double min,double max,List<String> invalid) {
        if(raw==null)return fallback;
        if(raw instanceof Number number)try {
            String token=ConfigPresentation.scalarToken(source,key);
            if(token.matches("[+-]?[0-9](?:_?[0-9])*(?:\\.[0-9](?:_?[0-9])*)?(?:[eE][+-]?[0-9](?:_?[0-9])*)?")) {
                BigDecimal exact=new BigDecimal(token.replace("_",""));double value=exact.doubleValue();
                if(exact.compareTo(BigDecimal.valueOf(min))>=0&&exact.compareTo(BigDecimal.valueOf(max))<=0
                    &&Double.isFinite(value)&&!(exact.signum()>0&&value==0)&&Double.compare(value,number.doubleValue())==0)return value;
            }
        }catch(NumberFormatException ignored){}
        invalid.add(key);return fallback;
    }
    private static List<EffectSpec> effects(Object raw,List<String> invalid) {
        if(raw==null)return DEFAULTS.effects();
        if(!(raw instanceof List<?> entries)||entries.size()>MAX_EFFECTS) {
            invalid.add(EFFECTS_KEY);return DEFAULTS.effects();
        }
        List<EffectSpec> result=new ArrayList<>();
        for(int index=0;index<entries.size();index++) {
            EffectSpec effect=effect(entries.get(index));
            if(effect==null)invalid.add(EFFECTS_KEY+"["+index+"]");else result.add(effect);
        }
        return List.copyOf(result);
    }
    private static EffectSpec effect(Object raw) {
        if(!(raw instanceof String text)||text.length()>1024)return null;
        String[] fields=text.split(",",-1);
        if(fields.length!=3)return null;
        String id=fields[0].strip(),level=fields[1].strip(),seconds=fields[2].strip();
        if(!id.matches("[a-z0-9_.-]+:[a-z0-9/._-]+")||!level.matches("[0-9]+")||!seconds.matches("[0-9]+"))return null;
        try {
            int parsedLevel=Integer.parseInt(level),parsedSeconds=Integer.parseInt(seconds);
            if(parsedLevel>=1&&parsedLevel<=256&&parsedSeconds>=1&&parsedSeconds<=MAX_EFFECT_SECONDS)
                return new EffectSpec(id,parsedLevel,parsedSeconds);
        }catch(NumberFormatException ignored){}
        return null;
    }

    static Map<String,String> templates() {
        Map<String,String> options=new LinkedHashMap<>();
        options.put(MINUTES_KEY,"""
            #紧急传送后遗症总热量冷却时间(分钟)。默认:10。设false关闭紧急传送后遗症总开关。(即不触发后遗症)
            # 允许 0.1~10080（可小数）；仅布尔 false 关闭，true、字符串和非法数值回退 10。
            # 热量逐枪独立保存；每对紧急门仅开门者本人第一次成功穿过时，为开门的那把枪增加热量。
            # 双端共享一次计热资格；关门前再次往返不再计入。开门失败、他人穿门不计入也不消耗资格，换枪不会转移热量。
            # 按总冷却时间/允许热量层数逐层冷却；首次成功穿门开始冷却，默认每 4000 tick（20 TPS 时 3 分 20 秒）消退一层。
            # 热量按服务端主世界 tick 继续冷却；离开背包、放箱子、丢地上或持有人离线均不暂停，停服时暂停。
            # 热量已满时首次成功穿过下一对新紧急门立即触发后遗症并清空该枪热量；默认热量未消退时，第 4 对门触发。
            # 红色热量叠层按整数百分比四舍五入显示；只对显示取整，实际冷却保留 tick 精度。
            emergencyAftermathMinutes = 10
            """);
        options.put(USES_KEY,"""
            #紧急传送允许累积的热量层数(次数、不可为0)；超过此层数后，下一对新门的首次本人成功穿越触发后遗症。
            # 十进制整数 1~1000000，默认/非法值 3；未冷却掉热量时，前 3 对门各累积一次，第 4 对门触发并清空该枪热量。
            emergencyAftermathUses = 3
            """);
        options.put(EFFECTS_KEY,"""
            #触发后遗症后被赋予的药水效果、等级、时长
            # 字符串数组，每项格式为 "命名空间:效果ID,等级,时长秒"；等级从 1 开始，范围 1~256，时长为整数 1~1000000 秒。
            # 默认：缓慢 IV / 180秒；失明 I / 60秒；反胃 II / 180秒；饥饿 II / 180秒；虚弱 II / 180秒；挖掘疲劳 II / 180秒；中毒 II / 120秒。
            # 牛奶不能解除后遗症标记及仍在有效期内的这些效果；其他独立药水保持原有牛奶行为。
            # 支持第三方效果，例如 "modid:custom_effect,2,120"；服务端注册表中不存在的 ID 忽略并诊断。
            # 最多 64 项，每项最多 1024 字符；非法单项忽略并诊断，错误整体类型或超过 64 项回退默认列表。
            # 空数组 [] 允许仅显示后遗症标记；等级使用游戏显示等级，不是从 0 开始的内部 amplifier。
            emergencyAftermathEffects = ["minecraft:slowness,4,180", "minecraft:blindness,1,60", "minecraft:nausea,2,180", "minecraft:hunger,2,180", "minecraft:weakness,2,180", "minecraft:mining_fatigue,2,180", "minecraft:poison,2,120"]
            """);
        options.put(PENALTY_KEY,"""
            #过热后传送枪冷却惩罚（分钟；设0或false不启用惩罚；默认3；最大10000）
            # 允许 0~10000（可小数）；仅布尔 false 或数值 0 关闭，true、字符串和非法数值回退 3。
            # 按最近整数 tick 计时；正数最少 1 tick（通常为 0.05 秒），仅 0/false 关闭惩罚。
            # 惩罚跟随过热的那把枪，期间拒绝该枪开门；放箱子、丢地上或持有人离线仍继续冷却。
            emergencyOverheatPenaltyMinutes = 3
            """);
        return Collections.unmodifiableMap(options);
    }
}
