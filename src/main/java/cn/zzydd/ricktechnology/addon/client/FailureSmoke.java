package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.api.GunClientModels;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** FailureFeedback -> AddonNetwork.PortalFailure -> ClientTargetState -> this bounded plume and sound.
 * CoreItemRenderMixin calls renderHeld at the final native OBJ matrix for normal and active guns.
 * sounds.json selects the full-length mono clip; FailureSoundBank makes self playback listener-relative
 * and unattenuated while observers retain the static origin and real 16-block spatial attenuation.
 * This presentation does not infer a failure, change the weapon, or add client gameplay authority.
 */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,value=Dist.CLIENT)
public final class FailureSmoke {
    private static final FailureSmokeCache CACHE=new FailureSmokeCache();
    private static final FailureSoundBank<SoundInstance> SOUNDS=new FailureSoundBank<>(
        sound->Minecraft.getInstance().getSoundManager().stop(sound),
        sound->Minecraft.getInstance().getSoundManager().play(sound));
    private static final RenderType[] TYPES=new RenderType[12];
    private static boolean overflowReported;
    static{
        // Twelve vanilla campfire cloud frames are already present in the 1.20.1 client.
        // Native emissive translucency retains directional diffuse shading and depth testing, without a lightmap pass.
        for(int i=0;i<TYPES.length;i++)TYPES[i]=RenderType.entityTranslucentEmissive(new ResourceLocation(
            "minecraft","textures/particle/big_smoke_"+i+".png"));
    }
    private FailureSmoke(){}
    private static void sync(){
        if(CACHE.world(Minecraft.getInstance().level)){SOUNDS.clear();overflowReported=false;}
    }
    public static void receive(AddonNetwork.PortalFailure failure){
        sync();var mc=Minecraft.getInstance();
        if(mc.level==null||!mc.level.dimension().location().equals(failure.dimension()))return;
        boolean accepted=CACHE.add(failure.owner(),failure.gun(),failure.hand(),failure.yellow(),mc.level.getGameTime());
        if(!accepted&&CACHE.size()>=FailureSmokeCache.CAPACITY&&!overflowReported){
            overflowReported=true;Diagnostics.warn("PORTAL_FAILURE_SMOKE_CACHE_FULL","capacity",FailureSmokeCache.CAPACITY);
        }
        if(accepted){
            var sound=FailureSoundBank.sound(failure.owner(),mc.player==null?null:mc.player.getUUID(),
                failure.point(),mc.level.random);
            SOUNDS.replace(failure.owner(),sound,mc.level.getGameTime());
            Diagnostics.debug("PORTAL_FAILURE_SMOKE","owner",failure.owner(),"gun",failure.gun(),"hand",failure.hand());
        }
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event){
        if(event.phase!=TickEvent.Phase.END)return;
        sync();var mc=Minecraft.getInstance();var level=mc.level;
        if(level!=null){CACHE.tick(level.getGameTime());SOUNDS.removeFinished(level.getGameTime(),mc.getSoundManager()::isActive);}
    }
    /** Here pose already includes native item transforms and the -.5 model-origin translation. */
    public static void renderHeld(ItemStack stack,ItemDisplayContext context,PoseStack pose,MultiBufferSource buffers){
        sync();var mc=Minecraft.getInstance();
        if(mc.level==null||mc.player==null||!heldContext(context)||!stack.hasTag()||!stack.getTag().hasUUID(RefundService.GUN_ID))return;
        if(!(stack.getItem() instanceof PortalGunItem gun)
                ||(gun.tier()!=PortalGunTier.RICK&&gun.tier()!=PortalGunTier.EVIL_MORTY))return;
        var burst=CACHE.get(stack.getTag().getUUID(RefundService.GUN_ID),mc.level.getGameTime());
        if(burst==null||(gun.tier()==PortalGunTier.EVIL_MORTY)!=burst.yellow())return;
        var owner=mc.level.getPlayerByUUID(burst.owner());if(owner==null)return;
        ItemStack held=owner.getItemInHand(burst.hand()==0?InteractionHand.MAIN_HAND:InteractionHand.OFF_HAND);
        if(!held.hasTag()||!held.getTag().hasUUID(RefundService.GUN_ID)
                ||!held.getTag().getUUID(RefundService.GUN_ID).equals(burst.gun()))return;
        boolean firstPerson=context==ItemDisplayContext.FIRST_PERSON_LEFT_HAND||context==ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
            ||context==ItemDisplayContext.NONE;
        if(firstPerson){
            if(owner!=mc.player||mc.getCameraEntity()!=mc.player||!mc.options.getCameraType().isFirstPerson())return;
        }else if(held!=stack)return; // Other displayed/copied items never borrow somebody else's plume.
        double elapsed=mc.level.getGameTime()-burst.started()+mc.getFrameTime();
        // The model's nozzle follows recoil, while released smoke rises along world up, not gun aim.
        Vector3f up=new Quaternionf(mc.gameRenderer.getMainCamera().rotation()).conjugate().transform(new Vector3f(0,1,0));
        var muzzle=GunClientModels.resolve(stack).mounts().muzzle();
        FailureSmokeGeometry.render(pose.last().pose(),up,muzzle,burst.yellow(),elapsed,frame->buffers.getBuffer(TYPES[frame]));
    }
    private static boolean heldContext(ItemDisplayContext context){
        return context==ItemDisplayContext.FIRST_PERSON_LEFT_HAND||context==ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
            ||context==ItemDisplayContext.THIRD_PERSON_LEFT_HAND||context==ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
            ||context==ItemDisplayContext.NONE;
    }
}
