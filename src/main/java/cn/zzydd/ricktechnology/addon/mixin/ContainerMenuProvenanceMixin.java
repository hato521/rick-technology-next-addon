package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.ContainerProvenance;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value=AbstractContainerMenu.class,remap=false)
public abstract class ContainerMenuProvenanceMixin {
    @WrapMethod(method="m_150399_",remap=false)
    private void rtaddon$observeDeposits(int slot,int button,ClickType type,Player player,Operation<Void> original){
        if(player instanceof ServerPlayer carrier) {
            // Linked: CarriedContainers checkpoints nested gun timers before a real menu transfer.
            cn.zzydd.ricktechnology.addon.upgrade.CarriedContainers.beforeMenu(carrier);
            ContainerProvenance.observeMenu((AbstractContainerMenu)(Object)this,()->original.call(slot,button,type,player));
        }
        else original.call(slot,button,type,player);
    }
}
