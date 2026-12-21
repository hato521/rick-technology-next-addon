package cn.zzydd.ricktechnology.addon.parallel;

import java.nio.file.Files;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.fml.common.Mod;

/** Entry point for a separate test JAR; never packaged in the production addon. */
@Mod("parallel_world_probe")
public final class ParallelProbeMod {
    public ParallelProbeMod() {
        ModCompatibilityFixtures.register(net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus());
        MinecraftForge.EVENT_BUS.addListener(this::started);
    }

    private void started(ServerStartedEvent event) {
        var server = event.getServer();
        if (Boolean.getBoolean("parallel.trace")) cn.zzydd.mcmod.rick_technology.Diagnostics.setDebug(true);
        String probe = System.getProperty("parallel.probe", "pipeline");
        CompletableFuture<?> result;
        try { result = run(server, probe); }
        catch (Exception failure) { result = CompletableFuture.failedFuture(failure); }
        result.whenCompleteAsync((ignored, failure) -> {
            if (failure != null) {
                failure.printStackTrace();
                System.out.println("PARALLEL_PROBE_FAIL " + probe);
            } else System.out.println("PARALLEL_PROBE_PASS " + probe);
            server.halt(false);
        }, server);
    }

    private CompletableFuture<?> run(MinecraftServer server, String probe) throws Exception {
        if(probe.contains(","))return suite(server,probe.split(","));
        return switch (probe) {
            case "crash-suite" -> suite(server,"machine","machine-tick","markers","lazy-loot","compatibility","fault-tick","recovery","travel","lifecycle","pipeline");
            case "border-fix-suite" -> suite(server,"provenance","border","disk","crash-suite");
            case "refusal" -> ParallelRefusalRuntimeProbe.run(server);
            case "hunt-worlds" -> HuntWorldsRuntimeProbe.run(server);
            case "hunt-materials" -> HuntWorldsRuntimeProbe.materials(server);
            case "portal-weapon" -> PortalWeaponRuntimeProbe.run(server);
            case "chat-achievements" -> {
                cn.zzydd.ricktechnology.probe.citadel.ChatAchievementProbe.run(server);
                yield CompletableFuture.completedFuture(null);
            }
            case "advancement-portals" -> PortalWeaponRuntimeProbe.advancementProbe(server);
            case "inventory-safety" -> CompletableFuture.runAsync(
                ()->cn.zzydd.ricktechnology.addon.parallel.MirrorInventorySafetyTest.main(new String[0]),server);
            case "portable-containers" -> PortableContainersRuntimeProbe.run(server);
            case "multiverse-travel" -> UniverseTravelRuntimeProbe.run(server);
            case "nether-ruins" -> NetherRuinRuntimeProbe.run(server);
            case "nether-locate" -> NetherLocateRuntimeProbe.run(server);
            case "end-entities" -> ParallelEndEntitiesRuntimeProbe.run(server);
            case "multiverse-end" -> ParallelEndRuntimeProbe.run(server);
            case "end-nonblocking" -> ParallelEndTickRuntimeProbe.run(server);
            case "macro-terrain" -> MacroTerrainRuntimeProbe.run(server);
            case "multiverse-core" -> MultiverseCoreRuntimeProbe.run(server);
            case "pipeline" -> MirrorPipelineRuntimeProbe.run(server);
            case "machine" -> MirrorPipelineRuntimeProbe.runMachine(server);
            case "machine-tick" -> MirrorPipelineRuntimeProbe.runMachineTick(server);
            case "recovery" -> UniverseRecoveryRuntimeProbe.run(server);
            case "fault-tick" -> UniverseRecoveryRuntimeProbe.runFaultTicks(server);
            case "markers" -> UniverseRecoveryRuntimeProbe.runMarkers(server);
            case "compatibility" -> ModCompatibilityRuntimeProbe.run(server);
            case "lazy-loot" -> LazyLootRuntimeProbe.run(server);
            case "login" -> UniverseLoginRuntimeProbe.run(server);
            case "travel" -> UniverseAsyncTravelRuntimeProbe.run(server);
            case "lifecycle" -> UniverseLifecycleRuntimeProbe.run(server);
            case "border" -> UniverseBorderRuntimeProbe.run(server);
            case "border-origin" -> UniverseAsyncTravelRuntimeProbe.borderOrigin(server);
            case "ruin-loot" -> ParallelRuinLootRuntimeProbe.run(server);
            case "beta10-loot" -> Beta10LootRuntimeProbe.run(server);
            case "citadel" -> cn.zzydd.ricktechnology.probe.citadel.CitadelRuntimeProbe.run(server);
            case "citadel-login-order" -> cn.zzydd.ricktechnology.probe.citadel.CitadelLoginProbe.run(server);
            case "citadel-damaged-state" -> cn.zzydd.ricktechnology.probe.citadel.CitadelRuntimeProbe.damagedState(server);
            case "citadel-resident-door" -> cn.zzydd.ricktechnology.probe.citadel.CitadelDoorProbe.run(server);
            case "field-rick" -> cn.zzydd.ricktechnology.probe.citadel.FieldRickProbe.run(server);
            case "rescue-trade" -> {
                cn.zzydd.ricktechnology.probe.citadel.RescueTradeProbe.run(server);
                yield CompletableFuture.completedFuture(null);
            }
            case "prime-invitation" -> {
                cn.zzydd.ricktechnology.probe.citadel.PrimeInvitationProbe.run(server);
                yield CompletableFuture.completedFuture(null);
            }
            case "prime-tnt" -> {
                cn.zzydd.ricktechnology.probe.citadel.PrimeTntProbe.run(server);
                yield CompletableFuture.completedFuture(null);
            }
            case "citadel-voice" -> cn.zzydd.ricktechnology.probe.citadel.CitadelVoiceProbe.run(server);
            case "citadel-boundary-seed" -> cn.zzydd.ricktechnology.probe.citadel.CitadelBoundaryProbe.run(server, "seed");
            case "citadel-boundary" -> cn.zzydd.ricktechnology.probe.citadel.CitadelBoundaryProbe.run(server, "verify");
            case "citadel-boundary-restart" -> cn.zzydd.ricktechnology.probe.citadel.CitadelBoundaryProbe.run(server, "restart");
            case "citadel-shell-seed" -> cn.zzydd.ricktechnology.probe.citadel.CitadelBoundaryProbe.run(server, "shell-seed");
            case "citadel-shell" -> cn.zzydd.ricktechnology.probe.citadel.CitadelBoundaryProbe.run(server, "shell");
            case "citadel-shell-restart" -> cn.zzydd.ricktechnology.probe.citadel.CitadelBoundaryProbe.run(server, "shell-restart");
            case "citadel-population" -> cn.zzydd.ricktechnology.probe.citadel.CitadelPopulationProbe.run(server);
            case "field-fence" -> cn.zzydd.ricktechnology.probe.citadel.CitadelFenceProbe.runField(server);
            case "citadel-fence" -> cn.zzydd.ricktechnology.probe.citadel.CitadelFenceProbe.run(server);
            case "citadel-recovery" -> cn.zzydd.ricktechnology.probe.citadel.CitadelRuntimeProbe.recover(server);
            case "citadel-manual-resume" -> cn.zzydd.ricktechnology.probe.citadel.CitadelRuntimeProbe.resumeManual(server);
            case "citadel-map-upgrade" -> cn.zzydd.ricktechnology.probe.citadel.CitadelRuntimeProbe.mapUpgrade(server, false);
            case "citadel-retry-lock" -> cn.zzydd.ricktechnology.probe.citadel.CitadelRuntimeProbe.mapUpgrade(server, true);
            case "beta5-resources" -> PortableContainersRuntimeProbe.resources(server);
            case "beta4-rules" -> Beta4RulesRuntimeProbe.run(server);
            case "structure-locate" -> ParallelStructureRuntimeProbe.run(server);
            case "theme" -> ParallelThemeRuntimeProbe.run(server);
            case "disk" -> UniverseDiskRuntimeProbe.run(server);
            case "provenance" -> ContainerProvenanceRuntimeProbe.run(server);
            case "capture" -> capture(server);
            case "world" -> world(server);
            default -> throw new IllegalArgumentException("Unknown parallel.probe: " + probe);
        };
    }

    private CompletableFuture<Void> suite(MinecraftServer server,String... modes) {
        CompletableFuture<Void> result=CompletableFuture.completedFuture(null);
        for(String mode:modes)result=result.thenComposeAsync(ignored->{
            System.out.println("PARALLEL_SUITE_BEGIN "+mode);
            try{return run(server,mode).thenApply(value->(Void)null);}
            catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server);
        return result;
    }

    private CompletableFuture<?> capture(MinecraftServer server) throws Exception {
        var marker = server.getWorldPath(LevelResource.ROOT).resolve(MirrorSourceRuntimeProbe.batch()+"-first.txt");
        boolean restart = Files.exists(marker);
        var result = restart ? MirrorSourceRuntimeProbe.restart(server) : MirrorSourceRuntimeProbe.first(server);
        return result.thenRun(() -> {
            try { Files.writeString(marker, "PASS"); }
            catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
            System.out.println(restart ? "MIRROR_CAPTURE_RESTART_PASS" : "MIRROR_CAPTURE_INITIAL_PASS");
        });
    }

    private CompletableFuture<?> world(MinecraftServer server) throws Exception {
        var marker = server.getWorldPath(LevelResource.ROOT).resolve("parallel-probe-created.txt");
        if (!Files.exists(marker)) {
            var created = ParallelWorldRuntimeProbe.create(server);
            ParallelWorldRuntimeProbe.saveAndClose(server, created);
        }
        var reopened = ParallelWorldRuntimeProbe.reopen(server);
        ParallelWorldRuntimeProbe.checkChunk(reopened);
        WorldMountAdapter.close(server, ParallelWorldRuntimeProbe.ID);
        Files.writeString(marker, "PASS");
        return CompletableFuture.completedFuture(null);
    }
}
