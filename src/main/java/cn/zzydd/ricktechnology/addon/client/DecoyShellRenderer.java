package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.holiday.decoy.DecoyShell;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

/** Shares PortalBulletRenderer's M79 assets and transform only. No weapon fire or hit effects. */
public final class DecoyShellRenderer extends EntityRenderer<DecoyShell> {
    private static final ResourceLocation TEXTURE = new ResourceLocation(RickTechnologyAddon.ID, "textures/projectile/m79.png");
    private final ProjectileMesh shell;

    public DecoyShellRenderer(EntityRendererProvider.Context context) {
        super(context);
        shell = ProjectileMesh.load(Minecraft.getInstance().getResourceManager(),
                new ResourceLocation(RickTechnologyAddon.ID, "models/projectile/m79.json"));
    }

    @Override public ResourceLocation getTextureLocation(DecoyShell entity) { return TEXTURE; }

    @Override public void render(DecoyShell entity, float yaw, float partial, PoseStack poses,
                                 MultiBufferSource buffers, int light) {
        poses.pushPose();
        try {
            PortalBulletRenderer.grenadePose(poses, entity.getDeltaMovement(), entity.getBbHeight());
            shell.render(poses, buffers.getBuffer(RenderType.entityCutout(TEXTURE)), light, entity.yellow());
        } finally {
            poses.popPose();
        }
    }
}
