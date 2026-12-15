package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeKind;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeItem;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeMenu;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** The installed feed vial borrows the host gun's color. A loose part has its own cyan glass. */
public final class EnergyCoreRenderer {
    private static final ResourceLocation ATLAS=new ResourceLocation(RickTechnologyAddon.ID,"textures/item/energy_core.png");
    private static final RenderType BODY=RenderType.entityCutoutNoCull(ATLAS);
    private static final RenderType GLASS=RenderType.entityTranslucentCull(ATLAS);
    // Dashboard icons are detached display copies. Their host association expires with the screen cache.
    private static final java.util.Map<ItemStack,Integer> DASHBOARD_FEED=new java.util.WeakHashMap<>();
    private EnergyCoreRenderer(){}

    static void dashboardCopies(java.util.List<ItemStack> icons,ItemStack stack){
        if(!(stack.getItem() instanceof PortalGunItem gun))return;
        int feed=gun.tier()==PortalGunTier.EVIL_MORTY?EnergyCoreMesh.GOLD:EnergyCoreMesh.GREEN;
        for(var icon:icons)if(icon.getItem() instanceof UpgradeItem module && (module.kind==UpgradeKind.LETHAL || module.kind==UpgradeKind.DICE))
            DASHBOARD_FEED.put(icon,feed);
    }

    static int feedColor(Minecraft client,ItemStack stack){
        if(client.player!=null && client.player.containerMenu instanceof UpgradeMenu menu
                && menu.gun().getItem() instanceof PortalGunItem gun){
            // The same screen also draws the inventory and carried stack. Tint only the installed stack.
            for(int i=0;i<ModuleStore.SLOT_COUNT;i++)
                if(menu.getSlot(i).getItem()==stack)
                    return gun.tier()==PortalGunTier.EVIL_MORTY?EnergyCoreMesh.GOLD:EnergyCoreMesh.GREEN;
        }
        return DASHBOARD_FEED.getOrDefault(stack,EnergyCoreMesh.STANDALONE);
    }

    public static void render(ItemStack stack,PoseStack pose,MultiBufferSource buffers,int light){
        if(!(stack.getItem() instanceof UpgradeItem module) || module.kind!=UpgradeKind.LETHAL)return;
        var mc=Minecraft.getInstance();
        double seconds=mc.level==null?System.nanoTime()/1E9:(mc.level.getGameTime()+(double)mc.getFrameTime())/20;
        pose.pushPose();
        try{
            pose.scale(1f/16,1f/16,1f/16);
            EnergyCoreMesh.opaque(pose,buffers.getBuffer(BODY),light,feedColor(mc,stack),seconds);
            EnergyCoreMesh.glass(pose,buffers.getBuffer(GLASS),light);
        }finally{pose.popPose();}
    }
}
