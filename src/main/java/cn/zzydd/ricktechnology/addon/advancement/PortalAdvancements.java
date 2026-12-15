package cn.zzydd.ricktechnology.addon.advancement;

import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import net.minecraft.server.level.ServerPlayer;

import java.util.Objects;

/** Linked to PortalHooks, the native pair-completion hook and the TELEPORTED return hook. */
public final class PortalAdvancements {
    public static final String PING="advancementPing";
    private static final String MARKED_ENTRANCE="advancementMarkedEntrance";
    private static final String PAID="advancementCompensated";
    private PortalAdvancements() {}

    public static void created(PortalHooks.Scope scope) {
        if(scope==null||scope.advancementSource==null)return;
        var source=scope.advancementSource;
        if(scope.metadata.getBoolean(PING))PortalHooks.data(source).putBoolean(MARKED_ENTRANCE,true);
        if(scope.advancementFuelPaid) {
            var target=PortalPairService.partner(source);
            if(target==null)return;
            PortalHooks.data(source).putBoolean(PAID,true);
            PortalHooks.data(target).putBoolean(PAID,true);
        }
    }

    public static void traversed(ServerPlayer player,PortalEntity source,PortalEntity target) {
        if(target==null||player.level()!=target.level())return;
        if(source.ownerId().equals(player.getUUID())) {
            var metadata=PortalHooks.data(source);
            if(metadata.getBoolean("emergency"))AddonAdvancement.EMERGENCY.award(player);
            if(metadata.getBoolean(MARKED_ENTRANCE))AddonAdvancement.PING.award(player);
            if(metadata.getBoolean(PAID))AddonAdvancement.FUEL.award(player);
        }
        if(target.level()==source.level())return;
        var arrived=player.serverLevel();
        if(CitadelAccess.isCitadel(arrived.dimension()))AddonAdvancement.CITADEL.award(player);
        var universe=WorldMountAdapter.id(arrived);
        if(universe==null||Objects.equals(universe,WorldMountAdapter.id(source.level()))||!WorldMountAdapter.owns(arrived))return;
        var entry=UniverseCatalog.get(player.server).get(universe);
        if(entry!=null&&entry.kind()==UniverseCatalog.Kind.MIRROR)AddonAdvancement.MIRROR.award(player);
    }
}
