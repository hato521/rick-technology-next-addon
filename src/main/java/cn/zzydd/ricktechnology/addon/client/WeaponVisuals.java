package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.weapon.WeaponProjectiles;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Linked to AddonNetwork.WeaponBeam / ClientTargetState / BeamVisualCache.
 * Server path endpoints render independently of owner entity tracking, including cross-world exits.
 * Every update replaces the complete path; portal gaps are never drawn as connecting lines.
 */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,value=Dist.CLIENT)
public final class WeaponVisuals {
    private static final BeamVisualCache BEAMS=new BeamVisualCache();
    private static boolean overflowReported;
    private WeaponVisuals(){}
    private static void syncWorld(){if(BEAMS.world(Minecraft.getInstance().level))overflowReported=false;}
    public static void receive(AddonNetwork.WeaponBeam packet){
        syncWorld();
        var level=Minecraft.getInstance().level;
        if(level==null)return;
        if(!BEAMS.receive(packet,level.dimension().location(),level.getGameTime())&&!overflowReported){
            overflowReported=true;Diagnostics.warn("WEAPON_BEAM_CACHE_FULL","capacity",256);
        }
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event){
        if(event.phase==TickEvent.Phase.END)syncWorld();
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_PARTICLES)return;
        syncWorld();
        var mc=Minecraft.getInstance();
        if(mc.level==null)return;
        var beams=BEAMS.frame(mc.level.getGameTime());if(beams.isEmpty())return;
        // MiningLaserRenderer consumes only the already filtered server segments. No local raycast
        // or owner lookup may reconnect a portal gap or change LaserPath's total 30-block budget.
        MiningLaserRenderer.render(event.getPoseStack(),event.getCamera().getPosition(),beams,
            mc.level.getGameTime(),event.getPartialTick(),mc.renderBuffers().bufferSource());
    }
    @Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
    public static final class Registration {
        @SubscribeEvent public static void renderers(EntityRenderersEvent.RegisterRenderers event){
            event.registerEntityRenderer(WeaponProjectiles.BULLET.get(),PortalBulletRenderer::new);
        }
    }
}
