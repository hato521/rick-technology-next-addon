package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackLinkedSet;
import java.util.*;

/** NativePortalEvents scopes the actual crossing; ExpeditionService records only committed returns.
 * One live pair, one independent ledger per traveller. Items keep their native stacking data. */
public final class PortalDecaySessions {
    private static final String KEY="rick_technology_addon:portal_decay";
    private static final Map<UUID,PortalEntity> CROSSING=new HashMap<>();
    public record Crossing(UUID player,PortalEntity previous) {}
    private PortalDecaySessions() {}

    public static Crossing enter(Entity entity,PortalEntity source) {
        if(!(entity instanceof ServerPlayer player)
                ||WorldMountAdapter.id(source.level())==null&&WorldMountAdapter.id(source.partnerDimension())==null)return null;
        return new Crossing(player.getUUID(),CROSSING.put(player.getUUID(),source));
    }
    public static void exit(Crossing crossing) {
        if(crossing==null)return;
        if(crossing.previous()==null)CROSSING.remove(crossing.player());
        else CROSSING.put(crossing.player(),crossing.previous());
    }
    public static List<ItemStack> exemptions(ServerPlayer player) {
        var portal=CROSSING.get(player.getUUID());return portal==null?List.of():exemptions(EntityIdentity.data(portal),player.getUUID());
    }
    public static void committed(ServerPlayer player,List<ItemStack> groups) {
        var portal=CROSSING.get(player.getUUID());if(portal==null||groups.isEmpty())return;
        var data=EntityIdentity.data(portal);committed(data,player.getUUID(),groups);
        // Both endpoints carry the same traveller row, so direction and save/reload do not reset it.
        var partner=PortalPairService.partner(portal);
        if(partner!=null) {
            var other=EntityIdentity.data(partner);var rows=other.getCompound(KEY);
            rows.put(player.getUUID().toString(),data.getCompound(KEY).get(player.getUUID().toString()).copy());
            other.put(KEY,rows);
        }
    }
    static List<ItemStack> exemptions(CompoundTag portalData,UUID player) {
        var rows=portalData.getCompound(KEY).getList(player.toString(),Tag.TAG_COMPOUND);
        var result=new ArrayList<ItemStack>(rows.size());
        for(Tag row:rows){var item=ItemStack.of((CompoundTag)row);if(!item.isEmpty())result.add(item);}
        return result;
    }
    static void committed(CompoundTag portalData,UUID player,List<ItemStack> groups) {
        if(groups.isEmpty())return;
        var known=exemptions(portalData,player);
        // The index lasts for this commit only. Keep the saved list in its original
        // order and use the same native item, tag and Forge capability check as decay.
        var seen=ItemStackLinkedSet.createTypeAndTagSet();
        seen.addAll(known);
        for(ItemStack group:groups)if(seen.add(group))known.add(group.copyWithCount(1));
        var items=new ListTag();for(ItemStack item:known)items.add(item.save(new CompoundTag()));
        var rows=portalData.getCompound(KEY);rows.put(player.toString(),items);portalData.put(KEY,rows);
    }
    public static void clear(){CROSSING.clear();}
}
