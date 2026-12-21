package cn.zzydd.ricktechnology.addon.citadel.trade;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;
import java.util.random.RandomGenerator;

import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog.Entry;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog.Payment;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog.Pool;

public final class CitadelTradePolicy {
    public static final int NORMAL_COUNT = 3;
    public static final double DEFAULT_RARE_CHANCE = 0.20;
    public static final float REPUTATION_MULTIPLIER = 0.05F;
    static final int MAX_MARKUP = 20;

    public record PricedOffer(Entry entry, int primaryCount, int secondaryCount) {}

    public record Roll(int percent, List<PricedOffer> offers) {
        public Roll { offers = List.copyOf(offers); }
    }

    private static final List<Entry> NORMAL = pool(Pool.NORMAL);
    private static final List<Entry> RARE = pool(Pool.RARE);

    private CitadelTradePolicy() {}

    public static Roll roll(RandomGenerator random, double globalMultiplier, ToIntFunction<String> stackLimit) {
        return roll(random, globalMultiplier, DEFAULT_RARE_CHANCE, stackLimit);
    }

    public static Roll roll(RandomGenerator random, double globalMultiplier, double rareChance, ToIntFunction<String> stackLimit) {
        if (!Double.isFinite(rareChance) || rareChance < 0.0 || rareChance > 1.0) {
            throw new IllegalArgumentException("Citadel C6 chance outside [0, 1]: " + rareChance);
        }
        int percent = switch (random.nextInt(3)) {
            case 0 -> -random.nextInt(10, MAX_MARKUP+1);
            case 1 -> 0;
            default -> random.nextInt(10, MAX_MARKUP+1);
        };
        List<Entry> remaining = new ArrayList<>(NORMAL);
        List<PricedOffer> offers = new ArrayList<>(NORMAL_COUNT + 1);
        for (int index = 0; index < NORMAL_COUNT; index++) {
            Entry entry = remaining.remove(weightedIndex(remaining, random));
            offers.add(price(entry, globalMultiplier, percent, stackLimit));
        }
        if (random.nextDouble() < rareChance) {
            offers.add(price(RARE.get(weightedIndex(RARE, random)), globalMultiplier, percent, stackLimit));
        }
        return new Roll(percent, offers);
    }

    public static PricedOffer price(Entry entry, double globalMultiplier, int percent, ToIntFunction<String> stackLimit) {
        BigDecimal multiplier = rate(globalMultiplier, percent);
        return new PricedOffer(entry, count(entry.primary(), multiplier, stackLimit),
            count(entry.secondary(), multiplier, stackLimit));
    }

    private static BigDecimal rate(double globalMultiplier, int percent) {
        if (!Double.isFinite(globalMultiplier) || globalMultiplier < 0.50 || globalMultiplier > 1.50) {
            throw new IllegalArgumentException("Citadel C7 multiplier outside [0.50, 1.50]: " + globalMultiplier);
        }
        if (percent != 0 && (Math.abs((long) percent) < 10 || Math.abs((long) percent) > MAX_MARKUP)) {
            throw new IllegalArgumentException("Invalid Citadel resident price percent: " + percent);
        }
        return BigDecimal.valueOf(globalMultiplier).multiply(BigDecimal.valueOf(100L + percent, 2));
    }

    // Guaranteed city supplies share both the resident's birth roll and the catalog's
    // single rounding step. Do not force a one-diamond spread on inexpensive goods.
    static int supplyPrice(Payment payment, double globalMultiplier, int percent, int limit) {
        return count(payment, rate(globalMultiplier, percent), id -> limit);
    }

    private static int count(Payment payment, BigDecimal multiplier, ToIntFunction<String> stackLimit) {
        if (payment == null) return 0;
        int limit = stackLimit.applyAsInt(payment.itemId());
        if (payment.count() < 1 || limit < 1) {
            throw new IllegalArgumentException("Invalid Citadel base payment: " + payment.count() + " " + payment.itemId()
                + " (stack limit " + limit + ")");
        }
        return roundedCount(payment.count(),multiplier,limit);
    }

    static int servicePrice(int base, double globalMultiplier, int percent, int limit) {
        return roundedCount(base, rate(globalMultiplier, percent), limit);
    }

    // Same float product and floor as the live MerchantOffer, including negative reputation.
    static int reputationAdjustment(int reputation,float multiplier) {
        return -(int)Math.floor(reputation * multiplier);
    }

    private static int roundedCount(int base, BigDecimal multiplier, int limit) {
        // A pack may lower a material's limit below its base count. Apply the limit only
        // after both multipliers so a discount never scales an already clipped price.
        int rounded = multiplier.multiply(BigDecimal.valueOf(base)).setScale(0, RoundingMode.HALF_UP).intValueExact();
        return Math.max(1, Math.min(limit, rounded));
    }

    private static List<Entry> pool(Pool pool) {
        return CitadelTradeCatalog.entries().stream().filter(entry -> entry.pool() == pool).toList();
    }

    private static int weightedIndex(List<Entry> entries, RandomGenerator random) {
        int ticket = random.nextInt(entries.stream().mapToInt(Entry::weight).sum());
        for (int index = 0; index < entries.size(); index++) {
            ticket -= entries.get(index).weight();
            if (ticket < 0) return index;
        }
        throw new IllegalStateException("Invalid Citadel trade weights");
    }
}
