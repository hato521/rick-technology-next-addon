package cn.zzydd.ricktechnology.addon.wheel;

import cn.zzydd.mcmod.rick_technology.api.PortalTargetCommitted;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.network.WaypointListPayload;
import cn.zzydd.mcmod.rick_technology.waypoint.*;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.network.WheelPackets.*;
import cn.zzydd.ricktechnology.addon.server.PortalLedger;
import cn.zzydd.ricktechnology.addon.sound.AddonSounds;
import cn.zzydd.ricktechnology.addon.weapon.WeaponService;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;

@Mod.EventBusSubscriber(modid="rick_technology_addon")
public final class WheelService {
    private static final String KEY="rick_technology_addon:waypoint_wheel";
    private record Session(int token, InteractionHand hand, ItemStack gun, ServerLevel world, AbstractContainerMenu menu, boolean editor) {
        boolean valid(ServerPlayer p) {
            return p.isAlive() && !p.isSpectator() && p.serverLevel()==world && p.getItemInHand(hand)==gun
                    && p.containerMenu==menu && (!editor || menu.stillValid(p));
        }
    }
    private static final Map<ServerPlayer,Session> active=new WeakHashMap<>();
    private static final Map<ServerPlayer,UUID> emergencyRequests=new WeakHashMap<>();

    @SubscribeEvent public static void emergencyAccepted(cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.EmergencyAccepted event) {
        interrupt(event.request.player);
        emergencyRequests.put(event.request.player,event.request.id);
    }
    @SubscribeEvent public static void finished(cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Finished event) {
        emergencyRequests.remove(event.request.player,event.request.id);
    }

    public static void open(ServerPlayer player, Open request) {
        var gun=player.getItemInHand(request.hand());
        if (!(gun.getItem() instanceof PortalGunItem) || !player.isAlive() || player.isSpectator()) return;
        boolean editor=request.menu()>=0;
        if (editor) {
            if (!(player.containerMenu instanceof PortalGunMenu menu) || menu.containerId!=request.menu()
                    || menu.hand()!=request.hand() || !menu.stillValid(player)) return;
        } else if (player.containerMenu!=player.inventoryMenu) return;
        var session=new Session(request.token(),request.hand(),gun,player.serverLevel(),player.containerMenu,editor);
        active.put(player,session);
        Diagnostics.debug("WHEEL_OPEN","owner",player.getUUID(),"token",session.token,"gun",gun.getItem(),"slot",player.getInventory().selected,"editor",editor);
        send(player,session,0);
    }

    public static void end(ServerPlayer player,int token) {
        Session session=active.get(player);
        if (session!=null && session.token==token) active.remove(player);
    }
    public static void interrupt(ServerPlayer player) { active.remove(player); }
    @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.ServerTickEvent e) {
        if (e.phase==net.minecraftforge.event.TickEvent.Phase.END && !active.isEmpty())
            active.entrySet().removeIf(entry -> {
                var session=entry.getValue();var player=entry.getKey();
                if(session.valid(player))return false;
                Diagnostics.debug("WHEEL_INVALIDATED","owner",player.getUUID(),"token",session.token,
                        "gun",player.getItemInHand(session.hand).getItem(),"slot",player.getInventory().selected);
                return true;
            });
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if(e.getEntity() instanceof ServerPlayer p) { interrupt(p); emergencyRequests.remove(p); }
    }
    @SubscribeEvent public static void clone(PlayerEvent.Clone e) {
        var old=EntityIdentity.data(e.getOriginal());
        if (old.contains(KEY,Tag.TAG_COMPOUND)) EntityIdentity.data(e.getEntity()).put(KEY,old.getCompound(KEY).copy());
    }

    private static Layout layout(ServerPlayer player) {
        var tag=EntityIdentity.data(player).getCompound(KEY);
        int cap=tag.getInt("capacity");
        var ids=new ArrayList<UUID>();
        for (Tag value:tag.getList("order",Tag.TAG_INT_ARRAY)) {
            if (value instanceof IntArrayTag array && array.getAsIntArray().length==4) ids.add(NbtUtils.loadUUID(array));
        }
        return new Layout(cap>=1&&cap<=12?cap:8,tag.getBoolean("custom"),ids);
    }
    private static void send(ServerPlayer player,Session session,int revision) {
        var sort=PortalWaypointStore.sortMode(player);
        boolean descending=PortalWaypointStore.sortDescending(player);
        var points=new ArrayList<>(sort.order(PortalWaypointStore.get(player),descending));
        UUID pin=PortalLedger.get(player.server).pin(player.getUUID());
        for (int i=1;pin!=null && i<points.size();i++) if(points.get(i).id().equals(pin)) {
            points.add(0,points.remove(i));break;
        }
        var favorites=new WaypointListPayload(session.hand,ServerConfig.maxWaypointsPerPlayer(),sort,descending,points);
        var settings=layout(player);
        if(settings.custom()){
            var liveIds=new HashSet<UUID>();
            for(var point:points)liveIds.add(point.id());
            settings=new Layout(settings.capacity(),true,settings.order().stream().filter(liveIds::remove).toList());
        }
        AddonNetwork.send(player,new Data(session.token,revision,settings,favorites,WeaponService.locked(session.gun)));
    }
    public static void save(ServerPlayer player, Save request) {
        Session s=active.get(player);
        if (s==null || s.token!=request.token() || !s.editor || !s.valid(player)) return;
        Layout next=request.layout();
        Set<UUID> available=new HashSet<>();
        for(var point:PortalWaypointStore.get(player)) available.add(point.id());
        if(next.capacity()>=1 && next.capacity()<=12 && next.order().stream().allMatch(available::remove)) {
            var tag=new CompoundTag();tag.putInt("capacity",next.capacity());tag.putBoolean("custom",next.custom());
            var ids=new ListTag();
            if(next.custom()) for(UUID id:next.order()) ids.add(NbtUtils.createUUID(id));
            tag.put("order",ids); EntityIdentity.data(player).put(KEY,tag);
            Diagnostics.debug("WHEEL_LAYOUT","owner",player.getUUID(),"count",ids.size(),"capacity",next.capacity());
        }
        send(player,s,request.revision());
    }
    public static void select(ServerPlayer player, Select request) {
        Session s=active.get(player);
        if (s==null || s.token!=request.token() || s.editor) return;
        active.remove(player);
        if(!s.valid(player) || WeaponService.locked(s.gun)){
            Diagnostics.debug("WHEEL_REJECTED","owner",player.getUUID(),"token",s.token,"locked",WeaponService.locked(s.gun));
            return;
        }
        if(emergencyRequests.containsKey(player)){
            player.displayClientMessage(Component.translatable("message.rick_technology_addon.wheel_emergency"),true);
            return;
        }
        for (var point:PortalWaypointStore.get(player)) {
            if(!point.id().equals(request.point())) continue;
            if(point.x()!=request.x() || point.y()!=request.y() || point.z()!=request.z()
                    || point.horizontal()!=request.horizontal() || !point.dimension().equals(request.dimension())) break;
            var layout=layout(player);
            if(layout.custom() && !layout.order().contains(point.id())) break;
            var target=new PortalGunData.Target(point.x(),point.y(),point.z(),point.dimension(),point.horizontal());
            // 传入服务器已核对的本人收藏，避免同址条目在抵达时串图。
            if (PortalTargetCommitted.select(player,s.hand,target,PlayerPortalTarget.distance(player),false,point.id())) {
                // The native notification reaches only the player whose HUD selection was committed.
                player.playNotifySound(AddonSounds.WHEEL_CONFIRM.get(), SoundSource.PLAYERS, 1.0F, 1.0F);
                player.displayClientMessage(Component.translatable("message.rick_technology_addon.wheel_selected",point.name()),true);
                Diagnostics.debug("WHEEL_COMMIT","owner",player.getUUID(),"point",point.id(),"hand",s.hand);
            }
            return;
        }
        player.displayClientMessage(Component.translatable("message.rick_technology_addon.wheel_stale"),true);
    }
    private WheelService() {}
}
