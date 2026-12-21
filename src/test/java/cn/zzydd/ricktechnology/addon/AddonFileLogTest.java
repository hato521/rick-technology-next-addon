package cn.zzydd.ricktechnology.addon;

import cn.zzydd.mcmod.rick_technology.logging.ModFileLog;
import cn.zzydd.mcmod.rick_technology.logging.GameLogBridge;
import cn.zzydd.mcmod.rick_technology.api.RickDiagnostics;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.builder.api.ConfigurationBuilderFactory;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** Real Log4j files and contexts; no Minecraft or logging API mocks. */
public final class AddonFileLogTest {
    private static final Path RESULT=Path.of("build/test-addon-logs.result.txt");
    public static void main(String[] args) throws Exception {
        Files.writeString(RESULT,"");
        Diagnostics.initialize();
        Path directory=Files.createTempDirectory("rick-addon-log-test-");
        LoggerContext global=(LoggerContext)LogManager.getContext(false);
        var originalConfig=global.getConfiguration();
        try {
            Clock fixed=Clock.fixed(Instant.parse("2026-09-23T14:15:36Z"),ZoneOffset.ofHours(9));
            Path first;
            try (ModFileLog file=ModFileLog.open(directory,"client",false,fixed)) {
                first=file.file();
                assert first.getFileName().toString().equals("2026_09_23_23-15-36.log");
                var logger=file.logger();
                logger.info("QUIET_INFO");logger.warn("QUIET_WARN");logger.debug("QUIET_DEBUG");
                logger.error("RETAIN_ERROR");logger.fatal("RETAIN_FATAL");
                String quiet=Files.readString(first);
                assert !quiet.contains("QUIET_") && quiet.contains("RETAIN_ERROR") && quiet.contains("RETAIN_FATAL");
                file.setDebug(true);
                logger.debug("DEBUG_DETAIL ハト 中文");logger.info("INFO_WORK");logger.warn("WARN_RECOVERABLE");
                logger.error("STACK_TRACE",new IllegalStateException("outer",new IllegalArgumentException("cause")));
                var pool=Executors.newFixedThreadPool(4);
                try {
                    List<Future<?>> futures=new ArrayList<>();
                    for (int worker=0;worker<4;worker++) {
                        int id=worker;
                        futures.add(pool.submit(() -> {
                            for (int event=0;event<100;event++) logger.info("CONCURRENT_"+id+"_"+event);
                        }));
                    }
                    for (Future<?> future:futures) future.get();
                } finally { pool.shutdown(); }
                String contents=Files.readString(first);
                assert contents.contains("DEBUG_DETAIL ハト 中文") && contents.contains("WARN_RECOVERABLE");
                assert contents.contains("INFO_WORK") && contents.contains("Caused by:");
                assert contents.lines().filter(line -> line.contains("CONCURRENT_")).count()==400;
                try (ModFileLog second=ModFileLog.open(directory,"server",true,fixed)) {
                    assert !second.file().equals(first);
                    assert second.file().getFileName().toString().equals("2026_09_23_23-15-36-2.log");
                    second.logger().info("SERVER_ONLY");
                    assert !Files.readString(first).contains("SERVER_ONLY");
                    assert Files.readString(second.file()).contains("SERVER_ONLY");
                }
                String payload="x".repeat(16_384);
                for (int i=0;i<570;i++) logger.info("ROLLOVER_"+i+" "+payload);
                logger.info("LAST_ROLLOVER_EVENT");
            }
            try (var paths=Files.list(directory)) {
                var archives=paths.filter(path -> path.getFileName().toString().contains("-part-")).toList();
                assert archives.size()==ModFileLog.ARCHIVES;
                for (Path path:archives) assert Files.size(path)>=2_097_152 && Files.size(path)<2_097_152+32_768;
            }
            assert Files.readString(first).contains("LAST_ROLLOVER_EVENT");
            try (ModFileLog restarted=ModFileLog.open(directory,"client",true,fixed)) {
                assert !restarted.file().equals(first);restarted.logger().info("NEW_SESSION");
                assert !Files.readString(first).contains("NEW_SESSION");
            }
            testGameBridge(directory);
            // Quiet mode must return before constructing the formatted message.
            cn.zzydd.mcmod.rick_technology.Diagnostics.setDebug(false);
            Object forbidden=new Object() { public String toString() { throw new AssertionError("Quiet log formatted"); } };
            Diagnostics.info("QUIET_FORMAT_CHECK","value",forbidden);
            Diagnostics.warn("QUIET_FORMAT_CHECK","value",forbidden);
            Diagnostics.debug("QUIET_FORMAT_CHECK","value",forbidden);
            Path invalid=directory.resolve("not-a-directory");Files.writeString(invalid,"sentinel");
            cn.zzydd.mcmod.rick_technology.Diagnostics.initialize(invalid,"client"); // logs failure without throwing into gameplay
            assert Files.readString(invalid).equals("sentinel");
            assert global.getConfiguration()==originalConfig;
            record("PASS addon logs: timestamp/collision safety, debug toggle, ERROR/FATAL retention, UTF-8, full stacks, concurrent writes, rollover, separate sessions, quiet-mode formatting gate, I/O fallback");
        } finally {
            try (var paths=Files.walk(directory)) {
                for (Path path:paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }
    private static void testGameBridge(Path directory) throws Exception {
        LoggerContext game=new LoggerContext("SyntheticGameContext");
        try (ModFileLog file=ModFileLog.open(directory.resolve("bridge"),"client",false)) {
            configureGame(game,directory.resolve("game.log"));
            var config=game.getConfiguration();var rootLevel=game.getRootLogger().getLevel();
            Throwable addon=new RuntimeException("addon failure");
            addon.setStackTrace(new StackTraceElement[]{new StackTraceElement(
                "cn.zzydd.ricktechnology.addon.server.SelectionService","fire","SelectionService.java",1)});
            Throwable unrelated=new RuntimeException("other failure");
            unrelated.setStackTrace(new StackTraceElement[]{new StackTraceElement("other.mod.Other","tick","Other.java",1)});
            Throwable injected=new RuntimeException("injected failure");
            injected.setStackTrace(new StackTraceElement[]{new StackTraceElement(
                "cn.zzydd.mcmod.rick_technology.network.ModNetworking","handler$rtaddon$fireScope","ModNetworking.java",1)});
            try (GameLogBridge bridge=new GameLogBridge(game,false,(sources,event) -> {
                file.logger().log(event.getLevel(),event.getMessage().getFormattedMessage(),event.getThrown());
                if (event.getMessage().getFormattedMessage().equals("rick_technology_addon RECURSION_TRIGGER"))
                    game.getLogger("minecraft").error("rick_technology_addon RECURSION_INNER");
            })) {
                assert game.getConfiguration()==config && game.getRootLogger().getLevel()==rootLevel;
                var minecraft=game.getLogger("minecraft");
                minecraft.info("rick_technology_addon FOREIGN_INFO");
                minecraft.warn("rick_technology_addon QUIET_BRIDGED_WARN");
                minecraft.error("UNRELATED_ERROR",unrelated);
                minecraft.error("Unrelated crash\n-- System Details --\nMod List: rick_technology_addon");
                minecraft.error("RELEVANT_ERROR",new RuntimeException("wrapper",addon));
                minecraft.fatal("RELEVANT_CRASH",addon);
                minecraft.error("INJECTED_ERROR",injected);
                minecraft.fatal("FORMATTED_CRASH\n\tat cn.zzydd.mcmod.rick_technology.network.ModNetworking.handler$rtaddon$fireScope(ModNetworking.java:1)\n-- System Details --\nMod List: other_mod");
                String text=Files.readString(file.file());
                assert text.contains("RELEVANT_ERROR") && text.contains("RELEVANT_CRASH") && text.contains("INJECTED_ERROR");
                assert text.contains("FORMATTED_CRASH");
                assert !text.contains("UNRELATED_ERROR") && !text.contains("Unrelated crash");
                assert !text.contains("FOREIGN_INFO") && !text.contains("QUIET_BRIDGED_WARN");
                file.setDebug(true);bridge.setDebug(true);
                minecraft.warn("rick_technology_addon RECOVERABLE_WARNING");
                game.getLogger("isolated.loader").error("NON_ADDITIVE_ERROR",addon);
                minecraft.error("rick_technology_addon RECURSION_TRIGGER");
                text=Files.readString(file.file());
                assert text.contains("RECOVERABLE_WARNING");
                assert text.lines().filter(line -> line.contains("NON_ADDITIVE_ERROR")).count()==1;
                assert text.contains("RECURSION_TRIGGER") && !text.contains("RECURSION_INNER");
                configureGame(game,directory.resolve("game.log")); // game/launcher reloads Log4j
                game.getLogger("minecraft").error("AFTER_RECONFIGURE",addon);
                assert Files.readString(file.file()).contains("AFTER_RECONFIGURE");
                file.setDebug(false);bridge.setDebug(false);
                game.getLogger("minecraft").warn("rick_technology_addon WARN_AFTER_DISABLE");
                game.getLogger("minecraft").error("ERROR_AFTER_DISABLE",addon);
                text=Files.readString(file.file());
                assert !text.contains("WARN_AFTER_DISABLE") && text.contains("ERROR_AFTER_DISABLE");
            }
            game.getLogger("minecraft").error("AFTER_BRIDGE_CLOSE",addon);
            assert !Files.readString(file.file()).contains("AFTER_BRIDGE_CLOSE");
            String original=Files.readString(directory.resolve("game.log"));
            assert original.contains("UNRELATED_ERROR") && original.contains("RELEVANT_CRASH") && original.contains("AFTER_BRIDGE_CLOSE");
            record("PASS game-log bridge: relevant ERROR/FATAL, unrelated-event rejection, injected-method attribution, WARN toggle, non-additive loggers, recursion guard, reload reattachment, original output retained");
        } finally { game.stop(); }
    }
    private static void configureGame(LoggerContext game,Path path) {
        var builder=ConfigurationBuilderFactory.newConfigurationBuilder();
        builder.setLoggerContext(game);builder.setConfigurationName("SyntheticGame");
        builder.add(builder.newAppender("GameFile","File").addAttribute("fileName",path.toString())
            .add(builder.newLayout("PatternLayout").addAttribute("pattern","%level %msg%n%throwable")));
        builder.add(builder.newRootLogger(Level.INFO).add(builder.newAppenderRef("GameFile")));
        builder.add(builder.newLogger("isolated.loader",Level.INFO,false).add(builder.newAppenderRef("GameFile")));
        game.start(builder.build(false));
    }
    private static void record(String message) throws java.io.IOException {
        Files.writeString(RESULT,message+"\n",StandardOpenOption.APPEND);
        System.out.println(message);
    }
}
