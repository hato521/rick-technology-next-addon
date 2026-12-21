package cn.zzydd.ricktechnology.citadeltradeprobe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog.Entry;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog.Pool;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeOffers;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradePolicy;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradePolicy.PricedOffer;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

@Mod("citadel_trade_probe")
public final class CitadelTradeRuntimeProbe {
    private static final String ADDON = "rick_technology_addon";
    private static final String VERSION = cn.zzydd.ricktechnology.addon.RickTechnologyAddon.VERSION;
    private static final String TABLE_A = "瑞城交易_表A_基准价值.csv";
    private static final String TABLE_B = "瑞城交易_表B_实装目录.csv";
    private static final String BIRTH_PRICE = "A/B分别计算：clamp(roundHalfUp(基准数量 × C7 × (1 + 个体百分比/100)), 1, 实际栈上限)；空B槽保持空";
    private static final String BANDS = "每居民等权抽优惠[-20,-10]／基准0／加价[10,20]整数百分比；全商品共用；取整后可能相同";
    private static final String STOCK = "单居民全买家共享；不补货；出生锁定；新居民新抽选";

    public CitadelTradeRuntimeProbe() {
        MinecraftForge.EVENT_BUS.addListener(this::started);
    }

    private void started(ServerStartedEvent event) {
        String output = System.getProperty("citadel.trade.probe.output");
        if (output == null || output.isBlank()) return;
        MinecraftServer server = event.getServer();
        try {
            run(server, Path.of(output));
        } catch (IOException failure) {
            throw new IllegalStateException("CITADEL_TRADE_H_EXPORT_FAILED", failure);
        } finally {
            server.halt(false);
        }
    }

    public static void run(MinecraftServer server, Path output) throws IOException {
        require(server.isDedicatedServer() && server.isSameThread() && server.getPlayerList().getPlayers().isEmpty(),
            "Use a disposable, empty Forge dedicated server on its main thread");
        Path addonJar = ModList.get().getModFileById(ADDON).getFile().getFilePath();
        String loadedVersion = ModList.get().getModContainerById(ADDON).orElseThrow().getModInfo().getVersion().toString();
        require(VERSION.equals(loadedVersion) && Files.isRegularFile(addonJar) && addonJar.toString().endsWith(".jar"),
            "Expected packaged addon " + VERSION + "; found " + loadedVersion + " at " + addonJar);
        var options = AddonConfig.citadel();
        CitadelTradeOffers.validateCatalog();
        var entries = CitadelTradeCatalog.entries();
        var normal = entries.stream().filter(entry -> entry.pool() == Pool.NORMAL).toList();
        var rare = entries.stream().filter(entry -> entry.pool() == Pool.RARE).toList();
        require(normal.size() == 11 && rare.size() == 19 && new HashSet<>(entries.stream().map(Entry::itemId).toList()).size() == 28,
            "Catalog coverage: 11 normal, 19 rare quotes, 28 distinct products");
        require(weight(normal) == 18 && weight(rare) == 21
            && rare.stream().allMatch(e -> e.weight() == (e.id().equals("R16") ? 3 : 1)), "single weighted anchor");
        verifyGate(options.rareTradeChance());

        StringBuilder baseline = new StringBuilder("\uFEFF");
        row(baseline, "编号", "中文名", "商品ID", "池", "单次出货", "最大次数", "主支付ID", "主支付数量", "次支付ID", "次支付数量",
            "定价与配方依据", "权重", "默认抽选条件", "基准口径");
        StringBuilder actual = new StringBuilder("\uFEFF");
        row(actual, "编号", "中文名", "商品实际注册ID", "池", "单次出货", "初始次数", "原版最大次数", "原版主支付ID", "主槽栈上限",
            "原版次支付ID", "次槽栈上限", "默认C7主槽", "默认C7次槽", "本次C7", "本次C7中性主槽", "本次C7中性次槽",
            "本次C7出生主槽范围", "本次C7出生次槽范围", "全C7出生主槽范围", "全C7出生次槽范围", "原版出货NBT样本",
            "出货NBT规则", "权重", "本次C6", "本次单居民理论入选概率（非实测频率）", "抽选条件", "个体系数", "出生价格公式",
            "声望公式", "库存规则", "与表A对照", "核验边界", "加载成品");

        for (Entry entry : entries) {
            var neutral = materialize(entry, 1.0, 0, new Random(entry.id().hashCode()));
            var active = materialize(entry, options.tradePriceMultiplier(), 0, new Random(entry.id().hashCode()));
            verifyOffer(entry, neutral);
            require(id(active.getResult()).equals(entry.itemId()) && active.getResult().getCount() == entry.count(), entry.id() + " active output");
            String rule = verifyResult(server, entry, neutral.getResult());
            verifySharedStock(neutral);
            row(baseline, entry.id(), entry.name(), entry.itemId(), pool(entry), entry.count(), entry.maxUses(), entry.primary().itemId(),
                entry.primary().count(), entry.secondary() == null ? "" : entry.secondary().itemId(),
                entry.secondary() == null ? "" : entry.secondary().count(),
                entry.basis(), entry.weight(), gate(entry, CitadelTradePolicy.DEFAULT_RARE_CHANCE), "C7=1.00；中性声望；个体0%；内测，非经济验收");

            var activeLow = price(entry, options.tradePriceMultiplier(), -20);
            var activeHigh = price(entry, options.tradePriceMultiplier(), 20);
            var allLow = price(entry, 0.50, -20);
            var allHigh = price(entry, 1.50, 20);
            ItemStack result = active.getResult();
            row(actual, entry.id(), entry.name(), id(result), pool(entry), result.getCount(), active.getUses(), active.getMaxUses(),
                id(active.getBaseCostA()), active.getBaseCostA().getMaxStackSize(), id(active.getCostB()),
                active.getCostB().isEmpty() ? "" : active.getCostB().getMaxStackSize(), neutral.getBaseCostA().getCount(),
                count(neutral.getCostB()), options.tradePriceMultiplier(), active.getBaseCostA().getCount(), count(active.getCostB()),
                range(activeLow.primaryCount(), activeHigh.primaryCount()), range(activeLow.secondaryCount(), activeHigh.secondaryCount()),
                range(allLow.primaryCount(), allHigh.primaryCount()), range(allLow.secondaryCount(), allHigh.secondaryCount()),
                result.hasTag() ? result.getTag().toString() : "{}", rule, entry.weight(), options.rareTradeChance(),
                entry.pool() == Pool.RARE ? options.rareTradeChance() * entry.weight() / weight(rare) : inclusion(entry, normal),
                gate(entry, options.rareTradeChance()), BANDS, BIRTH_PRICE,
                "原生主槽 clamp(出生价 - floor(买家声望 × " + active.getPriceMultiplier() + "), 1, 栈上限)；次槽不变；需求项为0",
                STOCK, "表A为基价，默认中性实价仍受各支付物的栈上限约束", "成品注册表＋原版MerchantOffer；非实人UI、多人或防误删验收", addonJar.getFileName());
        }

        Files.createDirectories(output);
        Path tableA = output.resolve(TABLE_A);
        Path tableB = output.resolve(TABLE_B);
        require(!Files.exists(tableA) && !Files.exists(tableB), "Use a fresh output directory: " + output);
        Files.writeString(tableA, baseline, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        Files.writeString(tableB, actual, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        System.out.printf("CITADEL_TRADE_H_EXPORT_PASS scope=registry-and-offers catalog=%d c6=%s c7=%s addon=%s tableA=%s tableB=%s%n",
            entries.size(), options.rareTradeChance(), options.tradePriceMultiplier(), addonJar, tableA.toAbsolutePath(), tableB.toAbsolutePath());
    }

    private static void verifyOffer(Entry entry, MerchantOffer offer) {
        require(id(offer.getResult()).equals(entry.itemId()) && offer.getResult().getCount() == entry.count(), entry.id() + " default result");
        require(offer.getUses() == 0 && offer.getMaxUses() == (entry.id().matches("N0[1-3]") ? 3 : 1), entry.id() + " initial stock");
        require(id(offer.getBaseCostA()).equals(entry.primary().itemId())
            && offer.getCostA().getCount() == Math.min(entry.primary().count(), offer.getBaseCostA().getMaxStackSize()),
            entry.id() + " primary baseline");
        require(entry.secondary() == null ? offer.getCostB().isEmpty()
            : id(offer.getCostB()).equals(entry.secondary().itemId())
                && offer.getCostB().getCount() == Math.min(entry.secondary().count(), offer.getCostB().getMaxStackSize()),
            entry.id() + " secondary baseline");
    }

    private static String verifyResult(MinecraftServer server, Entry entry, ItemStack stack) {
        if (entry.resultKind() == CitadelTradeCatalog.ResultKind.INVISIBILITY) {
            require(PotionUtils.getPotion(stack) == Potions.INVISIBILITY && !stack.isEnchanted(), "drinkable invisibility potion");
            var recipe = server.getRecipeManager().byKey(new ResourceLocation(ADDON, "into_the_void_upgrade")).orElseThrow();
            require(recipe.getIngredients().stream().anyMatch(ingredient -> ingredient.test(stack)), "universal phase recipe accepts sale potion NBT");
            return "普通饮用隐身药水，Potion=minecraft:invisibility；通用相位配方接受";
        }
        if (entry.resultKind() == CitadelTradeCatalog.ResultKind.PORTAL_GUN) {
            var tier = ((PortalGunItem) stack.getItem()).tier();
            int maxEnergy = (tier.defaultEnergyCapacity() - 1) / 2;
            int maxFluid = Math.min(20, tier.defaultFuelCapacity());
            for (boolean top : new boolean[]{false, true}) {
                var sample = materialize(entry, 1.0, 0, new Random(top ? 1 : 0) {
                    @Override public int nextInt(int bound) { return top ? bound - 1 : 0; }
                }).assemble();
                require(PortalGunData.energy(sample) == Math.max(top ? maxEnergy : 0, tier.defaultOpenEnergyCost())
                    && PortalGunData.fluid(sample) == (top ? maxFluid : 1), entry.id() + " actual tier energy and fuel endpoints");
                require(sample.getTag().hasUUID(RefundService.GUN_ID) && !sample.getTag().contains(ADDON + ":upgrades")
                    && !sample.isEnchanted(), entry.id() + " new identity, no modules or enchantments");
            }
            return "电量" + tier.defaultOpenEnergyCost() + "～" + maxEnergy + "；液量1～" + maxFluid + "；随机UUID；无模块和附魔；样本非固定值";
        }
        if (stack.getItem() instanceof cn.zzydd.mcmod.rick_technology.item.PortalFluidItem fluid) {
            require(fluid.contents(stack) == fluid.capacity(), entry.id() + " full before first menu");
            return "首次开窗预抽满容量的80%～100%，成交交付预览液量";
        }
        require(!stack.hasTag(), entry.id() + " plain output");
        return "无额外NBT";
    }

    private static void verifySharedStock(MerchantOffer offer) {
        MerchantOffers list = new MerchantOffers();
        list.add(offer);
        int base = offer.getBaseCostA().getCount();
        int limit = offer.getBaseCostA().getMaxStackSize();
        int secondary = offer.getCostB().getCount();
        CitadelTradeOffers.applyReputation(list, -21);
        require(offer.getCostA().getCount() == Math.min(limit, base + 2) && offer.getCostB().getCount() == secondary,
            "native floor and primary-only pricing");
        for (int use = 0; use < offer.getMaxUses(); use++) {
            var main = offer.getCostA().copy();
            var extra = offer.getCostB().copy();
            require(!offer.isOutOfStock() && offer.take(main, extra) && main.isEmpty() && extra.isEmpty(), "native payment and stock");
            offer.increaseUses();
        }
        CitadelTradeOffers.applyReputation(list, 0);
        require(offer.getCostA().getCount() == base && offer.getCostB().getCount() == secondary && offer.isOutOfStock()
            && offer.getDemand() == 0, "next buyer keeps stock but not prior buyer pricing");
    }

    private static void verifyGate(double configured) {
        for (double chance : new double[]{0, 1, CitadelTradePolicy.DEFAULT_RARE_CHANCE, configured}) {
            double below = chance == 0 ? 0 : Math.nextDown(chance);
            for (double draw : new double[]{below, Math.min(Math.nextDown(1.0), chance)}) {
                int[] calls = {0};
                var roll = CitadelTradePolicy.roll(new Random(13L) {
                    @Override public double nextDouble() { calls[0]++; return draw; }
                }, 1.0, chance, CitadelTradeOffers::stackLimit);
                require(calls[0] == 1 && roll.offers().size() == 3 + (draw < chance ? 1 : 0), "one C6 draw with correct threshold");
                require(roll.offers().stream().map(offer -> offer.entry().id()).distinct().count() == roll.offers().size(), "no duplicate offer");
            }
        }
    }

    private static double inclusion(Entry target, List<Entry> entries) {
        double probability = 0;
        int total = weight(entries);
        for (Entry first : entries) for (Entry second : entries) for (Entry third : entries) {
            if (first == second || first == third || second == third) continue;
            if (first == target || second == target || third == target) {
                probability += (double) first.weight() / total * second.weight() / (total - first.weight())
                    * third.weight() / (total - first.weight() - second.weight());
            }
        }
        return probability;
    }

    private static int weight(List<Entry> entries) { return entries.stream().mapToInt(Entry::weight).sum(); }
    private static String gate(Entry entry, double chance) {
        return entry.pool() == Pool.NORMAL ? "加权不放回抽3项" : "一次独立C6=" + chance + "，命中后加权抽1项";
    }
    private static String pool(Entry entry) { return entry.pool() == Pool.NORMAL ? "普通" : "稀有"; }
    private static String count(ItemStack stack) { return stack.isEmpty() ? "" : Integer.toString(stack.getCount()); }
    private static String range(int low, int high) { return high == 0 ? "" : low + "～" + high; }
    private static String id(ItemStack stack) { return stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(); }
    private static PricedOffer price(Entry entry, double multiplier, int percent) {
        return CitadelTradePolicy.price(entry, multiplier, percent, CitadelTradeOffers::stackLimit);
    }
    private static MerchantOffer materialize(Entry entry, double multiplier, int percent, Random random) {
        return CitadelTradeOffers.create(price(entry, multiplier, percent), random);
    }
    private static void row(StringBuilder csv, Object... fields) {
        for (int index = 0; index < fields.length; index++) {
            if (index > 0) csv.append(',');
            csv.append('"').append(fields[index].toString().replace("\"", "\"\"")).append('"');
        }
        csv.append("\r\n");
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
