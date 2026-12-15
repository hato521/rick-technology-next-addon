package cn.zzydd.ricktechnology.addon;

import cn.zzydd.ricktechnology.addon.logging.AddonFileLog;
import cn.zzydd.ricktechnology.addon.logging.GameLogBridge;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.builder.api.ConfigurationBuilderFactory;
import org.apache.logging.log4j.core.impl.Log4jLogEvent;
import org.apache.logging.log4j.message.SimpleMessage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletionException;

/** Standalone real-Log4j regression; leaves ERROR/FATAL evidence on disk, without a Minecraft server. */
public final class AddonErrorLogTest {
    public static void main(String[] args) throws Exception {
        Path directory=Path.of(args.length==0?"build/test-addon-errors":args[0]);
        Files.createDirectories(directory);
        attribution();
        try(AddonFileLog file=AddonFileLog.open(directory,"server",false)) {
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
        Diagnostics.setDebug(false);
        Diagnostics.initialize(logDirectory,"server");
        Path log;
        try(var paths=Files.list(logDirectory)) { log=paths.findFirst().orElseThrow(); }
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
        Diagnostics.observeServerError("HOOK_NATIVE_ERROR",failure,()->{
            nativeCalls[0]++;
            nativeLog.error("HOOK_NATIVE_ERROR",failure);
        });
        Diagnostics.observeServerError("FOREIGN_HOOK_MUST_STAY_IN_GAME",foreign("foreign"),()->{
            nativeCalls[0]++;
            nativeLog.error("FOREIGN_HOOK_MUST_STAY_IN_GAME");
        });
        var nativeFailure=new IllegalStateException("native operation must propagate");
        try {
            Diagnostics.observeServerError("HOOK_ORIGINAL_THROW",failure,()->{ nativeCalls[0]++;throw nativeFailure; });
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
        Diagnostics.observeServerError("AFTER_GAME_LOG_SHUTDOWN",failure,()->nativeCalls[0]++);
        Diagnostics.error("DIRECT_AFTER_GAME_LOG_SHUTDOWN",failure);
        text=Files.readString(log);
        check(nativeCalls[0]==4&&text.contains("AFTER_GAME_LOG_SHUTDOWN")
            &&text.contains("DIRECT_AFTER_GAME_LOG_SHUTDOWN"),"late failures still flushed after game context shutdown");
        System.out.println("PASS addon unexpected-error Diagnostics: debug=false, cause/suppressed graph, original propagation, no duplicate, late shutdown");
        System.out.println("EVIDENCE "+log);
    }

    private static boolean related(Throwable error) {
        return GameLogBridge.related(Log4jLogEvent.newBuilder().setLoggerName("net.minecraft.server.MinecraftServer")
            .setLevel(Level.ERROR).setMessage(new SimpleMessage("Encountered an unexpected exception"))
            .setThrown(error).build());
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
