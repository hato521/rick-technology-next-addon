package cn.zzydd.ricktechnology.addon.research;

import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradePortals;
import cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Both exit techniques share one player deadline across all guns and dimensions.
 * Only the lock survives logout/death. No potion, inventory scan or per-tick NBT write. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID)
public final class TransitBonus {
    private static final String READY="rick_technology_addon:transit_ready";
    private static final int MOMENTUM_TICKS=80, BUFFER_TICKS=60, INTERVAL=100;
    private static final AttributeModifier SPEED=new AttributeModifier(
            UUID.fromString("071e904b-8386-4d53-8ac3-646f801d011c"),"RT exit momentum",.35,
            AttributeModifier.Operation.MULTIPLY_TOTAL);
    private static final AttributeModifier RESISTANCE=new AttributeModifier(
            UUID.fromString("9951b123-0906-409f-9c99-eb7ef1240cd3"),"RT exit buffer",.60,
            AttributeModifier.Operation.ADDITION);
    private record Window(long until,AttributeInstance attribute,AttributeModifier modifier){
        void remove(){attribute.removeModifier(modifier.getId());}
    }
    private static final Map<ServerPlayer,Window> ACTIVE=new IdentityHashMap<>();
    private TransitBonus(){}
    private static long now(ServerPlayer p){return p.server.overworld().getGameTime();}

    /** NativePortalEvents calls this only after successful movement, from either side of a pair.
     * Use the actual door's identity, never a gun the traveller might have switched to. */
    public static void traversed(ServerPlayer p,PortalEntity source,PortalEntity target){
        if(target==null||p.level()!=target.level()||!p.isAlive()||p.isSpectator()
                ||!p.getUUID().equals(source.ownerId())||source.style()==PortalStyle.BLUE)return;
        var meta=PortalHooks.data(source);
        if(!meta.hasUUID(UpgradePortals.GUN)||meta.getBoolean("emergency")||meta.getBoolean(PortalWeaponService.TRAP))return;
        int choice=Research.motion(p);
        if(choice!=1&&choice!=2)return;
        long time=now(p);
        var tag=EntityIdentity.data(p);
        if(tag.getLong(READY)>time||busy(p))return;
        var attribute=p.getAttribute(choice==1?Attributes.MOVEMENT_SPEED:Attributes.KNOCKBACK_RESISTANCE);
        var modifier=choice==1?SPEED:RESISTANCE;
        if(attribute==null||attribute.getModifier(modifier.getId())!=null)return;
        attribute.addTransientModifier(modifier);
        long until=time+(choice==1?MOMENTUM_TICKS:BUFFER_TICKS);
        ACTIVE.put(p,new Window(until,attribute,modifier));
        tag.putLong(READY,time+INTERVAL);
        Diagnostics.debug("RESEARCH_TRANSIT","owner",p.getUUID(),"pair",source.pairId(),"choice",choice,
                "until",until,"ready",time+INTERVAL);
    }

    private static Window current(ServerPlayer p){
        var window=ACTIVE.get(p);
        if(window!=null&&(window.until()<=now(p)||!p.isAlive()||p.isRemoved()||p.isSpectator())){
            end(p);return null;
        }
        return window;
    }
    public static boolean busy(ServerPlayer p){return current(p)!=null;}
    /** Used only by TransitResistanceMixin at the native resistance check.
     * A higher or longer lived resistance effect stays owned by vanilla. */
    public static boolean buffered(ServerPlayer p){
        var window=current(p);
        return window!=null && window.modifier()==RESISTANCE;
    }
    private static void end(ServerPlayer p){
        var prior=ACTIVE.remove(p);
        if(prior!=null)prior.remove();
    }
    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent e){
        if(e.phase==TickEvent.Phase.START&&!ACTIVE.isEmpty()&&e.player instanceof ServerPlayer p)current(p);
    }
    // VoidEvents cancels protected hits at HIGHEST. Reduce only remaining fall damage,
    // before armor/absorption and the later LivingDamageEvent phase-reflex check.
    @SubscribeEvent(priority=EventPriority.HIGH)
    public static void hurt(LivingHurtEvent e){
        if(!(e.getEntity() instanceof ServerPlayer p)||!e.getSource().is(DamageTypeTags.IS_FALL)
                ||e.getAmount()<=0)return;
        // This terrain modifier stacks multiplicatively with the later vanilla resistance stage.
        if(buffered(p))e.setAmount(e.getAmount()*.30f);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){
        if(e.getEntity() instanceof ServerPlayer p)end(p);
    }
    @SubscribeEvent public static void clone(PlayerEvent.Clone e){
        if(e.getOriginal() instanceof ServerPlayer original && e.getEntity() instanceof ServerPlayer player){
            end(original);
            long ready=EntityIdentity.data(original).getLong(READY);
            if(ready>now(player))EntityIdentity.data(player).putLong(READY,ready);
        }
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent e){
        ACTIVE.values().forEach(Window::remove);
        ACTIVE.clear();
    }
}
