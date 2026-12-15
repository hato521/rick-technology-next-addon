package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import java.util.UUID;

/** The child identity shared by catalog, mount, storage, travel and presentation.
 * A syntactically valid key is not authorization: callers still check the catalog/mount. */
public enum UniverseDimension {
    OVERWORLD("overworld", "minecraft:overworld"),
    NETHER("nether", "minecraft:the_nether"),
    END("end", "minecraft:the_end");

    private final String suffix;
    private final String nativeId;
    UniverseDimension(String suffix, String nativeId) {
        this.suffix = suffix;
        this.nativeId = nativeId;
    }
    public String suffix() { return suffix; }
    public ResourceKey<Level> nativeKey() {
        return switch(this) { case OVERWORLD -> Level.OVERWORLD; case NETHER -> Level.NETHER; case END -> Level.END; };
    }
    public ResourceKey<Level> key(UUID universe) {
        return ResourceKey.create(Registries.DIMENSION,
            new ResourceLocation(RickTechnologyAddon.ID, "universe/" + universe + "/" + suffix));
    }
    public static UniverseDimension of(Level level) { return of(level.dimension().location()); }
    /** Native dimensions are recognized too, but unrelated custom dimensions are never guessed. */
    public static UniverseDimension of(ResourceLocation location) {
        for (UniverseDimension child : values()) if (child.nativeId.equals(location.toString())) return child;
        if (!RickTechnologyAddon.ID.equals(location.getNamespace())) return null;
        String[] parts = location.getPath().split("/", -1);
        if (parts.length != 3 || !parts[0].equals("universe")) return null;
        try { UUID.fromString(parts[1]); }
        catch (IllegalArgumentException invalid) { return null; }
        return fromSuffix(parts[2]);
    }
    public static UniverseDimension fromSuffix(String suffix) {
        for (UniverseDimension child : values()) if (child.suffix.equals(suffix)) return child;
        return null;
    }
}
