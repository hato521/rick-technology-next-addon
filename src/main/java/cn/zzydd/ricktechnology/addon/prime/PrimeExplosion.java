package cn.zzydd.ricktechnology.addon.prime;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.MinecartTNT;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** PrimeRetaliation marks only its own vanilla TNT. PrimeTntBlockMixin suppresses its chain-priming callback. */
@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID)
public final class PrimeExplosion {
    private PrimeExplosion() {}

    private static boolean marked(Entity source) {
        return source instanceof PrimedTnt && EntityIdentity.data(source).getBoolean(PrimeRetaliation.TNT_MARK);
    }

    public static boolean fromInvitation(Explosion explosion) {
        return marked(explosion.getDirectSourceEntity());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void detonate(ExplosionEvent.Detonate event) {
        if (!fromInvitation(event.getExplosion())) return;
        event.getAffectedEntities().removeIf(e -> e instanceof EndCrystal || e instanceof MinecartTNT);
        if (AddonConfig.settings().primeTntDamagesTerrain()) {
            event.getAffectedBlocks().removeIf(pos -> {
                var state = event.getLevel().getBlockState(pos);
                return state.is(Blocks.CHEST) || state.is(Blocks.BARREL);
            });
        } else {
            event.getAffectedBlocks().clear();
        }
    }

    // Forge posts this after armor, resistance and absorption. Never increase a smaller hit or restore health.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void playerDamage(LivingDamageEvent event) {
        if (event.getEntity() instanceof Player player && marked(event.getSource().getDirectEntity())) {
            event.setAmount(Math.min(event.getAmount(), Math.max(0, player.getHealth() - 1.0F)));
        }
    }
}
