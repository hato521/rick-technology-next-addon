package cn.zzydd.ricktechnology.addon.citadel.trade;

import cn.zzydd.ricktechnology.addon.api.CabinetFinds;
import java.util.HashSet;
import java.util.UUID;
import java.util.random.RandomGenerator;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog.Entry;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradePolicy.PricedOffer;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

public final class CitadelTradeOffers {
    private CitadelTradeOffers() {}

    public static RandomGenerator adapt(RandomSource source) {
        return new RandomGenerator() {
            @Override public long nextLong() { return source.nextLong(); }
            @Override public int nextInt(int bound) { return source.nextInt(bound); }
            @Override public int nextInt(int origin, int bound) { return source.nextInt(origin, bound); }
            @Override public double nextDouble() { return source.nextDouble(); }
        };
    }

    public static int stackLimit(String itemId) {
        return new ItemStack(item(itemId)).getMaxStackSize();
    }

    public static void validateCatalog() {
        var ids = new HashSet<String>();
        for (Entry entry : CitadelTradeCatalog.entries()) {
            try {
                if (!ids.add(entry.id()) || entry.weight() < 1 || entry.maxUses() < 1 || entry.primary() == null) {
                    throw new IllegalStateException("Invalid Citadel trade entry: " + entry.id());
                }
                Item result = item(entry.itemId());
                if (result == Items.AIR || entry.count() < 1 || entry.count() > new ItemStack(result).getMaxStackSize()) {
                    throw new IllegalStateException("Invalid trade result count for " + entry.itemId());
                }
                if (entry.resultKind() == CitadelTradeCatalog.ResultKind.PORTAL_GUN && !(result instanceof PortalGunItem)) {
                    throw new IllegalStateException("Expected a portal gun: " + entry.itemId());
                }
                if (entry.resultKind() == CitadelTradeCatalog.ResultKind.INVISIBILITY && result != Items.POTION) {
                    throw new IllegalStateException("Expected a drinkable potion: " + entry.itemId());
                }
                // Resolve each payment through its own registry ID, including the base mod's smelted crystals.
                CitadelTradePolicy.price(entry, 1.0, 0, id -> {
                    Item payment = item(id);
                    if (payment == Items.AIR || payment instanceof PortalGunItem) {
                        throw new IllegalStateException("Invalid Citadel payment item: " + id);
                    }
                    return new ItemStack(payment).getMaxStackSize();
                });
            } catch (RuntimeException failure) {
                Diagnostics.error("CITADEL_TRADE_CATALOG_INVALID", failure, "entry", entry.id(), "result", entry.itemId());
                throw failure;
            }
        }
    }

    /** Append guaranteed city goods once, using the same quote as the random stock.
     * No additional draw, so catalog selection and the next resident are unaffected. */
    public static void addCitySupplies(MerchantOffers offers, double multiplier, int percent) {
        offers.add(supply(cn.zzydd.ricktechnology.addon.research.ResearchItems.eraser(), 6, multiplier, percent));
        offers.add(supply(new ItemStack(cn.zzydd.ricktechnology.addon.upgrade.UpgradeRegistry.CUSTOMS_SEAL.get()),
                2, multiplier, percent));
    }

    public static void addCabinetOffer(MerchantOffers offers,double multiplier,int percent,long birthSeed){
        var shell=CabinetFinds.roll(CabinetFinds.Source.CITADEL,birthSeed);
        if(!shell.isEmpty())offers.add(supply(shell,8,multiplier,percent,1));
    }

    private static MerchantOffer supply(ItemStack result, int diamonds, double multiplier, int percent) {
        return supply(result,diamonds,multiplier,percent,3);
    }
    private static MerchantOffer supply(ItemStack result,int diamonds,double multiplier,int percent,int stock){
        var payment = new CitadelTradeCatalog.Payment(CitadelTradeCatalog.Currency.DIAMOND, diamonds);
        var cost = new ItemStack(Items.DIAMOND);
        cost.setCount(CitadelTradePolicy.supplyPrice(payment, multiplier, percent, cost.getMaxStackSize()));
        return new MerchantOffer(cost, ItemStack.EMPTY, result, stock, 0, CitadelTradePolicy.REPUTATION_MULTIPLIER);
    }

    public static MerchantOffers create(CitadelTradePolicy.Roll roll, RandomGenerator random) {
        MerchantOffers offers = new MerchantOffers();
        for (PricedOffer offer : roll.offers()) offers.add(create(offer, random));
        return offers;
    }

    public static MerchantOffer create(PricedOffer offer, RandomGenerator random) {
        Entry entry = offer.entry();
        ItemStack primary = stack(entry.primary().itemId(), offer.primaryCount());
        ItemStack secondary = entry.secondary() == null ? ItemStack.EMPTY : stack(entry.secondary().itemId(), offer.secondaryCount());
        ItemStack result = stack(entry.itemId(), entry.count());
        if (result.getItem() instanceof cn.zzydd.mcmod.rick_technology.item.PortalFluidItem fluid) fluid.initializeFull(result);
        switch (entry.resultKind()) {
            case PLAIN -> { }
            case INVISIBILITY -> PotionUtils.setPotion(result, Potions.INVISIBILITY);
            case PORTAL_GUN -> initializeGun(result, random);
        }
        return new MerchantOffer(primary, secondary, result, entry.maxUses(), 0, CitadelTradePolicy.REPUTATION_MULTIPLIER);
    }

    public static void applyReputation(MerchantOffers residentOffers, int reputation) {
        for (MerchantOffer offer : residentOffers) {
            offer.setSpecialPriceDiff(CitadelTradePolicy.reputationAdjustment(reputation,offer.getPriceMultiplier()));
        }
    }

    /** The server rolls the bottle waiting in the output slot. Vanilla delivers a copy on purchase. */
    public static boolean prepareBottle(MerchantOffer offer, RandomSource random) {
        ItemStack result = offer.getResult();
        if (!(result.getItem() instanceof cn.zzydd.mcmod.rick_technology.item.PortalFluidItem fluid)) return false;
        int full = fluid.capacity();
        int uses = full - random.nextInt(full / 5 + 1);
        fluid.fillBottle(result, uses);
        Diagnostics.debug("RICK_TRADE_BOTTLE", "uses", uses, "capacity", full);
        return true;
    }

    private static Item item(String itemId) {
        return BuiltInRegistries.ITEM.getOptional(new ResourceLocation(itemId))
            .orElseThrow(() -> new IllegalStateException("Unregistered Citadel trade item: " + itemId));
    }

    private static ItemStack stack(String itemId, int count) {
        ItemStack stack = new ItemStack(item(itemId), count);
        if (stack.isEmpty() || count > stack.getMaxStackSize()) {
            throw new IllegalArgumentException("Invalid Citadel trade stack: " + count + " " + itemId);
        }
        return stack;
    }

    private static void initializeGun(ItemStack stack, RandomGenerator random) {
        var tier = ((PortalGunItem) stack.getItem()).tier();
        int capacity = tier.defaultEnergyCapacity();
        int fluid = tier.defaultFuelCapacity();
        if (capacity < 1 || fluid < 1) throw new IllegalStateException("Invalid Citadel gun capacity: " + tier);
        PortalGunData.setFluid(stack, 1 + random.nextInt(Math.min(20, fluid)), tier);
        // An unmodified trading gun pays the native one-fluid and tier open-energy charge.
        int rolledEnergy = random.nextInt((capacity - 1) / 2 + 1);
        PortalGunData.setEnergy(stack, Math.max(rolledEnergy, tier.defaultOpenEnergyCost()), tier);
        stack.getOrCreateTag().putUUID(RefundService.GUN_ID, new UUID(random.nextLong(), random.nextLong()));
    }
}
