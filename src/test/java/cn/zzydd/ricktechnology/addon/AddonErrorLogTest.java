package cn.zzydd.ricktechnology.addon;

import cn.zzydd.mcmod.rick_technology.logging.ModFileLog;
import cn.zzydd.mcmod.rick_technology.logging.GameLogBridge;
import cn.zzydd.mcmod.rick_technology.api.RickDiagnostics;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.builder.api.ConfigurationBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletionException;

/** Standalone real-Log4j regression; leaves ERROR/FATAL evidence on disk, without a Minecraft server. */
public final class AddonErrorLogTest {
    public static void main(String[] args) throws Exception {
        Diagnostics.initialize();
        Path directory=Path.of(args.length==0?"build/test-addon-errors":args[0]);
        Files.createDirectories(directory);
        attribution();
        try(ModFileLog file=ModFileLog.open(directory,"server",false)) {
            file.logger().info("QUIET_INFO");file.logger().warn("QUIET_WARN");file.logger().debug("QUIET_DEBUG");
            file.logger().error("QUIET_ERROR_WITH_CAUSE",crash());
            file.logger().fatal("QUIET_FATAL_WITH_CAUSE",crash());
            String text=Files.readString(file.file());
            check(text.contains("QUIET_ERROR_WITH_CAUSE")&&text.contains("QUIET_FATAL_WITH_CAUSE"),"ERROR/FATAL retained");
            check(text.contains("CompletionException")&&text.contains("UNIVERSE_NOT_AVAILABLE")
                &&text.contains("rtaddon$admit"),"original cause and transformed frames retained");
            check(!text.contains("QUIET_INFO")&&!text.contains("QUIET_WARN")&&!text.contains("QUIET_DEBUG"),"quiet gate");
            // A JVM shutdown hook can run before Minecraft's server-shutdown thread finishes.
            var context=((org.apache.logging.log4j.core.Logger)file.logger()).getContext();
            check(!context.getConfiguration().isShutdownHookEnabled(),"addon file must survive early Log4j shutdown");
            System.out.println("PASS addon unexpected-error file: debug=false ERROR/FATAL, causes, immediate flush, JVM lifetime");
            System.out.println("EVIDENCE "+file.file());
        }
        diagnostics(directory);
    }

    private static void attribution() {
        check(related(crash()),"CompletionException parent cause");
        Throwable typed=new AddonFailure("class-only attribution");
        typed.setStackTrace(new StackTraceElement[0]);
        check(related(typed),"addon Throwable class without stack");
        Throwable transformed=foreign("transformed method only");
        transformed.setStackTrace(new StackTraceElement[]{new StackTraceElement("net.minecraft.server.level.ChunkMap",
            "md8b4903$rick_technology_addon$lambda$rtaddon$admit$0$6","ChunkMap.java",4925)});
        check(related(new CompletionException(transformed)),"transformed method behind CompletionException");
        Throwable suppressed=foreign("SUPPRESSED_PARENT");
        suppressed.addSuppressed(crash());
        check(related(suppressed),"suppressed addon error");
        Throwable first=foreign("CYCLE_A"),second=foreign("CYCLE_B");
        first.initCause(second);second.initCause(first);first.addSuppressed(second);second.addSuppressed(first);
        check(!related(first),"foreign cyclic cause/suppressed graph");
        second.addSuppressed(crash());
        check(related(first),"addon cause reachable through cyclic graph");
        check(!related(foreign("Other failure\n-- System Details --\nMod List: rick_technology_addon")),
            "installed-mod inventory in Throwable message is not addon attribution");
    }

    private static void diagnostics(Path directory) throws Exception {
        var game=(LoggerContext)LogManager.getContext(false);
        var builder=ConfigurationBuilderFactory.newConfigurationBuilder();
        builder.setLoggerContext(game);builder.setConfigurationName("AddonErrorLogTestGame");
        Path originalLog=directory.resolve("original-game.log");
        builder.add(builder.newAppender("GameFile","File").addAttribute("fileName",originalLog.toString())
            .addAttribute("immediateFlush",true)
            .add(builder.newLayout("PatternLayout").addAttribute("pattern","%level %msg%n%throwable")));
        builder.add(builder.newRootLogger(Level.INFO).add(builder.newAppenderRef("GameFile")));
        game.start(builder.build(false));
        Path logDirectory=Files.createTempDirectory(directory,"diagnostics-");
        cn.zzydd.mcmod.rick_technology.Diagnostics.setDebug(false);
        cn.zzydd.mcmod.rick_technology.Diagnostics.initialize(logDirectory,"server");
        Path log;
        try(var paths=Files.list(logDirectory)) { log=paths.findFirst().orElseThrow(); }
        exerciseUnifiedLog(logDirectory, log, game);
        var nativeLog=game.getLogger("net.minecraft.server.MinecraftServer");
        Throwable failure=crash();
        var suppressed=foreign("SUPPRESSED_DETAIL");
        failure.addSuppressed(suppressed);
        Diagnostics.error("DIRECT_UNEXPECTED_ERROR",failure);
        Diagnostics.fatal("DIRECT_UNEXPECTED_FATAL",failure);
        Diagnostics.info("QUIET_DIAGNOSTICS_INFO");
        Diagnostics.warn("QUIET_DIAGNOSTICS_WARN",failure);
        Diagnostics.debug("QUIET_DIAGNOSTICS_DETAIL");
        nativeLog.error("BRIDGE_ERROR_WITH_PARENT",failure);
        nativeLog.fatal("BRIDGE_FATAL_WITH_PARENT",failure);
        nativeLog.warn("QUIET_BRIDGE_WARN",failure);
        nativeLog.error("FOREIGN_ERROR_MUST_STAY_IN_GAME",foreign("foreign"));
        int[] nativeCalls={0};
        RickDiagnostics.observeServerError("HOOK_NATIVE_ERROR",failure,()->{
            nativeCalls[0]++;
            nativeLog.error("HOOK_NATIVE_ERROR",failure);
        });
        RickDiagnostics.observeServerError("FOREIGN_HOOK_MUST_STAY_IN_GAME",foreign("foreign"),()->{
            nativeCalls[0]++;
            nativeLog.error("FOREIGN_HOOK_MUST_STAY_IN_GAME");
        });
        var nativeFailure=new IllegalStateException("native operation must propagate");
        try {
            RickDiagnostics.observeServerError("HOOK_ORIGINAL_THROW",failure,()->{ nativeCalls[0]++;throw nativeFailure; });
            throw new AssertionError("native exception swallowed");
        } catch(IllegalStateException caught) { check(caught==nativeFailure,"original exception identity"); }
        nativeLog.error("BRIDGE_AFTER_THROW",failure);
        check(nativeCalls[0]==3,"original operation called exactly once in all branches");
        String text=Files.readString(log);
        check(text.contains("DIRECT_UNEXPECTED_ERROR")&&text.contains("DIRECT_UNEXPECTED_FATAL"),"Diagnostics quiet errors");
        check(text.contains("BRIDGE_ERROR_WITH_PARENT")&&text.contains("BRIDGE_FATAL_WITH_PARENT"),"bridged quiet errors");
        check(text.contains("UNIVERSE_NOT_AVAILABLE")&&text.contains("Suppressed:")&&text.contains("SUPPRESSED_DETAIL")
            &&text.contains("Caused by:")&&text.contains("CompletableFuture.encodeThrowable"),"full unredacted graph");
        check(!text.contains("QUIET_")&&!text.contains("FOREIGN_"),"quiet level and attribution filtering");
        check(occurrences(text,"HOOK_NATIVE_ERROR")==1,"hook/bridge duplicate suppression");
        check(text.contains("HOOK_ORIGINAL_THROW")&&text.contains("BRIDGE_AFTER_THROW"),"finally restores bridge scope");
        String nativeText=Files.readString(originalLog);
        check(nativeText.contains("FOREIGN_ERROR_MUST_STAY_IN_GAME")&&nativeText.contains("HOOK_NATIVE_ERROR")
            &&nativeText.contains("FOREIGN_HOOK_MUST_STAY_IN_GAME"),"native log output retained");
        // Reproduce the missing-tap/late-shutdown condition, not a different mod or a stub logger.
        game.stop();
        RickDiagnostics.observeServerError("AFTER_GAME_LOG_SHUTDOWN",failure,()->nativeCalls[0]++);
        Diagnostics.error("DIRECT_AFTER_GAME_LOG_SHUTDOWN",failure);
        text=Files.readString(log);
        check(nativeCalls[0]==4&&text.contains("AFTER_GAME_LOG_SHUTDOWN")
            &&text.contains("DIRECT_AFTER_GAME_LOG_SHUTDOWN"),"late failures still flushed after game context shutdown");
        System.out.println("PASS addon unexpected-error Diagnostics: debug=false, cause/suppressed graph, original propagation, no duplicate, late shutdown");
        System.out.println("EVIDENCE "+log);
    }

    private static void exerciseUnifiedLog(Path dir,Path log,LoggerContext game)throws Exception {
        var other=RickDiagnostics.register("example_weather","example.weather","weather$");
        var root=game.getLogger("minecraft");
        var shared=crash();
        shared.setStackTrace(new StackTraceElement[]{new StackTraceElement(
                "cn.zzydd.mcmod.rick_technology.portal.PortalEntity","tick","PortalEntity.java",44)});
        root.error("BOTH_MODULES",shared);
        root.error("rick_technology_btc FOREIGN_PREFIX");
        root.error("rick_technology_addon_2 FOREIGN_SIMILAR");
        root.error("example_weather REGISTERED_ERROR");
        String initial=Files.readString(log);
        check(occurrences(initial,"BOTH_MODULES")==1 && initial.contains("[BASE+ADDON]"),
                "one event attributed to both mods");
        check(initial.contains("[example_weather]")&&initial.contains("REGISTERED_ERROR"),"third party attribution");
        check(!initial.contains("FOREIGN_"),"ID boundaries");
        check(!other.isDetailed() && !Diagnostics.isDetailed(),"initial gate");
        Path record=dir.resolve("recording-test.log");
        cn.zzydd.mcmod.rick_technology.Diagnostics.startRecording(record);
        check(other.isDetailed() && Diagnostics.isDetailed(),"recording opens both gates");
        cn.zzydd.mcmod.rick_technology.Diagnostics.debug("BASE_REQUEST id={}",21);
        Diagnostics.info("ADDON_REQUEST","pair",21,"specific","line\nbreak");
        other.info("THIRD_PARTY","probe",true);
        root.error("RECORDED_SHARED",shared);
        cn.zzydd.mcmod.rick_technology.Diagnostics.setDebug(true);
        cn.zzydd.mcmod.rick_technology.Diagnostics.setDebug(false);
        check(other.isDetailed() && Diagnostics.isDetailed(),"hot change during recording");
        var pool=java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            var jobs=new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for(int worker=0;worker<4;worker++) {
                int source=worker;
                jobs.add(pool.submit(()->{
                    for(int i=0;i<80;i++) {
                        cn.zzydd.mcmod.rick_technology.Diagnostics.info("BASE_BATCH seq={}-{}",source,i);
                        Diagnostics.info("ADDON_BATCH","seq",source+"-"+i);
                    }
                }));
            }
            for(var job:jobs)job.get();
        } finally { pool.shutdown(); }
        String window=Files.readString(log);
        check(window.lines().filter(l->l.contains("BASE_BATCH seq=")).count()==320
                &&window.lines().filter(l->l.contains("ADDON_BATCH seq=")).count()==320,"concurrent paired writes");
        String payload="z".repeat(16384);
        for(int i=0;i<560;i++) Diagnostics.info("ROLLED","index",i,"body",payload);
        cn.zzydd.mcmod.rick_technology.Diagnostics.stopRecording();
        check(!other.isDetailed() && !Diagnostics.isDetailed(),"latest level restored");
        Diagnostics.info("QUIET_AFTER_STOP");
        String text=Files.readString(record);
        check(text.contains("[BASE] BASE_REQUEST id=21")
                &&text.contains("[ADDON] event=ADDON_REQUEST pair=21 specific=line break")
                &&text.contains("[example_weather] event=THIRD_PARTY") && occurrences(text,"RECORDED_SHARED")==1,
                "one combined transcript");
        check(occurrences(text,"BASE_BATCH seq=")==320&&occurrences(text,"ADDON_BATCH seq=")==320,
                "concurrent transcript writes");
        check(occurrences(text,"event=ROLLED ")==560 && occurrences(text,"录制开始")==1 && occurrences(text,"录制结束")==1,
                "complete recording despite rotation");
        try(var files=Files.list(dir)){
            check(files.count()==5,"one active file, three archives and one recording");
        }
        cn.zzydd.mcmod.rick_technology.Diagnostics.startRecording(dir.resolve("again.log"));
        cn.zzydd.mcmod.rick_technology.Diagnostics.setDebug(true);
        cn.zzydd.mcmod.rick_technology.Diagnostics.stopRecording();
        check(Diagnostics.isDetailed(),"latest true level restored");
        cn.zzydd.mcmod.rick_technology.Diagnostics.setDebug(false);
        System.out.println("PASS combined timeline: cross-mod attribution once, third-party channel, 640 concurrent events, recording, rotation, live gate restore");
    }

    private static boolean related(Throwable error) {
        return GameLogBridge.sources("net.minecraft.server.MinecraftServer", "Unexpected exception", error)
                .contains("ADDON");
    }

    private static Throwable crash() {
        var reason=new IllegalStateException("UNIVERSE_NOT_AVAILABLE");
        reason.setStackTrace(new StackTraceElement[]{new StackTraceElement("net.minecraft.server.level.ChunkMap",
            "md8b4903$rick_technology_addon$lambda$rtaddon$admit$0$6","ChunkMap.java",4925)});
        var chunk=new RuntimeException("Parallel chunk unavailable: [23, -31]",reason);
        chunk.setStackTrace(new StackTraceElement[]{new StackTraceElement(
            "cn.zzydd.ricktechnology.addon.parallel.ParallelRecovery","fail","ParallelRecovery.java",25)});
        var wrapper=new CompletionException(chunk);
        wrapper.setStackTrace(new StackTraceElement[]{new StackTraceElement(
            "java.util.concurrent.CompletableFuture","encodeThrowable","CompletableFuture.java",315)});
        return wrapper;
    }

    private static Throwable foreign(String message) {
        var error=new IllegalStateException(message);
        error.setStackTrace(new StackTraceElement[]{new StackTraceElement("other.mod.Work","tick","Work.java",12)});
        return error;
    }

    private static void check(boolean condition,String message) {
        if(!condition)throw new AssertionError(message);
    }
    private static long occurrences(String text,String marker) {
        return text.lines().filter(line->line.contains(marker)).count();
    }
    private static final class AddonFailure extends RuntimeException {
        private AddonFailure(String message) { super(message); }
    }
}
