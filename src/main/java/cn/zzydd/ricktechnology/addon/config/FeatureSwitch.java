/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfigFile.java}、{@code config/ConfigValues.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code config/AddonConfigFile.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.config;

import java.util.List;
import java.util.function.Predicate;

/** Single catalog for all gameplay boolean options. Local extra debug hints stay outside this catalog.
 * A future server-authorized settings screen can enumerate values(), key, defaultValue and read().
 * This release adds no settings screen or client-side write endpoint.
 */
public enum FeatureSwitch {
    Y_SEARCH("ySearchEnabled",true,s -> s.ySearchEnabled()),
    REFILL_NOTICE("moduleRefillToast",true,s -> s.modules().refillToast()),
    OVERLOAD_REFUND("moduleOverloadRefund",false,s -> s.moduleOverloadRefund()),
    VOID_BREAKING("voidAllowBlockBreaking",false,s -> s.voidPhase().allowBreaking());
    public final String key;
    public final boolean defaultValue;
    private final Predicate<AddonConfigFile.Settings> reader;
    FeatureSwitch(String key,boolean fallback,Predicate<AddonConfigFile.Settings> reader) {
        this.key=key;this.defaultValue=fallback;this.reader=reader;
    }
    public boolean parse(Object raw,List<String> invalid) {
        return ConfigValues.bool(key,raw,defaultValue,invalid);
    }
    public boolean read(AddonConfigFile.Settings settings){return reader.test(settings);}
}
