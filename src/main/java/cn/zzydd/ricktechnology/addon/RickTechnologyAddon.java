/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code network/AddonNetwork.java}、{@code sound/AddonSounds.java}
 * {@code emergency/AftermathEffects.java}、{@code Diagnostics.java}、{@code compat/MaidCompatibility.java}
 * {@code upgrade/ModuleStore.java}、{@code compat/PingWheelCompatibility.java}
 * {@code upgrade/UpgradeRegistry.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code config/AddonConfig.java}、{@code network/AddonNetwork.java}、{@code sound/AddonSounds.java}
 * {@code emergency/AftermathEffects.java}、{@code interaction/BindingInteractions.java}
 * {@code client/ClientEvents.java}、{@code client/ClientVoidState.java}
 * {@code client/EmergencyControls.java}、{@code emergency/EmergencyEvents.java}
 * {@code server/FailureFeedback.java}、{@code upgrade/OverloadAnvil.java}
 * {@code upgrade/OverloadEnchantment.java}、{@code server/ServerEvents.java}
 * {@code upgrade/UpgradeEvents.java}、{@code upgrade/UpgradeKind.java}、{@code upgrade/UpgradeRegistry.java}
 * {@code phase/VoidEvents.java}、{@code client/VoidOverlay.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */

package cn.zzydd.ricktechnology.addon;

import cn.zzydd.ricktechnology.addon.compat.MaidCompatibility;
import cn.zzydd.ricktechnology.addon.compat.PingWheelCompatibility;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(RickTechnologyAddon.ID)
public final class RickTechnologyAddon {
    public static final String ID = "rick_technology_addon";
    public static final String VERSION = "1.5.4beta15";
    public RickTechnologyAddon() {
        Diagnostics.initialize();
        AddonConfig.initialize(FMLPaths.CONFIGDIR.get().resolve("rick_technology_addon/common.toml"));
        cn.zzydd.ricktechnology.addon.upgrade.UpgradeRegistry.register(FMLJavaModLoadingContext.get().getModEventBus());
        cn.zzydd.ricktechnology.addon.emergency.AftermathEffects.register(FMLJavaModLoadingContext.get().getModEventBus());
        cn.zzydd.ricktechnology.addon.sound.AddonSounds.register(FMLJavaModLoadingContext.get().getModEventBus());
        cn.zzydd.ricktechnology.addon.weapon.WeaponProjectiles.register(FMLJavaModLoadingContext.get().getModEventBus());
        cn.zzydd.ricktechnology.addon.holiday.decoy.DecoyService.register(FMLJavaModLoadingContext.get().getModEventBus());
        cn.zzydd.ricktechnology.addon.weapon.GrenadeParticles.register(FMLJavaModLoadingContext.get().getModEventBus());
        cn.zzydd.ricktechnology.addon.parallel.structure.ParallelStructures.register(FMLJavaModLoadingContext.get().getModEventBus());
        cn.zzydd.ricktechnology.addon.citadel.CitadelEvents.registerResidents(FMLJavaModLoadingContext.get().getModEventBus());
        cn.zzydd.ricktechnology.addon.prime.PrimeInvitation.register(FMLJavaModLoadingContext.get().getModEventBus());
        cn.zzydd.ricktechnology.addon.upgrade.ModuleOverload.registerBilling();
        cn.zzydd.ricktechnology.addon.upgrade.FullBottleRecipe.SERIALIZERS.register(FMLJavaModLoadingContext.get().getModEventBus());
        cn.zzydd.ricktechnology.addon.research.ResearchItems.register(FMLJavaModLoadingContext.get().getModEventBus());
        AddonNetwork.initialize();
        cn.zzydd.ricktechnology.addon.network.UniverseNetwork.initialize();
        FMLJavaModLoadingContext.get().getModEventBus().addListener(this::setup);
    }
    public static void describeEnvironmentAndHooks() {
        if (!Diagnostics.isDetailed()) return;
        Diagnostics.info("BOOT", "name", "Rick Technology Addon", "version", VERSION,
            "authors", "ハト / OpenAI Codex", "protocol", AddonNetwork.PROTOCOL,
            "universeProtocol", cn.zzydd.ricktechnology.addon.network.UniverseNetwork.PROTOCOL,
            "java", System.getProperty("java.version"), "forge", installedVersion("forge"),
            "base", installedVersion("rick_technology"), "maid", installedVersion("touhou_little_maid"),"btc",installedVersion("rick_technology_btc"),
            "pingwheel",installedVersion("pingwheel"),"debug", Diagnostics.isDetailed());
        // These declare intended integration points. Runtime action events confirm actual use.
        Diagnostics.info("HOOK_DECLARED","feature","gun_upgrade","target","UpgradePortalGunRecipe.matches/assemble",
            "effect","protect_installed_modules_before_yellow_gun_crafting");
        Diagnostics.info("HOOK_DECLARED","feature","interdimensional_anchor","target","UniverseTravel.capable/open/asyncTarget",
            "effect","universal_module_or_parallel_residence_gun_tier_controls_discovery_and_revisit_no_legacy_migration");
        Diagnostics.info("HOOK_DECLARED","feature","interdimensional_research",
            "target","PortalLifecycle.Traversed,LivingEntity.getDamageAfterMagicAbsorb,VoidPhase,HeatLedger,SmithResidence",
            "effect","owner_exit_motion_or_buffer,phase_capacitor,emergency_heat,lab_learning");
        Diagnostics.info("HOOK_DECLARED","feature","citadel_customs",
            "target","CitadelResident.born,ExpeditionService,ExpeditionRecord,InventorySnapshot,CustomsPackets",
            "effect","city_trade,private_manifest,one_declaration_per_trip,spend_one_carried_seal_on_real_loss");
        Diagnostics.info("HOOK_DECLARED","feature","parallel_themes","target","ParallelChunkRules.initialize_before_FULL_publication",
            "effect","once_only_local_planning_derelict_overgrowth_war_sites","warRegionBlocks",64,"warSitePercent",4);
        Diagnostics.info("HOOK_DECLARED","feature","parallel_resource_policy","target","ParallelLootPolicy/OrePolicy/ParallelRuinLootProfile",
            "effect","container_provenance_and_ore_origin_separate_from_structure_rewards_return_decay_unchanged",
            "natural",cn.zzydd.ricktechnology.addon.parallel.ParallelLootPolicy.forContainer(AddonConfig.universe(),false),
            "player",cn.zzydd.ricktechnology.addon.parallel.ParallelLootPolicy.forContainer(AddonConfig.universe(),true));
        Diagnostics.info("HOOK_DECLARED","feature","parallel_container_reward","target","ParallelChunkRules.containerReward",
            "effect","existing_single_chance_then_equal_green_gun_anti_crush_green_fluid",
            "chance",AddonConfig.universe().greenGunChance(),"scope","existing_ruin_and_ordinary_container_paths");
        Diagnostics.info("HOOK_DECLARED","feature","parallel_gc_grace","target","UniverseRuntime.tick/details",
            "effect","count_only_ticks_with_online_players_empty_server_pauses_without_reset",
            "graceMinutes",AddonConfig.universe().gcGraceMinutes());
        Diagnostics.info("HOOK_DECLARED","feature","void_phase","target","Entity.collide/Entity.moveRelative/Player.travel/LivingEntity.hurt/checkTotemDeathProtection",
            "effect","load_speed_owner_sync_shared_ten_thousandths_runtime_fuel_native_totem_first_generic_kill_bypasses_native_hostility","rates",AddonConfig.settings().voidPhase());
        Diagnostics.info("HOOK_DECLARED","feature","lethal_module","target","server_weapon_tick/native_projectile_transit/PortalLifecycle.Closing.offerSeverance/RickTechnologyApi.registerTransmissionVeto",
            "effect","server_cadence_no_energy_shared_fractional_fuel","options",AddonConfig.weapons());
        Diagnostics.info("HOOK_DECLARED","feature","weapon_presentation","target","ItemInHandRenderer/Entity.moveRelative/server_accepted_shot",
            "effect","rhino_pose_transition_shared_muzzle_ground_fire30_additive_void_slowness","gunSoundRange",16,"protocol",AddonNetwork.PROTOCOL);
        Diagnostics.info("HOOK_DECLARED","feature","bind_entity","target","Forge.EntityInteract/EntityInteractSpecific",
            "effect","consume_sneak_use_without_opening_panel");
        Diagnostics.info("HOOK_DECLARED","feature","bound_arrival","target","PortalLifecycle.Ready.protectInitialOverlap",
            "effect","only_selected_entity_at_actual_exit_until_departure");
        Diagnostics.info("HOOK_DECLARED","feature","target_list_ui","target","ScreenEvent.Init.Post/PortalGunScreen.captureDraft",
            "effect","insert_native_button_and_preserve_draft");
        Diagnostics.info("HOOK_DECLARED","feature","one_shot_target","target","PortalFire.Intent/Route,PortalLifecycle.Requested",
            "effect","winning_offer_owns_point_face_binding_and_pin","gunTargetNBTWritten",false);
        Diagnostics.info("HOOK_DECLARED","feature","new_choice_wins","target","PortalTargetCommitted,PortalFire.supersede",
            "effect","server_choice_order_invalidates_old_requests_including_same_address");
        Diagnostics.info("HOOK_DECLARED","feature","async_intent_check","target","PortalFire.Revalidate",
            "effect","reject_superseded_intent_keep_original_resource_checks");
        Diagnostics.info("HOOK_DECLARED","feature","portal_endpoints","target","PortalEndpoint.Configured/Removing,PortalLifecycle.Ready",
            "effect","single_endpoint_snapshot_and_trap_invalidation_ready_after_both_join_and_pay");
        Diagnostics.info("HOOK_DECLARED","feature","maid_identity","target","optional_MaidAndItemTransformEvent",
            "effect","retain_binding_across_store_and_restore_when_API_available");
        Diagnostics.info("HOOK_DECLARED","feature","unused_portal_refund","target","PortalLifecycle.Charged/Traversed/Closed",
            "effect","record_actual_cost_cancel_refund_on_successful_traversal_settle_once_per_pair");
        Diagnostics.info("HOOK_DECLARED","feature","bounded_height_search","target","PortalPairService.createPair/async_completePendingPair",
            "effect","after_native_target_tickets_before_target_spawn_Y_or_same_cell_shaft_keep_native_checks","enabled",AddonConfig.settings().ySearchEnabled());
        Diagnostics.info("HOOK_DECLARED","feature","emergency_portal","target","waypoint_pin/native_fire/native_BLOCKED_collision",
            "effect","equip_one_gun_fire_pinned_target_filter_entities_both_directions");
        Diagnostics.info("HOOK_DECLARED","feature","emergency_preload_modes","target","native_region_tickets",
            "effect","one_point_per_owner_release_original_mode_then_apply_current","default","WEAK");
        Diagnostics.info("HOOK_DECLARED","feature","emergency_opening_animation",
            "target","PortalEndpoint.Configured/PortalEntity.openingOverride",
            "effect","shorter_emergency_instance_only_native_entity_data_sync","defaultTicks",5,
            "baseConfigWritten",false,"nativeExitChecksUnchanged",true);
        Diagnostics.info("HOOK_DECLARED","feature","emergency_early_entry",
            "target","PortalLifecycle.Ready",
            "effect","working_phase_after_real_pair_registration_one_native_exit_refresh_independent_visuals",
            "fakeReadiness",false,"normalPortalsUnchanged",true);
        Diagnostics.info("HOOK_DECLARED","feature","emergency_fall_rescue",
            "target","key_snapshot/native_source_placement","effect","bounded_height_speed_distance_and_collision_clearance",
            "defaultMinHeight",15,"maxReads",1024,"continuousFlightTracking",false,"chunkRequested",false);
        Diagnostics.info("HOOK_DECLARED","feature","ping_cover_surfaces",
            "target","PingPlacement.surfaces/standingSurface",
            "effect","selection_outline_for_contact_real_collision_for_footing_thin_cover_support",
            "powderSnowUnchanged",true,"maxReads",512);
        Diagnostics.info("HOOK_DECLARED","feature","btc_cooldown_reason","target","optional_BtcNetworking.handleEmergencyReturn/ItemCooldowns",
            "effect","observe_only_keep_native_duration_and_enforcement");
        Diagnostics.info("HOOK_DECLARED","feature","performance_diagnostics","target","Forge_server_tick_events/addon_boundaries",
            "effect","debug_only_200_ticks_or_10_seconds_aggregate","skippedTicks","not_measured");
        Diagnostics.info("HOOK_DECLARED","feature","ping_teleport","target","optional_PingWheel_C2S_channel/PortalFire.Intent",
            "effect","capture_latest_coordinates_only_geometry_after_native_preparation","maxSeconds",900,"worldReadsOnPing",0,"chunkPreload",false);
        Diagnostics.info("HOOK_DECLARED","feature","portal_failure_feedback","target","PortalFire.Result,FailureFeedback",
            "effect","one_terminal_outcome_without_preparation_replay","windowTicks",cn.zzydd.ricktechnology.addon.core.FailureWindow.TICKS);
        Diagnostics.info("HOOK_DECLARED","feature","ping_gun_gate","target","authenticated_marker_on_server_thread",
            "effect","skip_preview_without_supported_gun_in_vanilla_inventory_or_offhand","maxSlots",37);
        Diagnostics.info("HOOK_DECLARED","feature","ping_block_blacklist","target","marker_destination_before_native_pair_creation",
            "effect","veto_forbidden_mark_or_standing_space_keep_native_traversal","lavaLocked",true,
            "airAlwaysAllowed","minecraft:air minecraft:cave_air","voidAirRule","player_config_only");
        Diagnostics.info("HOOK_DECLARED","feature","ping_safe_footing","target","marked_block_standing_space_and_actual_seams",
            "effect","prefer_standable_marked_block_ignore_unrelated_surrounding_hazards","maxContacts",8,"maxCandidates",17,"maxReads",512);
        Diagnostics.info("HOOK_DECLARED","feature","ping_terminal_orientation","target","native_terminal_placement/after_native_preparation",
            "effect","flat_and_air_keep_firing_gun_mode_wall_vertical","historyUsesActualMode",true,"traversalUnchanged",true);
        Diagnostics.info("HOOK_DECLARED","feature","ping_failure_feedback","target","PortalFire.Result,SelectionService.suppressNativeFailure",
            "effect","addon_veto_only_red_actionbar_keep_native_failures","nativeCallbackPreserved",true);
        Diagnostics.info("HOOK_DECLARED","feature","gun_upgrade_inventory","target","header_widget/native_container_network",
            "effect","per_gun_NBT_removable_unique_types_no_shared_inventory","slots",cn.zzydd.ricktechnology.addon.upgrade.ModuleStore.SLOT_COUNT);
        Diagnostics.info("HOOK_DECLARED","feature","module_reagent","target","ItemStack.inventoryTick_RETURN/native_transfer/save/native_success_charge",
            "effect","predrawn_time_and_amount_deadline_queue_paused_in_storage_low_power_one_plus_configured_extra_no_refund",
            "fuelExtraUses",cn.zzydd.ricktechnology.addon.config.AddonConfig.settings().modules().fuelExtraUses(),
            "fuelTotalCost",cn.zzydd.ricktechnology.addon.config.AddonConfig.settings().modules().fuelCost(),
            "inventoryGate","exact_native_main_or_offhand_object","tickAdapter","Forge_IForgeItem_delegate","globalEnergyOverride",false,"liveTimerNBTWrites",false,"savePolicy","snapshot_copy_only","refillToast","switch_and_positive_or_moreDebugInfo_zero");
        Diagnostics.info("HOOK_DECLARED","feature","module_overload","target","scheduled_refill/native_success_charge/native_gun_menu",
            "baseCapacity",AddonConfig.settings().modules().overloadCapacity(),
            "capacityPerLevel",AddonConfig.settings().modules().overloadCapacityPerLevel(),
            "effect","matching_enchanted_module_base_first_refill_extra_first_debit_clear_on_removal",
            "refundOverload",AddonConfig.settings().moduleOverloadRefund(),"globalCapacityWritten",false);
        Diagnostics.info("HOOK_DECLARED","feature","module_overload_enchantment","target","Forge.AnvilUpdateEvent/treasure_chest_loot",
            "anvilLevels",7,"maxLevel",5,"fishing",false,"menuTransport","native_SplitIntData");
        Diagnostics.info("HOOK_DECLARED","feature","addon_notices","target","native_actionbar_single_slot",
            "effect","new_replaces_old_refill_green_failures_red","yFallbackRequiresMoreDebugInfo",true,"ySuccessNotice",false);
        Diagnostics.info("HOOK_DECLARED","feature","module_anti_crush","target","PortalLifecycle.Closing.protectPeeks/protectFromSeverance",
            "effect","OFF_only_for_upgraded_gun_portals","globalConfigWritten",false);
        Diagnostics.info("HOOK_DECLARED","feature","module_ancient_city_loot","target","Forge_global_loot_modifier",
            "effect","one_optional_addition_only_vanilla_ancient_city_chest_table","defaultPercent",1);
    }
    private void setup(FMLCommonSetupEvent event) { event.enqueueWork(()->{
            AddonConfig.reportStartup();
            MaidCompatibility.register();PingWheelCompatibility.register();
            cn.zzydd.ricktechnology.addon.compat.BtcEmergencyBridge.register();
            cn.zzydd.ricktechnology.addon.server.AddonGunDisplay.registerSettings();
            cn.zzydd.ricktechnology.addon.upgrade.PanelExtension.register();
            cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi.registerTransmissionVeto(
                new net.minecraft.resources.ResourceLocation(ID, "portal_weapon"),
                cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService::trap);
            cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi.registerDimensionSource(
                new net.minecraft.resources.ResourceLocation(ID, "parallel"),
                cn.zzydd.ricktechnology.addon.parallel.UniverseTravel::isParallel, false,
                (server, dimension) -> false,
                (server, dimension) -> cn.zzydd.ricktechnology.addon.parallel.UniverseRuntime.get(server)
                    .prepare(dimension).thenApply(level -> level != null));}); }
    private static String installedVersion(String id) {
        return ModList.get().getModContainerById(id)
            .map(container -> container.getModInfo().getVersion().toString()).orElse("absent");
    }
}
