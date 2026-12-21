package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.MultiverseOptions;
import com.electronwill.nightconfig.toml.TomlParser;
import net.minecraft.nbt.CompoundTag;
import java.util.*;

/** Deliberately does NOT bootstrap Minecraft: catalog creation must remain a pure directory operation. */
public final class UniverseTraitsTest {
    public static void main(String[] args) {
        UUID id = new UUID(13, 37);
        assert UniverseTraits.legacy().isLegacy();
        assert UniverseTraits.load(new CompoundTag()).equals(UniverseTraits.legacy());
        assert UniverseTraits.load(UniverseTraits.legacy().save()).isLegacy();
        UniverseCatalog catalog = new UniverseCatalog();
        var entry = catalog.create(id, UniverseCatalog.Kind.MIRROR, 444, UniverseCatalog.Theme.WAR, 16);
        assert entry.traits().initialized() && entry.traits().slotCount() == 3;
        assert UniverseCatalog.load(catalog.save(new CompoundTag())).get(entry.id()).traits().equals(entry.traits())
            : "Catalog create/save/load must not require registry bootstrap";
        for (var kind : UniverseCatalog.Kind.values()) for (var theme : UniverseCatalog.Theme.values()) {
            var first = UniverseTraits.create(id, kind, theme, 101);
            assert first.equals(UniverseTraits.create(id, kind, theme, 101));
            assert first.equals(UniverseTraits.load(first.save()));
            assert first.slotCount() == 3 : first;
            assert !first.description().isBlank();
        }
        int nights = 0, thunder = 0, low = 0, high = 0, alternatives = 0, amplified = 0;
        for (int seed = 0; seed < 60000; seed++) {
            var theme = UniverseCatalog.Theme.values()[seed % 3];
            var traits = UniverseTraits.create(new UUID(7, seed), UniverseCatalog.Kind.DIFFERENT_SEED, theme, seed,
                MultiverseOptions.DEFAULTS);
            assert traits.slotCount() == 3 : traits;
            assert traits.floodHeight() >= 70 && traits.floodHeight() <= 98;
            assert traits.categories().size() <= 3;
            assert theme != UniverseCatalog.Theme.PRISTINE || traits.macro() == UniverseTraits.Macro.NONE;
            assert theme != UniverseCatalog.Theme.WAR || Set.of(UniverseTraits.Macro.RIFT, UniverseTraits.Macro.CUT,
                UniverseTraits.Macro.COLLAPSE).contains(traits.macro());
            assert theme != UniverseCatalog.Theme.DERELICT || traits.macro() != UniverseTraits.Macro.CUT;
            assert traits.time() != UniverseTraits.Time.DAY || traits.moon() == UniverseTraits.Moon.NATURAL;
            assert traits.weather() != UniverseTraits.Weather.THUNDER || traits.time() == UniverseTraits.Time.NIGHT;
            if (traits.time() == UniverseTraits.Time.NIGHT) {
                nights++;
                if (traits.weather() == UniverseTraits.Weather.THUNDER) {
                    thunder++;
                    assert !traits.categories().contains(UniverseTraits.Category.WEATHER);
                }
            }
            if (traits.gravityMultiplier() == .5) low++;
            if (traits.gravityMultiplier() == 1.2) high++;
            if (traits.preset() != UniverseTraits.Preset.DEFAULT) alternatives++;
            if (traits.preset() == UniverseTraits.Preset.AMPLIFIED) amplified++;
            if (seed < 500) assert traits.equals(UniverseTraits.load(traits.save()));
        }
        assert Math.abs(thunder / (double)nights - .10) < .015 : thunder + "/" + nights;
        assert Math.abs(alternatives / 60000.0 - .25) < .01;
        assert Math.abs(amplified / (double)alternatives - .5) < .02;
        assert Math.abs(low / (double)(low + high) - .5) < .02;
        for (var kind : List.of(UniverseCatalog.Kind.MIRROR, UniverseCatalog.Kind.SAME_SEED_FRESH))
            for (int seed = 0; seed < 1000; seed++)
                assert UniverseTraits.create(id, kind, UniverseCatalog.Theme.PRISTINE, seed).preset() == UniverseTraits.Preset.DEFAULT;
        String custom = "parallelMacroRegionSize = 2048\nparallelNetherScrapChance = 0.73\nparallelFloodHeightMin = 80\nparallelFloodHeightMax = 80\n";
        var invalid = new ArrayList<String>();
        var options = MultiverseOptions.parse(new TomlParser().parse(custom), custom, invalid);
        assert invalid.isEmpty();
        var snap = UniverseTraits.create(id, UniverseCatalog.Kind.DIFFERENT_SEED, UniverseCatalog.Theme.DERELICT, 71, options);
        var restored = UniverseTraits.load(snap.save());
        assert restored.generation().macroRegionSize() == 2048;
        assert restored.generation().netherScrapChance() == .73;
        assert restored.floodHeight() == 80;
        CompoundTag old = restored.save();
        old.putString("gravity", "DOUBLE");
        var heavy = UniverseTraits.load(old);
        assert heavy.gravityMultiplier() == 1.2 && heavy.description().contains("高重力（1.2倍）");
        assert heavy.save().equals(old) : "A legacy DOUBLE entry must keep its exact saved traits and weights";
        old.putString("gravity", "LOW");
        var light = UniverseTraits.load(old);
        assert light.gravityMultiplier() == .5 && light.description().contains("低重力（0.5倍）");
        assert light.save().equals(old);
        CompoundTag unknown = restored.save(); unknown.putInt("schema", 400);
        assert UniverseTraits.load(unknown).isLegacy() : "Do not redraw or interpret future schemas";
        CompoundTag corrupt = restored.save(); corrupt.putString("gravity", "UNRECOGNIZED");
        assert UniverseTraits.load(corrupt).isLegacy();
        System.out.println("PASS UniverseTraits: no registry bootstrap; 60000 slot/mutex samples; night thunder="
            + thunder + "/" + nights + "; presets=" + alternatives + "; gravity low/high=" + low + "/" + high
            + "; creation snapshots/NBT/legacy stable");
    }
}
