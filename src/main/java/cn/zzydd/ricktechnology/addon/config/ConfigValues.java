/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/ConfigPresentation.java}、{@code config/ModuleOptions.java}、{@code core/PreloadMode.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code config/AddonConfigFile.java}、{@code config/EmergencyAftermathOptions.java}
 * {@code config/FeatureSwitch.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.config;

import cn.zzydd.ricktechnology.addon.core.PreloadMode;
import java.util.*;

/** Shared option contract: validate type and range before converting; never coerce bad input. */
public final class ConfigValues {
    private ConfigValues() {}
    public static PreloadMode preload(String key,Object raw,List<String> invalid) {
        if(raw==null)return PreloadMode.WEAK;
        if(Boolean.FALSE.equals(raw))return PreloadMode.OFF;
        if(raw instanceof String text) {
            switch(text) {
                case "弱加载", "weak": return PreloadMode.WEAK;
                case "强加载", "strong": return PreloadMode.STRONG;
                case "false": return PreloadMode.OFF;
            }
        }
        invalid.add(key);return PreloadMode.WEAK;
    }
    public static Set<String> blockIds(String key,Object raw,List<String> invalid) {
        return blockIds(key,raw,invalid,Set.of("minecraft:air","minecraft:cave_air","minecraft:void_air","minecraft:water","minecraft:lava"));
    }
    public static Set<String> blockedBlockIds(String key,Object raw,List<String> invalid) {
        // Lava is always refused; ordinary/cave air cannot be refused. Void air stays opt-in.
        return blockIds(key,raw,invalid,Set.of("minecraft:lava","minecraft:air","minecraft:cave_air"));
    }
    private static Set<String> blockIds(String key,Object raw,List<String> invalid,Set<String> builtIn) {
        if(raw==null)return Set.of();
        if (!(raw instanceof String text) || text.length()>8192) { invalid.add(key);return Set.of(); }
        if (text.isBlank()) return Set.of();
        String[] tokens=text.strip().split("\\s+");
        if (tokens.length>256) { invalid.add(key);return Set.of(); }
        Set<String> result=new LinkedHashSet<>();
        for (String token:tokens) {
            String id=token.contains(":")?token:"minecraft:"+token;
            if (!id.matches("[a-z0-9_.-]+:[a-z0-9/._-]+")) { invalid.add(key+":"+token);continue; }
            if (!builtIn.contains(id)) result.add(id);
        }
        return Set.copyOf(result);
    }
    public static boolean bool(String key,Object raw,boolean fallback,List<String> invalid) {
        if(raw==null)return fallback;
        if (raw instanceof Boolean value) return value;
        invalid.add(key);return fallback;
    }
    public static int integer(String key,Object raw,String source,int fallback,int min,int max,List<String> invalid) {
        if(raw==null)return fallback;
        if (raw instanceof Integer || raw instanceof Long) {
            // NightConfig 3.6.4 can wrap an oversized integer into a small long. Check the
            // original decimal token with the JDK before trusting its parsed numeric value.
            try {
                String token=ConfigPresentation.scalarToken(source,key);
                if (token.matches("[+-]?[0-9](?:_?[0-9])*")) {
                    long value=Long.parseLong(token.replace("_",""));
                    if (value>=min && value<=max && value==((Number)raw).longValue()) return (int)value;
                }
            } catch (NumberFormatException ignored) { /* Overflow is an invalid option, not a startup error. */ }
        }
        invalid.add(key);return fallback;
    }
    public static double hundredths(String key,Object raw,String source,double fallback,double min,double max,List<String> invalid) {
        double value=decimal(key,raw,source,fallback,min,max,invalid);
        if(java.math.BigDecimal.valueOf(value).stripTrailingZeros().scale()<=2)return value;
        invalid.add(key);return fallback;
    }
    /** Compare exact decimal bounds before double conversion so rounding cannot admit out-of-range input. */
    public static double intervalMinutes(String key,Object raw,String source,double fallback,List<String> invalid){
        if(raw==null)return fallback;
        if(raw instanceof Number value)try{
            String token=ConfigPresentation.scalarToken(source,key);
            if(token.matches("[+-]?[0-9](?:_?[0-9])*(?:\\.[0-9](?:_?[0-9])*)?(?:[eE][+-]?[0-9](?:_?[0-9])*)?")){
                var exact=new java.math.BigDecimal(token.replace("_",""));
                double result=exact.doubleValue();
                if(exact.compareTo(java.math.BigDecimal.valueOf(ModuleOptions.MIN_INTERVAL_MINUTES))>=0
                    &&exact.compareTo(java.math.BigDecimal.valueOf(ModuleOptions.MAX_INTERVAL_MINUTES))<=0
                    &&Double.isFinite(result)&&Double.compare(result,value.doubleValue())==0)return result;
            }
        }catch(NumberFormatException ignored){}
        invalid.add(key);return fallback;
    }
    /** Clamp the original decimal token before narrowing; truncation is toward zero, never rounding.
     * NightConfig may wrap huge integers, so its numeric value is deliberately not used here.
     */
    public static int clampedInteger(String key,Object raw,String source,int fallback,int min,int max,List<String> invalid) {
        if(raw==null)return fallback;
        if(raw instanceof Number) {
            try {
                String token=ConfigPresentation.scalarToken(source,key).replace("_","");
                if(token.matches("[+-]?[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")) {
                    var value=new java.math.BigDecimal(token);
                    if(value.compareTo(java.math.BigDecimal.valueOf(min))<0)return min;
                    if(value.compareTo(java.math.BigDecimal.valueOf(max))>0)return max;
                    return value.intValue();
                }
            }catch(NumberFormatException ignored){}
        }
        invalid.add(key);return fallback;
    }
    public static double decimal(String key,Object raw,String source,double fallback,double min,double max,List<String> invalid) {
        if(raw==null)return fallback;
        if(raw instanceof Number value) {
            try {
                String token=ConfigPresentation.scalarToken(source,key).replace("_","");
                if(token.matches("[+-]?[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")) {
                    var decimal=new java.math.BigDecimal(token);double exact=decimal.doubleValue();
                    if(Double.isFinite(exact)&&decimal.compareTo(java.math.BigDecimal.valueOf(min))>=0
                        &&decimal.compareTo(java.math.BigDecimal.valueOf(max))<=0
                        &&Double.compare(exact,value.doubleValue())==0)return exact;
                }
            }catch(NumberFormatException ignored){}
        }
        invalid.add(key);return fallback;
    }
}
