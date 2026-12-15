/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code Diagnostics.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code portal/HeightCorrection.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import java.util.*;

/** Resolve configurable IDs once on the server thread, after registries are ready. */
final class SafeBlockPolicy {
    private static Set<String> names=Set.of();
    private static Set<Block> resolved=Set.of();
    private SafeBlockPolicy() {}
    static synchronized Set<Block> resolve(Set<String> requested) {
        if(names.equals(requested))return resolved;
        Set<Block> blocks=new HashSet<>();List<String> unknown=new ArrayList<>();
        for(String name:requested)BuiltInRegistries.BLOCK.getOptional(new ResourceLocation(name))
            .ifPresentOrElse(blocks::add,()->unknown.add(name));
        names=requested;resolved=Set.copyOf(blocks);
        if(!unknown.isEmpty())Diagnostics.warn("Y_WHITELIST_UNKNOWN","ignored",unknown);
        return resolved;
    }
}
