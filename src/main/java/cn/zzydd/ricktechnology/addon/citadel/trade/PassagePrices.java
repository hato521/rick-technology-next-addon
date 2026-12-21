package cn.zzydd.ricktechnology.addon.citadel.trade;

import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import net.minecraft.world.entity.ai.gossip.GossipType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** The return service is not stock. Quote at menu open from the live server baseline,
 * the merchant's one birth roll, and this buyer's gossip. Never reprice a paid order. */
public final class PassagePrices {
    private PassagePrices() {}

    public record Fare(double multiplier, int percent, int adjustment, int count) {}

    public static ItemStack base(UniverseDimension child) {
        return switch (child) {
            case OVERWORLD -> new ItemStack(Items.IRON_INGOT,12);
            case NETHER -> new ItemStack(Items.GOLD_INGOT,8);
            case END -> new ItemStack(Items.ENDER_PEARL,4);
        };
    }

    public static Fare quote(UniverseDimension child,int percent,int reputation) {
        return quote(child,AddonConfig.citadel().tradePriceMultiplier(),percent,reputation);
    }

    static Fare quote(UniverseDimension child,double multiplier,int percent,int reputation) {
        var currency=base(child);
        int limit=currency.getMaxStackSize();
        int price=CitadelTradePolicy.servicePrice(currency.getCount(),multiplier,percent,limit);
        int adjustment=CitadelTradePolicy.reputationAdjustment(reputation,CitadelTradePolicy.REPUTATION_MULTIPLIER);
        return new Fare(multiplier,percent,adjustment,Math.max(1,Math.min(limit,price+adjustment)));
    }

    /** The emergency barrel must cover the most expensive legitimate quote, not merely
     * the threshold that triggers temporary anger. Both negative gossip types stack. */
    public static int worstIron() {
        int minimum=0;
        for(var type:GossipType.values()) if(type.weight<0)minimum+=type.weight*type.max;
        return quote(UniverseDimension.OVERWORLD,CitadelTradePolicy.MAX_MARKUP,minimum).count();
    }
}
