package cn.zzydd.ricktechnology.addon.citadel.trade;

import java.util.Random;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

public final class CitadelTradeOffersTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var nativeRandom = RandomSource.create(42L);
        var adapted = CitadelTradeOffers.adapt(RandomSource.create(42L));
        require(adapted.nextInt(3) == nativeRandom.nextInt(3) && adapted.nextInt(10, 21) == nativeRandom.nextInt(10, 21)
            && adapted.nextDouble() == nativeRandom.nextDouble() && adapted.nextLong() == nativeRandom.nextLong(),
            "adapter advances only the given Minecraft RNG");
        MerchantOffer potion = create("N08");
        require(PotionUtils.getPotion(potion.getResult()) == Potions.INVISIBILITY, "actual invisibility potion");
        require("minecraft:invisibility".equals(potion.getResult().getTag().getString("Potion")), "phase recipe potion NBT");

        MerchantOffers stock = new MerchantOffers();
        MerchantOffer dual = create("N11");
        stock.add(dual);
        CitadelTradeOffers.applyReputation(stock, -21);
        require(dual.getCostA().is(Items.DIAMOND) && dual.getCostA().getCount() == 18
            && dual.getCostB().is(Items.GOLD_BLOCK) && dual.getCostB().getCount() == 2, "native floor rule and primary-only adjustment");
        require(dual.take(dual.getCostA().copy(), dual.getCostB().copy()), "native payment accepts both stacks");
        dual.increaseUses();
        CitadelTradeOffers.applyReputation(stock, 0);
        require(dual.getCostA().getCount() == 16 && dual.getCostB().getCount() == 2, "next buyer does not inherit price");
        require(dual.isOutOfStock(), "next buyer sees same stock");
        CitadelTradeOffers.applyReputation(stock, 400);
        require(dual.getCostA().getCount() == 1 && dual.getCostB().getCount() == 2, "native lower clamp");
        CitadelTradeOffers.applyReputation(stock, -2000);
        require(dual.getCostA().getCount() == 64 && dual.getCostB().getCount() == 2, "native upper clamp");
        require(dual.getBaseCostA().getCount() == 16 && dual.getDemand() == 0, "birth price and demand unchanged");
        System.out.println("PASS CitadelTradeOffersTest");
    }

    private static MerchantOffer create(String id) {
        var entry = CitadelTradeCatalog.entries().stream().filter(candidate -> candidate.id().equals(id)).findFirst().orElseThrow();
        var priced = CitadelTradePolicy.price(entry, 1.0, 0, CitadelTradeOffers::stackLimit);
        return CitadelTradeOffers.create(priced, new Random(1));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
