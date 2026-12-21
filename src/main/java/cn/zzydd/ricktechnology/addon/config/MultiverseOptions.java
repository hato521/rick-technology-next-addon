package cn.zzydd.ricktechnology.addon.config;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import java.util.*;

/**
 * Linked: AddonConfigFile, UniverseTraits and the macro/Nether planners.
 * Creation snapshots are immutable, self-contained and never read live configuration on load.
 * Capacity/return policy remains in UniverseOptions; client visualStrength is read live.
 */
public final class MultiverseOptions {
    private record Spec(String key, String note, Number fallback, double min, double max, boolean detailed) {
        Spec(String key, String note, Number fallback, double min, double max) {
            this(key, note, fallback, min, max, true);
        }
        boolean integer() { return fallback instanceof Integer; }
        boolean configurable() { return note != null; }
    }
    private static final String GRAVITY_NOTE = "重力子项相对权重：Low 低重力（0.5倍）、Double 高重力（1.2倍），不覆盖实体基础属性";
    private static final Map<String, Spec> SPECS = definitions();
    public static final MultiverseOptions DEFAULTS = new MultiverseOptions(defaultValues());
    private final Map<String, Number> values;

    private MultiverseOptions(Map<String, Number> values) {
        this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    public int macroRegionSize() { return integer("parallelMacroRegionSize"); }
    public double macroChance() { return number("parallelMacroChance"); }
    public double localMacroChance() {
        return Math.min(1, macroChance() * number("parallelLocalMacroDensityMultiplier"));
    }
    public int craterDiameterMin() { return integer("parallelCraterDiameterMin"); }
    public int craterDiameterMax() { return integer("parallelCraterDiameterMax"); }
    public int craterDepthMin() { return integer("parallelCraterDepthMin"); }
    public int craterDepthMax() { return integer("parallelCraterDepthMax"); }
    public int riftLengthMin() { return integer("parallelRiftLengthMin"); }
    public int riftLengthMax() { return integer("parallelRiftLengthMax"); }
    public int riftWidthMin() { return integer("parallelRiftWidthMin"); }
    public int riftWidthMax() { return integer("parallelRiftWidthMax"); }
    public int riftDepthMin() { return integer("parallelRiftDepthMin"); }
    public int riftDepthMax() { return integer("parallelRiftDepthMax"); }
    public int canopyDiameterMin() { return integer("parallelCanopyDiameterMin"); }
    public int canopyDiameterMax() { return integer("parallelCanopyDiameterMax"); }
    public int canopyHeightMin() { return integer("parallelCanopyHeightMin"); }
    public int canopyHeightMax() { return integer("parallelCanopyHeightMax"); }
    public int cutDiameterMin() { return integer("parallelCutDiameterMin"); }
    public int cutDiameterMax() { return integer("parallelCutDiameterMax"); }
    public int cutDepthMin() { return integer("parallelCutDepthMin"); }
    public int cutDepthMax() { return integer("parallelCutDepthMax"); }
    public int collapseDiameterMin() { return integer("parallelCollapseDiameterMin"); }
    public int collapseDiameterMax() { return integer("parallelCollapseDiameterMax"); }
    public int collapseDepthMin() { return integer("parallelCollapseDepthMin"); }
    public int collapseDepthMax() { return integer("parallelCollapseDepthMax"); }
    public int floodHeightMin() { return integer("parallelFloodHeightMin"); }
    public int floodHeightMax() { return integer("parallelFloodHeightMax"); }
    public double fungalChance() { return number("parallelFungalChance"); }
    public double oceanStructureMultiplier() { return number("parallelOceanStructureMultiplier"); }
    public double alternativePresetChance() { return number("parallelAlternativePresetChance"); }
    public double nightThunderChance() { return number("parallelNightThunderChance"); }
    public int netherRuinRegionSize() { return integer("parallelNetherRuinRegionSize"); }
    public double netherRuinChance() { return number("parallelNetherRuinChance"); }
    public double netherRuinAttemptChance() {
        return Math.min(1, netherRuinChance() * number("parallelNetherRuinDensityMultiplier"));
    }
    public int netherRuinFoundationDepth() { return integer("parallelNetherRuinFoundationDepth"); }
    public double netherScrapChance() { return number("parallelNetherScrapChance"); }
    public int netherArtilleryWidth() { return integer("parallelNetherArtilleryWidth"); }
    public int netherArtilleryLength() { return integer("parallelNetherArtilleryLength"); }
    public int netherArtilleryHeight() { return integer("parallelNetherArtilleryHeight"); }
    public int netherBridgeWidth() { return integer("parallelNetherBridgeWidth"); }
    public int netherBridgeLength() { return integer("parallelNetherBridgeLength"); }
    public int netherBridgeHeight() { return integer("parallelNetherBridgeHeight"); }
    public int netherEnergyWidth() { return integer("parallelNetherEnergyWidth"); }
    public int netherEnergyLength() { return integer("parallelNetherEnergyLength"); }
    public int netherEnergyHeight() { return integer("parallelNetherEnergyHeight"); }
    public int netherLaboratoryWidth() { return integer("parallelNetherLaboratoryWidth"); }
    public int netherLaboratoryLength() { return integer("parallelNetherLaboratoryLength"); }
    public int netherLaboratoryHeight() { return integer("parallelNetherLaboratoryHeight"); }
    public int endBorderRadius() { return integer("parallelEndBorderRadius"); }
    public double visualStrength() { return number("parallelVisualStrength"); }

    /** Stable semantic keys, deliberately independent of enum ordinals and registry order. */
    public double categoryWeight(String category) { return weight("Category", category); }
    public double timeWeight(String time) { return weight("Time", time); }
    public double weatherWeight(String weather) { return weight("Weather", weather); }
    public double moonWeight(String moon) { return weight("Moon", moon); }
    public double visualWeight(String visual) { return weight("Visual", visual); }
    public double gravityWeight(String gravity) { return weight("Gravity", gravity); }
    public double presetWeight(String preset) { return weight("Preset", preset); }
    public double macroWeight(String theme, String macro) { return weight(title(theme) + "Macro", macro); }
    public double netherRuinWeight(String structure) { return weight("Nether", structure); }
    private double weight(String group, String key) { return number("parallel" + group + title(key) + "Weight"); }
    private int integer(String key) { return values.get(key).intValue(); }
    private double number(String key) {
        Number value = values.get(key);
        if (value == null) throw new IllegalArgumentException("Unknown multiverse option: " + key);
        return value.doubleValue();
    }
    private static String title(String value) {
        StringBuilder result = new StringBuilder();
        for (String part : value.toLowerCase(Locale.ROOT).split("_"))
            if (!part.isEmpty()) result.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        return result.toString();
    }

    public static MultiverseOptions parse(UnmodifiableConfig config, String source, List<String> invalid) {
        Map<String, Number> result = new LinkedHashMap<>();
        for (Spec spec : SPECS.values()) {
            if (!spec.configurable()) {
                result.put(spec.key(), spec.fallback());
                continue;
            }
            Object raw = config.get(spec.key());
            if (spec.integer())
                result.put(spec.key(), ConfigValues.integer(spec.key(), raw, source, spec.fallback().intValue(),
                    (int)spec.min(), (int)spec.max(), invalid));
            else result.put(spec.key(), ConfigValues.decimal(spec.key(), raw, source, spec.fallback().doubleValue(),
                    spec.min(), spec.max(), invalid));
        }
        combinations(result, invalid);
        return new MultiverseOptions(result);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("schema", 1);
        for (Spec spec : SPECS.values()) {
            if (spec.integer()) tag.putInt(spec.key(), integer(spec.key()));
            else tag.putDouble(spec.key(), number(spec.key()));
        }
        return tag;
    }

    /** Missing/invalid fields use release defaults, never the administrator's current settings. */
    public static MultiverseOptions load(CompoundTag tag) {
        Map<String, Number> result = defaultValues();
        // beta6 snapshots must not move their deterministic centres or alter completed neighbours.
        if (!tag.contains("parallelLocalMacroDensityMultiplier"))
            result.put("parallelLocalMacroDensityMultiplier", 1.0);
        if (!tag.contains("parallelNetherRuinDensityMultiplier"))
            result.put("parallelNetherRuinDensityMultiplier", 1.0);
        if (!tag.contains("parallelNetherRuinFoundationDepth"))
            result.put("parallelNetherRuinFoundationDepth", 4);
        for (Spec spec : SPECS.values()) {
            if (!tag.contains(spec.key(), Tag.TAG_ANY_NUMERIC)) continue;
            double value = tag.getDouble(spec.key());
            if (!Double.isFinite(value) || value < spec.min() || value > spec.max()) continue;
            if (spec.integer()) {
                if (value == Math.rint(value)) result.put(spec.key(), (int)value);
            } else result.put(spec.key(), value);
        }
        combinations(result, new ArrayList<>());
        return new MultiverseOptions(result);
    }

    public static Map<String, String> templates() {
        Map<String, String> result = new LinkedHashMap<>();
        boolean macroSizes = true;
        for (Spec spec : SPECS.values()) {
            if (!spec.configurable()) continue;
            if (spec.key().equals("parallelFloodHeightMin")) macroSizes = false;
            String note;
            if (!spec.detailed()) {
                String item = spec.note().split("；本项", 2)[1].split("，", 2)[0];
                note = "# " + spec.note().substring(0, spec.note().indexOf('：')) + "：本项" + item;
            } else note = fullNote(spec, !macroSizes || spec.key().equals("parallelMacroRegionSize"));
            result.put(spec.key(), note + "\n" + spec.key() + " = " + spec.fallback() + "\n");
        }
        return Collections.unmodifiableMap(result);
    }

    /** Linked: ConfigPresentation retires only these known keys and refreshes exact generated notes. */
    static boolean internal(String key) {
        Spec spec = SPECS.get(key);
        return spec != null && !spec.configurable();
    }
    static String legacyNote(String key) {
        // ConfigPresentation compares the whole generated line. Never edit player-supplied notes or weights.
        String note = fullNote(SPECS.get(key), true);
        return key.startsWith("parallelGravity") ? note.replace(GRAVITY_NOTE,
            "重力子项相对权重：Low半重力、Double双倍重力，不覆盖实体基础属性") : note;
    }
    private static String fullNote(Spec spec, boolean includeTiming) {
        String range = spec.integer() ? (int)spec.min() + "～" + (int)spec.max()
            : spec.min() + "～" + spec.max();
        String timing = spec.key().equals("parallelVisualStrength") ? "客户端即时生效"
            : spec.key().equals("parallelEndBorderRadius") ? "下次挂载生效"
            : "仅新建宇宙生效，已有宇宙未生成区域也沿用创建快照";
        return "# " + spec.note() + "；" + (spec.integer() ? "整数 " : "数值 ") + range
            + "，默认/非法值 " + spec.fallback() + (includeTiming ? "；" + timing : "") + "。";
    }

    /** Heading keys are shared by fresh templates and existing-file regrouping. */
    static Map<String, String> sections() {
        return Map.of(
            "parallelMacroRegionSize", "#---------------- 多元宇宙：大型地貌尺寸与密度 ----------------",
            "parallelFloodHeightMin", "#---------------- 多元宇宙：淹没与林冠 ----------------",
            "parallelAlternativePresetChance", "#---------------- 多元宇宙：预设、词条与权重 ----------------",
            "parallelNetherRuinRegionSize", "#---------------- 多元宇宙：下界遗迹与碎片 ----------------",
            "parallelEndBorderRadius", "#---------------- 多元宇宙：末地边界 ----------------",
            "parallelVisualStrength", "#---------------- 多元宇宙：客户端视觉 ----------------");
    }

    private static Map<String, Number> defaultValues() {
        Map<String, Number> result = new LinkedHashMap<>();
        SPECS.forEach((key, spec) -> result.put(key, spec.fallback()));
        return result;
    }
    private static void combinations(Map<String, Number> values, List<String> invalid) {
        for (String key : SPECS.keySet()) {
            if (!key.endsWith("Min")) continue;
            String max = key.substring(0, key.length() - 3) + "Max";
            if (values.get(key).doubleValue() > values.get(max).doubleValue()) {
                values.put(key, SPECS.get(key).fallback());
                values.put(max, SPECS.get(max).fallback());
                invalid.add(key + "/" + max);
            }
        }
        for (String group : List.of("Time", "Weather", "Moon", "Visual", "Gravity", "Preset",
                "WarMacro", "DerelictMacro", "NetherWar", "NetherDerelict")) {
            String prefix = "parallel" + group;
            List<String> keys = SPECS.keySet().stream().filter(k -> k.startsWith(prefix) && k.endsWith("Weight")).toList();
            if (!keys.isEmpty() && keys.stream().mapToDouble(k -> values.get(k).doubleValue()).sum() == 0) {
                keys.forEach(k -> values.put(k, SPECS.get(k).fallback()));
                invalid.add(prefix + "Weights");
            }
        }
    }
    private static Map<String, Spec> definitions() {
        Map<String, Spec> result = new LinkedHashMap<>();
        add(result, "MacroRegionSize", "局部大地貌候选区域边长（格），每区最多一处；大尺寸增加生成开销", 1536, 512, 16384);
        add(result, "MacroChance", "每区域规划大地貌的概率，35%写0.35", .35, 0, 1);
        add(result, "LocalMacroDensityMultiplier",
            "仅新宇宙五类局部大地貌的尝试频率倍率；1.10为相对增加10%（默认35%变38.5%），不影响淹没或类型权重；有效概率最高1",
            1.10, 0, 4);
        range(result, "CraterDiameter", "陨石坑直径（格）", 256, 384, 32, 2048);
        range(result, "CraterDepth", "陨石坑下切深度（格），保留底部基岩", 40, 64, 1, 320);
        range(result, "RiftLength", "裂谷长度（格）", 512, 896, 64, 4096);
        range(result, "RiftWidth", "裂谷宽度（格）", 24, 48, 4, 256);
        range(result, "RiftDepth", "裂谷下切深度（格），保留底部基岩", 48, 96, 1, 320);
        range(result, "CanopyDiameter", "巨树或巨菌区域直径（格）", 256, 384, 32, 2048);
        range(result, "CanopyHeight", "林冠主体高出当地地面的高度（格）", 40, 64, 8, 256);
        range(result, "CutDiameter", "几何切口横向尺寸（格）", 160, 256, 16, 2048);
        range(result, "CutDepth", "几何切口下切深度（格），保留底部基岩", 48, 96, 1, 320);
        range(result, "CollapseDiameter", "塌陷区域直径（格）", 192, 320, 32, 2048);
        range(result, "CollapseDepth", "塌陷下切深度（格），保留底部基岩", 48, 96, 1, 320);
        range(result, "FloodHeight", "淹没水位H（最高完整水方块为H-1），创建时等概率选定整数", 70, 98, -63, 319);
        add(result, "FungalChance", "林冠选为巨菌的概率，其余巨树；全宇宙固定", .5, 0, 1);
        add(result, "OceanStructureMultiplier", "淹没宇宙新生成原海洋的神殿和沉船候选密度倍率，不补镜像旧结构", 1.25, 1, 4);
        add(result, "AlternativePresetChance", "仅异源宇宙改用放大化或巨型群系的概率，占用一个通用槽", .25, 0, 1);
        add(result, "NightThunderChance", "已抽中永夜时升级为永久雷暴的条件概率，仍占一槽且排除其他天气", .10, 0, 1);
        weights(result, "Category", "通用类别相对权重：Time时间、Weather天气、Visual视觉、Moon月相、Gravity重力；类别不重复，保持正数保证互斥后填满槽", .001,
            "TIME", "WEATHER", "VISUAL", "MOON", "GRAVITY");
        weights(result, "Time", "时间子项相对权重：Day永昼、Night永夜、Long四倍昼夜", 0, "DAY", "NIGHT", "LONG");
        weights(result, "Weather", "天气子项相对权重：Clear常晴、Rain绵雨", 0, "CLEAR", "RAIN");
        weights(result, "Moon", "固定月相相对权重：Full满月、New新月", 0, "FULL", "NEW");
        weights(result, "Visual", "视觉子项相对权重：Cyan冷青、Lilac淡紫、Amber浅琥珀、Green灰绿", 0, "CYAN", "LILAC", "AMBER", "GREEN");
        weights(result, "Gravity", GRAVITY_NOTE, 0, "LOW", "DOUBLE");
        weights(result, "Preset", "替代预设相对权重：Amplified放大化、LargeBiomes巨型生物群系", 0, "AMPLIFIED", "LARGE_BIOMES");
        weights(result, "WarMacro", "战争地貌相对权重：Rift裂谷、Cut几何切割、Collapse塌陷", 0, "RIFT", "CUT", "COLLAPSE");
        weights(result, "DerelictMacro", "破败地貌相对权重：Crater陨石坑、Rift裂谷、Canopy林冠、Collapse塌陷、Flood淹没", 0,
            "CRATER", "RIFT", "CANOPY", "COLLAPSE", "FLOOD");
        add(result, "NetherRuinRegionSize", "下界遗迹候选区域边长（格），两个类型合计每区最多一处", 1024, 128, 16384);
        add(result, "NetherRuinChance", "每个下界候选区域尝试一处遗迹的合计概率，空间不合适则跳过", .25, 0, 1);
        add(result, "NetherRuinDensityMultiplier",
            "新宇宙四种下界遗迹的尝试频率倍率；1.15为相对增加15%（默认25%变28.75%），主题与各类相对比例不变；有效概率最高1",
            1.15, 0, 4);
        add(result, "NetherRuinFoundationDepth",
            "下界遗迹支柱向地板下方延伸的深度（格），适应天然高低差；不改变地上主体尺寸，不穿流体/机器/未知方块",
            24, 4, 32);
        add(result, "NetherScrapChance", "每处完整下界遗迹独立获得一片合金碎片的概率，不与每箱稀有门槛相乘", .30, 0, 1);
        netherSize(result, "Artillery", 32, 32, 20);
        netherSize(result, "Bridge", 48, 24, 16);
        netherSize(result, "Energy", 40, 32, 24);
        netherSize(result, "Laboratory", 32, 32, 20);
        weights(result, "NetherWar", "战争下界遗迹相对权重：Artillery炮台、Bridge补给桥", 0, "ARTILLERY", "BRIDGE");
        weights(result, "NetherDerelict", "破败下界遗迹相对权重：Energy能源站、Laboratory实验站", 0, "ENERGY", "LABORATORY");
        add(result, "EndBorderRadius", "平行末地以原点为中心的方形边界半径（格），不改变主世界或下界", 4096, 128, 29999984);
        add(result, "VisualStrength", "本客户端天空染色和额外空气薄雾强度，0关闭、1完整；不影响水、熔岩或生存效果", 1.0, 0, 1);
        return Collections.unmodifiableMap(result);
    }
    private static void range(Map<String, Spec> result, String key, String note, int low, int high, int min, int max) {
        add(result, key + "Min", note + "下限；下限大于上限时两项一起恢复默认", low, min, max);
        add(result, key + "Max", note + "上限", high, min, max);
    }
    private static void weights(Map<String, Spec> result, String group, String note, double min, String... keys) {
        for (String key : keys) {
            String full = "parallel" + group + title(key) + "Weight";
            result.put(full, new Spec(full, note + "；本项" + key
                + (min == 0 ? "，0禁用；同组全0则整组恢复默认" : ""), 1.0, min, 10000, key.equals(keys[0])));
        }
    }
    /** Built-in for new universes; serialized creation snapshots still retain their original dimensions. */
    private static void netherSize(Map<String, Spec> result, String key, int width, int length, int height) {
        add(result, "Nether" + key + "Width", null, width, 16, 96);
        add(result, "Nether" + key + "Length", null, length, 16, 96);
        add(result, "Nether" + key + "Height", null, height, 8, 64);
    }
    private static void add(Map<String, Spec> result, String key, String note, Number fallback, double min, double max) {
        String full = "parallel" + key;
        result.put(full, new Spec(full, note, fallback, min, max));
    }
    @Override public boolean equals(Object other) { return other instanceof MultiverseOptions options && values.equals(options.values); }
    @Override public int hashCode() { return values.hashCode(); }
    @Override public String toString() { return values.toString(); }
}
