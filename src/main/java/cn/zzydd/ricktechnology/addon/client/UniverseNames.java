package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.network.UniverseSelectionPolicy;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Connection-local labels only. Dimension identities and target drafts remain untouched. */
public final class UniverseNames {
    private static final Map<UUID,String> NAMES=new HashMap<>();
    private static final Map<UUID,Integer> VISITS=new HashMap<>();
    private UniverseNames() {}
    public static void accept(CompoundTag data) {
        CompoundTag names=data.getCompound("names");
        for(String id:names.getAllKeys()) {
            try { remember(UUID.fromString(id),names.getString(id)); }
            catch(IllegalArgumentException ignored) {}
        }
        CompoundTag visits=data.getCompound("visits");
        for(String id:visits.getAllKeys()) {
            try { VISITS.put(UUID.fromString(id),visits.getInt(id)&7); }
            catch(IllegalArgumentException ignored) {}
        }
        for(Tag raw:data.getList("rows",Tag.TAG_COMPOUND)) {
            CompoundTag row=(CompoundTag)raw;
            if(row.hasUUID("id")) {
                remember(row.getUUID("id"),row.getString("address"));
                if(row.contains("visited")) VISITS.put(row.getUUID("id"),row.getInt("visited")&7);
            }
        }
    }
    private static void remember(UUID id,String address) {
        if(!address.isBlank()&&address.length()<=64)NAMES.put(id,address);
    }
    /** Null delegates non-addon dimensions to their native/BTC presentation. */
    public static String label(ResourceLocation dimension) {
        if(!dimension.getNamespace().equals(RickTechnologyAddon.ID))return null;
        String[] parts=dimension.getPath().split("/");
        var child=UniverseDimension.of(dimension);
        if(parts.length!=3||child==null)return null;
        try { return NAMES.getOrDefault(UUID.fromString(parts[1]),"C-?")+" · "+dimensionLabel(child).getString(); }
        catch(IllegalArgumentException ignored) { return null; }
    }
    public static Component dimensionLabel(UniverseDimension child) {
        return Component.translatable("gui.rick_technology_addon.universe.dimension."+child.suffix());
    }
    /** Fail closed only for addon child targets. Native/BTC dimensions remain their owner's concern. */
    public static boolean selectable(ResourceLocation dimension) {
        if(!dimension.getNamespace().equals(RickTechnologyAddon.ID))return true;
        var child=UniverseDimension.of(dimension);
        if(child==null)return true;
        UUID id=UUID.fromString(dimension.getPath().split("/")[1]);
        return UniverseSelectionPolicy.selectable(child.ordinal(),VISITS.getOrDefault(id,0));
    }
    public static void clear() { NAMES.clear(); VISITS.clear(); }
}
