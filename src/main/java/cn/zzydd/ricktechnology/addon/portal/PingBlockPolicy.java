/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code Diagnostics.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code portal/PingPlacement.java}、{@code portal/PortalHooks.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import java.util.*;

/** Immutable marker-only refusal policy. Resolve IDs once per config snapshot, never per block sample. */
public final class PingBlockPolicy {
    private static Set<String> names;
    private static PingBlockPolicy cached;
    private final Set<Block> blocks;
    private final boolean water;
    private PingBlockPolicy(Set<Block> blocks) {this.blocks=Set.copyOf(blocks);water=blocks.contains(Blocks.WATER);}
    public static synchronized PingBlockPolicy resolve(Set<String> requested) {
        if(requested.equals(names))return cached;
        Set<Block> resolved=new HashSet<>();List<String> unknown=new ArrayList<>();
        for(String name:requested)BuiltInRegistries.BLOCK.getOptional(new ResourceLocation(name))
            .ifPresentOrElse(block->{if(!alwaysAllowed(block))resolved.add(block);},()->unknown.add(name));
        names=Set.copyOf(requested);cached=new PingBlockPolicy(resolved);
        Diagnostics.info("PING_BLACKLIST_RESOLVED","extraBlocks",resolved.size(),"lavaLocked",true,"water",cached.water,
            "airAlwaysAllowed","minecraft:air minecraft:cave_air","voidAirBlocked",resolved.contains(Blocks.VOID_AIR));
        if(!unknown.isEmpty())Diagnostics.warn("PING_BLACKLIST_UNKNOWN","ignored",unknown);
        return cached;
    }
    /** Null permits the material. A match names the actual rule, including contained water/lava. */
    public String matchedRule(BlockState state) {
        if(alwaysAllowed(state.getBlock()))return null;
        var fluid=state.getFluidState();
        if(state.is(Blocks.LAVA)||fluid.is(Fluids.LAVA)||fluid.is(Fluids.FLOWING_LAVA)||fluid.is(FluidTags.LAVA))
            return "minecraft:lava";
        if(water&&(state.is(Blocks.WATER)||fluid.is(Fluids.WATER)||fluid.is(Fluids.FLOWING_WATER)||fluid.is(FluidTags.WATER)))
            return "minecraft:water";
        return blocks.contains(state.getBlock())?BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString():null;
    }
    // Do not use state.isAir(): that would also silently exempt explicitly blacklisted void air.
    private static boolean alwaysAllowed(Block block){return block==Blocks.AIR||block==Blocks.CAVE_AIR;}
}
