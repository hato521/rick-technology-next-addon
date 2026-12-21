package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.MultiverseOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import java.util.*;
import java.util.function.ToDoubleFunction;

/**
 * Linked: UniverseCatalog.Entry, UniverseEnvironment and macro/Nether planners.
 * These are creation-time facts, not live configuration or per-chunk random rolls.
 * Names, not ordinals, form the persistent contract. Legacy entries are never upgraded.
 */
public record UniverseTraits(boolean initialized, Macro macro, Preset preset, int floodHeight,
        boolean fungal, Time time, Weather weather, Visual visual, Moon moon, Gravity gravity,
        MultiverseOptions generation) {
    public enum Macro { NONE, CRATER, RIFT, CANOPY, CUT, COLLAPSE, FLOOD }
    public enum Preset { DEFAULT, AMPLIFIED, LARGE_BIOMES }
    public enum Category { TIME, WEATHER, VISUAL, MOON, GRAVITY }
    public enum Time { NORMAL, DAY, NIGHT, LONG }
    public enum Weather { NORMAL, CLEAR, RAIN, THUNDER }
    public enum Moon { NATURAL, FULL, NEW }
    public enum Visual {
        NONE(0), CYAN(0x75A7AD), LILAC(0xA58FB8), AMBER(0xB6A079), GREEN(0x83A18A);
        private final int rgb;
        Visual(int rgb) { this.rgb = rgb; }
        public int rgb() { return rgb; }
    }
    public enum Gravity {
        // DOUBLE is the saved NBT and weight key. At 1.2x a plain jump clears a full block
        // for three ticks. Even 1.5x peaks below one block with the vanilla 0.42 impulse.
        NORMAL(1), LOW(.5), DOUBLE(1.2);
        private final double multiplier;
        Gravity(double multiplier) { this.multiplier = multiplier; }
        public double multiplier() { return multiplier; }
    }
    private static final UniverseTraits LEGACY = new UniverseTraits(false, Macro.NONE, Preset.DEFAULT, 70,
        false, Time.NORMAL, Weather.NORMAL, Visual.NONE, Moon.NATURAL, Gravity.NORMAL, MultiverseOptions.DEFAULTS);

    public UniverseTraits {
        Objects.requireNonNull(macro); Objects.requireNonNull(preset); Objects.requireNonNull(time);
        Objects.requireNonNull(weather); Objects.requireNonNull(visual); Objects.requireNonNull(moon);
        Objects.requireNonNull(gravity); Objects.requireNonNull(generation);
        if (floodHeight < -63 || floodHeight > 319) throw new IllegalArgumentException("Invalid flood height");
        if (time == Time.DAY && moon != Moon.NATURAL) throw new IllegalArgumentException("Day excludes fixed moon");
        if (weather == Weather.THUNDER && time != Time.NIGHT) throw new IllegalArgumentException("Thunder requires eternal night");
    }

    public static UniverseTraits legacy() { return LEGACY; }
    public boolean isLegacy() { return !initialized; }
    public double gravityMultiplier() { return gravity.multiplier(); }
    public int visualRgb() { return visual.rgb(); }
    public boolean hasVisual() { return visual != Visual.NONE; }
    public boolean eternalNight() { return time == Time.NIGHT; }
    public int fixedMoonPhase() { return moon == Moon.FULL ? 0 : moon == Moon.NEW ? 4 : -1; }

    public static UniverseTraits create(UUID id, UniverseCatalog.Kind kind, UniverseCatalog.Theme theme, long seed) {
        return create(id, kind, theme, seed, AddonConfig.multiverse());
    }
    /** Explicit snapshot seam for deterministic tests and callers which already captured configuration. */
    public static UniverseTraits create(UUID id, UniverseCatalog.Kind kind, UniverseCatalog.Theme theme, long seed,
            MultiverseOptions options) {
        Objects.requireNonNull(id); Objects.requireNonNull(kind); Objects.requireNonNull(theme);
        Objects.requireNonNull(options);
        long base = mix(seed ^ id.getMostSignificantBits() ^ Long.rotateLeft(id.getLeastSignificantBits(), 23));
        Random terrain = new Random(base ^ 0x7E22B51C9104A6D3L);
        Macro macro = switch (theme) {
            case PRISTINE -> Macro.NONE;
            case WAR -> pick(terrain, List.of(Macro.RIFT, Macro.CUT, Macro.COLLAPSE),
                value -> options.macroWeight("WAR", value.name()));
            case DERELICT -> pick(terrain, List.of(Macro.CRATER, Macro.RIFT, Macro.FLOOD, Macro.CANOPY, Macro.COLLAPSE),
                value -> options.macroWeight("DERELICT", value.name()));
        };
        int height = options.floodHeightMin() + terrain.nextInt(options.floodHeightMax() - options.floodHeightMin() + 1);
        boolean fungal = terrain.nextDouble() < options.fungalChance();
        Random presetRandom = new Random(base ^ 0x269CE420D51F88B7L);
        Preset preset = kind == UniverseCatalog.Kind.DIFFERENT_SEED && presetRandom.nextDouble() < options.alternativePresetChance()
            ? pick(presetRandom, List.of(Preset.AMPLIFIED, Preset.LARGE_BIOMES), p -> options.presetWeight(p.name()))
            : Preset.DEFAULT;
        int slots = (theme == UniverseCatalog.Theme.PRISTINE ? 3 : 2) - (preset == Preset.DEFAULT ? 0 : 1);
        Random random = new Random(base ^ 0x61C587F2A903D4BEL);
        EnumSet<Category> selected = EnumSet.noneOf(Category.class);
        Time time = Time.NORMAL; Weather weather = Weather.NORMAL;
        Visual visual = Visual.NONE; Moon moon = Moon.NATURAL; Gravity gravity = Gravity.NORMAL;
        // Five nonzero category weights guarantee completion. Each category is selected at most once;
        // at most one earlier weather/moon is displaced by the unique time draw (no probability retries).
        for (int attempts = 0; selected.size() < slots && attempts < 6; attempts++) {
            EnumSet<Category> allowed = EnumSet.allOf(Category.class);
            allowed.removeAll(selected);
            if (time == Time.DAY) allowed.remove(Category.MOON);
            if (weather == Weather.THUNDER) allowed.remove(Category.WEATHER);
            Category category = pick(random, new ArrayList<>(allowed), c -> options.categoryWeight(c.name()));
            selected.add(category);
            switch (category) {
                case TIME -> {
                    time = pick(random, List.of(Time.DAY, Time.NIGHT, Time.LONG), t -> options.timeWeight(t.name()));
                    if (time == Time.DAY) {
                        selected.remove(Category.MOON);
                        moon = Moon.NATURAL;
                    }
                    // Exactly one conditional roll. Removing an earlier weather slot is not rerolling time.
                    if (time == Time.NIGHT && random.nextDouble() < options.nightThunderChance()) {
                        selected.remove(Category.WEATHER);
                        weather = Weather.THUNDER;
                    }
                }
                case WEATHER -> weather = pick(random, List.of(Weather.CLEAR, Weather.RAIN), w -> options.weatherWeight(w.name()));
                case VISUAL -> visual = pick(random, List.of(Visual.CYAN, Visual.LILAC, Visual.AMBER, Visual.GREEN),
                    v -> options.visualWeight(v.name()));
                case MOON -> moon = pick(random, List.of(Moon.FULL, Moon.NEW), m -> options.moonWeight(m.name()));
                case GRAVITY -> gravity = pick(random, List.of(Gravity.LOW, Gravity.DOUBLE), g -> options.gravityWeight(g.name()));
            }
        }
        if (selected.size() != slots) throw new IllegalStateException("Incomplete universe trait slots");
        return new UniverseTraits(true, macro, preset, height, fungal, time, weather, visual, moon, gravity, options);
    }

    public Set<Category> categories() {
        EnumSet<Category> result = EnumSet.noneOf(Category.class);
        if (time != Time.NORMAL) result.add(Category.TIME);
        if (weather == Weather.CLEAR || weather == Weather.RAIN) result.add(Category.WEATHER);
        if (visual != Visual.NONE) result.add(Category.VISUAL);
        if (moon != Moon.NATURAL) result.add(Category.MOON);
        if (gravity != Gravity.NORMAL) result.add(Category.GRAVITY);
        return Collections.unmodifiableSet(result);
    }
    public int slotCount() { return categories().size() + (macro == Macro.NONE ? 0 : 1) + (preset == Preset.DEFAULT ? 0 : 1); }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("schema", 1); tag.putBoolean("initialized", initialized);
        tag.putString("macro", macro.name()); tag.putString("preset", preset.name());
        tag.putInt("floodHeight", floodHeight); tag.putBoolean("fungal", fungal);
        tag.putString("time", time.name()); tag.putString("weather", weather.name());
        tag.putString("visual", visual.name()); tag.putString("moon", moon.name());
        tag.putString("gravity", gravity.name()); tag.put("generation", generation.save());
        return tag;
    }
    /** Old/missing/unknown schema is inert, not permission to draw new traits. */
    public static UniverseTraits load(CompoundTag tag) {
        if (tag.getInt("schema") != 1 || !tag.getBoolean("initialized")) return legacy();
        try {
            if (!tag.contains("generation", Tag.TAG_COMPOUND) || !tag.contains("floodHeight", Tag.TAG_INT)) return legacy();
            return new UniverseTraits(true, Macro.valueOf(tag.getString("macro")), Preset.valueOf(tag.getString("preset")),
                tag.getInt("floodHeight"), tag.getBoolean("fungal"), Time.valueOf(tag.getString("time")),
                Weather.valueOf(tag.getString("weather")), Visual.valueOf(tag.getString("visual")),
                Moon.valueOf(tag.getString("moon")), Gravity.valueOf(tag.getString("gravity")),
                MultiverseOptions.load(tag.getCompound("generation")));
        } catch (IllegalArgumentException invalid) {
            return legacy();
        }
    }

    /** Stable plain text for server-owned network/HUD display; clients never draw or infer traits. */
    public String description() {
        if (!initialized) return "旧宇宙（未补抽特性）";
        List<String> result = new ArrayList<>();
        if (macro != Macro.NONE) result.add(switch (macro) {
            case CRATER -> "陨石坑"; case RIFT -> "裂谷"; case CANOPY -> fungal ? "巨型菌林" : "巨型林冠";
            case CUT -> "几何切割"; case COLLAPSE -> "塌陷"; case FLOOD -> "淹没（水位" + floodHeight + "）";
            default -> throw new IllegalStateException();
        });
        if (preset != Preset.DEFAULT) result.add(preset == Preset.AMPLIFIED ? "放大化" : "巨型生物群系");
        if (time != Time.NORMAL) result.add(switch (time) {
            case DAY -> "永昼"; case NIGHT -> weather == Weather.THUNDER ? "永夜＋永久雷暴" : "永夜";
            case LONG -> "漫长昼夜（4倍）"; default -> throw new IllegalStateException();
        });
        if (weather == Weather.CLEAR || weather == Weather.RAIN) result.add(weather == Weather.CLEAR ? "常晴" : "绵雨");
        if (visual != Visual.NONE) result.add(switch (visual) {
            case CYAN -> "冷青天空／薄雾"; case LILAC -> "淡紫天空／薄雾";
            case AMBER -> "浅琥珀天空／薄雾"; case GREEN -> "灰绿天空／薄雾"; default -> throw new IllegalStateException();
        });
        if (moon != Moon.NATURAL) result.add(moon == Moon.FULL ? "固定满月" : "固定新月");
        if (gravity != Gravity.NORMAL)
            result.add((gravity == Gravity.LOW ? "低重力" : "高重力") + "（" + gravity.multiplier() + "倍）");
        return String.join("、", result);
    }
    private static <T> T pick(Random random, List<T> values, ToDoubleFunction<T> weight) {
        double total = values.stream().mapToDouble(weight).sum();
        if (!(total > 0)) throw new IllegalArgumentException("Empty weighted trait group");
        double cursor = random.nextDouble() * total;
        T last = null;
        for (T value : values) {
            double amount = weight.applyAsDouble(value);
            if (amount <= 0) continue;
            last = value; cursor -= amount;
            if (cursor < 0) return value;
        }
        return Objects.requireNonNull(last);
    }
    private static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
        value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
        return value ^ (value >>> 31);
    }
}
