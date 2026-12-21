/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code RickTechnologyAddon.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code server/FailureFeedback.java}、{@code wheel/WheelService.java}、{@code client/wheel/WheelInput.java}, {@code client/OwnerSounds.java}、{@code RickTechnologyAddon.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.sound;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.citadel.resident.ResidentVoiceCue;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

public final class AddonSounds {
    private static final DeferredRegister<SoundEvent> SOUNDS=
        DeferredRegister.create(ForgeRegistries.SOUND_EVENTS,RickTechnologyAddon.ID);
    public static final RegistryObject<SoundEvent> PORTAL_FAILURE=SOUNDS.register("portal_failure",
        ()->SoundEvent.createVariableRangeEvent(new ResourceLocation(RickTechnologyAddon.ID,"portal_failure")));
    public static final RegistryObject<SoundEvent> WHEEL_CONFIRM = SOUNDS.register("wheel_confirm",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(RickTechnologyAddon.ID, "wheel_confirm")));
    public static final RegistryObject<SoundEvent> WHEEL_CANCEL = SOUNDS.register("wheel_cancel",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(RickTechnologyAddon.ID, "wheel_cancel")));
    // OwnerCue selects the event. In particular, the warning resource contains only one beep.
    public static final RegistryObject<SoundEvent> PHASE_READY = device("phase_ready");
    public static final RegistryObject<SoundEvent> PHASE_REFLEX = device("phase_reflex");
    public static final RegistryObject<SoundEvent> HEAT_WARNING = device("heat_warning");
    private static RegistryObject<SoundEvent> device(String key) {
        return SOUNDS.register(key, () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(RickTechnologyAddon.ID,key)));
    }
    private static final java.util.Set<String> WEAPON_SOUNDS=java.util.Set.of(
        "single_fire_1p","single_fire_3p","single_fire_far","single_fire_veryfar",
        "blast_fire_1p","blast_fire_3p","blast_fire_far","blast_fire_veryfar",
        "grenade_explosion_close","grenade_explosion_far","grenade_explosion_veryfar");
    static{for(String name:WEAPON_SOUNDS)SOUNDS.register(name,
        ()->SoundEvent.createVariableRangeEvent(new ResourceLocation(RickTechnologyAddon.ID,name)));}

    private static final EnumMap<ResidentVoiceCue, List<RegistryObject<SoundEvent>>> RESIDENT_VOICES =
        new EnumMap<>(ResidentVoiceCue.class);
    static {
        for (ResidentVoiceCue cue : ResidentVoiceCue.values()) {
            var variants = new ArrayList<RegistryObject<SoundEvent>>(cue.variants());
            for (int i = 0; i < cue.variants(); i++) {
                String key = cue.soundKey(i);
                variants.add(SOUNDS.register(key, () -> SoundEvent.createFixedRangeEvent(
                    new ResourceLocation(RickTechnologyAddon.ID, key), ResidentVoiceCue.RANGE)));
            }
            RESIDENT_VOICES.put(cue, List.copyOf(variants));
        }
    }

    public static SoundEvent residentVoice(ResidentVoiceCue cue, int variant) {
        return RESIDENT_VOICES.get(cue).get(variant).get();
    }
    /** ClientWeaponFeedback uses only these bundled, registered resources. */
    public static ResourceLocation weaponLocation(String name){
        if(!WEAPON_SOUNDS.contains(name))throw new IllegalArgumentException("Unknown weapon sound: "+name);
        return new ResourceLocation(RickTechnologyAddon.ID,name);
    }
    private AddonSounds(){}
    public static void register(IEventBus bus){SOUNDS.register(bus);}
}
