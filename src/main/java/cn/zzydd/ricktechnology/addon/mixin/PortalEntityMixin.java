/** 【本体】只为单端保留紧急通行名单缓存与拒绝日志限流。配置与移除见 PortalHooks。 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.ricktechnology.addon.portal.*;
import org.spongepowered.asm.mixin.*;
import java.util.*;

@Mixin(targets="cn.zzydd.mcmod.rick_technology.portal.PortalEntity",remap=false)
public abstract class PortalEntityMixin implements PortalAccess {
    @Unique private boolean rtaddon$policyLoaded;
    @Unique private Set<UUID> rtaddon$policy;
    @Unique private long rtaddon$nextDenialLog;
    public void rtaddon$resetPolicy() {
        rtaddon$policyLoaded=false;
        rtaddon$policy=null;
    }
    public boolean rtaddon$logDenial(long tick) {
        if(tick<rtaddon$nextDenialLog)return false;
        rtaddon$nextDenialLog=tick+20;return true;
    }
    public Set<UUID> rtaddon$allowed() {
        if(!rtaddon$policyLoaded){rtaddon$policy=PortalHooks.restoreAllowed((PortalEntity)(Object)this);rtaddon$policyLoaded=true;}
        return rtaddon$policy;
    }
}
