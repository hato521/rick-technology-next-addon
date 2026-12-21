package cn.zzydd.ricktechnology.addon.citadel.trade;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.random.RandomGenerator;

import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog.Entry;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog.Pool;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradePolicy.Roll;

public final class CitadelTradePolicyTest {
    private static void citySupplies() {
        for (int base : new int[]{2, 6, 8}) {
            var payment = new CitadelTradeCatalog.Payment(CitadelTradeCatalog.Currency.DIAMOND, base);
            for (int pct = 10; pct <= 20; pct++) {
                for (int c7 = 50; c7 <= 150; c7++) {
                    double multiplier = c7 / 100.0;
                    int low = CitadelTradePolicy.supplyPrice(payment, multiplier, -pct, 64);
                    int mid = CitadelTradePolicy.supplyPrice(payment, multiplier, 0, 64);
                    int high = CitadelTradePolicy.supplyPrice(payment, multiplier, pct, 64);
                    // Exact integer oracle over the two percentage denominators, half up once.
                    require(low == Math.max(1,(base*c7*(100-pct)+5000)/10000), "discount");
                    require(mid == Math.max(1,(base*c7+50)/100), "neutral");
                    require(high == Math.max(1,(base*c7*(100+pct)+5000)/10000), "markup");
                    if (c7 == 100 && base == 2) require(low == 2 && mid == 2 && high == 2, "small prices");
                    if (c7 == 100 && base == 6) require(low == 5 && mid == 6 && high == 7, "eraser");
                }
            }
            require(CitadelTradePolicy.supplyPrice(payment, 1.5, 20, base) == base, "supply stack cap");
        }
        System.out.println("PASS city supplies: 2/6/8 diamond tiers, 101 multipliers, every birth roll and clipping");
    }

    // Independent of the catalog constructors. Check the item namespace as well as both counts.
    private static void catalog(List<Entry> entries) {
        String[] expected = {
            "N01 diamond/4 -", "N02 diamond/6 -", "N03 diamond/12 dragon_breath/2", "N04 gold_ingot/6 -",
            "N05 diamond/6 amethyst_shard/2", "N06 gold_ingot/6 -", "N07 gold_ingot/5 -", "N08 iron_ingot/12 -",
            "N09 diamond/12 wither_skeleton_skull/1", "N10 diamond/8 emerald/4", "N11 diamond/16 gold_block/2",
            "R01 diamond/5 iron_ingot/24", "R02 diamond/12 echo_shard/4", "R03 diamond/16 rick_technology:sub_aether_crystal/2",
            "R04 diamond/24 heart_of_the_sea/1", "R05 gold_ingot/14 -", "R06 diamond/8 rick_technology:sub_aether_crystal/1",
            "R07 netherite_ingot/20 heart_of_the_sea/1", "R08 netherite_ingot/28 rick_technology:super_aether_crystal/4",
            "R09 diamond/16 rick_technology:aether_crystal/4", "R10 netherite_ingot/7 rick_technology:sub_aether_crystal/4",
            "R11 diamond/10 echo_shard/4", "R12 diamond/20 totem_of_undying/1", "R13 diamond/12 enchanted_golden_apple/1",
            "R14 diamond/12 nether_star/1", "R15 diamond/20 dragon_breath/8", "R16 diamond/24 rick_technology:super_aether_crystal/2",
            "R17 netherite_ingot/8 rick_technology:sub_aether_crystal/6", "R18 netherite_ingot/16 rick_technology:super_aether_crystal/4",
            "R19 diamond/16 iron_block/24"
        };
        require(expected.length == entries.size(), "all prices covered");
        int[] normalWeights = {4, 3, 2, 2, 1, 1, 1, 1, 1, 1, 1};
        for (int i = 0; i < expected.length; i++) {
            Entry entry = entries.get(i);
            String[] spec = expected[i].split(" ");
            require(entry.id().equals(spec[0]) && payment(entry.primary(), spec[1]) && payment(entry.secondary(), spec[2]),
                "expected " + expected[i] + ", got " + entry);
            int weight = i < normalWeights.length ? normalWeights[i] : entry.id().equals("R16") ? 3 : 1;
            require(entry.weight() == weight && entry.pool() == (i < normalWeights.length ? Pool.NORMAL : Pool.RARE), "pool: " + entry.id());
        }
        require(CitadelTradeCatalog.RESCUE_GUN == entries.get(17), "wild price uses R07");
        for (int ticket = 0; ticket < 21; ticket++) {
            int index = ticket < 15 ? ticket : ticket < 18 ? 15 : ticket - 2;
            var drawn = roll(1, 0, 0, 0, 19, ticket).offers().get(3);
            require(drawn.entry() == entries.get(11 + index), "rare weight ticket " + ticket);
        }
    }

    private static boolean payment(CitadelTradeCatalog.Payment actual, String expected) {
        if (actual == null) return expected.equals("-");
        String value = expected.contains(":") ? expected : "minecraft:" + expected;
        return value.equals(actual.itemId() + "/" + actual.count());
    }

    public static void main(String[] args) {
        citySupplies();
        List<Entry> entries = CitadelTradeCatalog.entries();
        require(entries.size() == 30, "catalog size");
        require(new HashSet<>(entries.stream().map(Entry::itemId).toList()).size() == 28, "two universal modules retain two quotes each");
        require(entries.stream().filter(entry -> entry.pool() == Pool.NORMAL).count() == 11, "11 ordinary entries");
        require(entries.stream().filter(entry -> entry.pool() == Pool.RARE).count() == 19, "19 rare entries");
        catalog(entries);
        for (Entry entry : entries) {
            require(entry.maxUses() == (entry.id().matches("N0[1-3]") ? 3 : 1), "stock: " + entry.id());
            var neutral = CitadelTradePolicy.price(entry, 1.0, 0, id -> 64);
            var high = CitadelTradePolicy.price(entry, 1.5, 20, id -> 64);
            require(neutral.primaryCount() == entry.primary().count(), "base A price unchanged");
            require(neutral.secondaryCount() == (entry.secondary() == null ? 0 : entry.secondary().count()), "base B price unchanged");
            require(high.primaryCount() == Math.round(entry.primary().count() * 1.8), "max multiplier without A clipping");
            require(high.secondaryCount() == Math.round(neutral.secondaryCount() * 1.8), "max multiplier without B clipping");
        }

        Entry dual = entries.get(2); // N03
        var half = CitadelTradePolicy.price(dual, 0.5, 0, id -> 64);
        require(half.primaryCount() == 6 && half.secondaryCount() == 1, "two independent payment slots");
        var reduced = CitadelTradePolicy.price(dual, 0.5, -20, id -> id.equals("minecraft:diamond") ? 8 : 1);
        require(reduced.primaryCount() == 5 && reduced.secondaryCount() == 1, "clip after scaling, not before");
        var clipped = CitadelTradePolicy.price(dual, 1.5, 20, id -> id.equals("minecraft:diamond") ? 16 : 3);
        require(clipped.primaryCount() == 16 && clipped.secondaryCount() == 3, "two material limits");
        var totem = entries.get(22); // R12
        require(CitadelTradePolicy.price(totem, .5, -20, id -> 64).secondaryCount() == 1, "minimum one");
        require(CitadelTradePolicy.price(totem, 1.5, 20, id -> id.endsWith(":totem_of_undying") ? 1 : 64).secondaryCount() == 1,
            "unstackable totem");
        require(CitadelTradePolicy.price(totem, 1.5, 0, id -> 16).secondaryCount() == 2, "stackable totem rounds 1.5 to two");
        try {
            CitadelTradePolicy.price(dual, 1.0, 0, id -> id.equals("minecraft:diamond") ? 64 : 0);
            throw new AssertionError("invalid material limit must fail");
        } catch (IllegalArgumentException expected) {
            require(expected.getMessage().contains("base payment"), "base price failure reason");
        }

        Roll rare = roll(0, 20, 0, 0, 0, 19, 20);
        require(rare.percent() == -20, "discount endpoint");
        require(rare.offers().stream().map(offer -> offer.entry().id()).toList().equals(List.of("N01", "N02", "N03", "R19")),
            "draw without replacement; gate 19 includes one weighted rare offer");
        require(rare.offers().get(2).secondaryCount() == 2, "same individual percent on every offer and slot");
        Roll common = roll(1, 4, 0, 0, 20);
        require(common.percent() == 0 && common.offers().size() == 3 && common.offers().get(0).entry().id().equals("N02"),
            "baseline band, weighted boundary, gate 20 excludes rare");
        require(roll(2, 20, 0, 0, 0, 99).percent() == 20, "markup endpoint");
        require(rollAt(0.0, 1, 0, 0, 0, 0).offers().size() == 3, "C6 zero excludes a zero gate draw");
        require(rollAt(1.0, 1, 0, 0, 0, 99, 0).offers().size() == 4, "C6 one admits every gate draw");
        require(rollAt(0.371, 1, 0, 0, 0, 37, 0).offers().size() == 4, "fractional C6 precision");
        require(rollAt(0.37, 1, 0, 0, 0, 37).offers().size() == 3, "C6 test uses strict less-than");
        System.out.println("PASS CitadelTradePolicyTest");
    }

    private static Roll roll(Integer... draws) {
        return rollAt(CitadelTradePolicy.DEFAULT_RARE_CHANCE, draws);
    }

    private static Roll rollAt(double rareChance, Integer... draws) {
        var iterator = Arrays.asList(draws).iterator();
        RandomGenerator random = new RandomGenerator() {
            @Override public long nextLong() { throw new AssertionError("unexpected nextLong"); }
            @Override public double nextDouble() { return nextInt(100) / 100.0; }
            @Override public int nextInt(int bound) { return nextInt(0, bound); }
            @Override public int nextInt(int origin, int bound) {
                int value = iterator.next();
                require(origin <= value && value < bound, "scripted value outside RNG bounds");
                return value;
            }
        };
        Roll roll = CitadelTradePolicy.roll(random, 1.0, rareChance, id -> 64);
        require(!iterator.hasNext(), "no unexpected roll draws");
        return roll;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
