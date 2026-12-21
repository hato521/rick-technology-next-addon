package cn.zzydd.ricktechnology.addon.api;

import cn.zzydd.mcmod.rick_technology.api.GunModels;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;

/**
 * 可选联动。提供者在本体的公共型号注册、公开陈列授权后明确选择来源。
 * 仅通过自有生物掉落/战利品取得时无需注册来源，可直接使用 GunModels.shell(id)。
 * 注册型号不创建配方，不授予换模资格，不自动进入任何一个池。
 */
public final class CabinetFinds {
    private CabinetFinds(){}
    public enum Source {
        MIRROR(4), GARAGE(5), LABORATORY(20), CITADEL(12);
        final int interval;
        volatile List<ResourceLocation> models=List.of();
        Source(int interval){this.interval=interval;}
    }
    public static synchronized void register(Source source, ResourceLocation model){
        if(!GunModels.publicDisplay(model)||GunModels.CLASSIC.equals(model)||GunModels.GARAGE.equals(model))
            throw new IllegalArgumentException("Register a distinct public green model before offering it as a find");
        var set=new TreeSet<>(source.models);
        set.add(model);
        source.models=List.copyOf(set);
    }

    /** 独立随机流，不挤占本来 0.2% 的三选一或任何既有奖励。 */
    public static ItemStack roll(Source source,long seed){
        var allowed=source.models;
        if(allowed.isEmpty())return ItemStack.EMPTY;
        var random=new Random(Long.rotateLeft(seed,19)^seed^0x7368656C6C363435L);
        if(random.nextInt(source.interval)!=0)return ItemStack.EMPTY;
        return GunModels.shell(allowed.get(random.nextInt(allowed.size())));
    }
}
