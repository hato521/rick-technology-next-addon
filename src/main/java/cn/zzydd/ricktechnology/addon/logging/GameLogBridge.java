/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code Diagnostics.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.logging;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.*;
import java.util.function.Consumer;

/** A level-gated tap, not a replacement: preserve the game's logger levels, appenders and outputs. */
public final class GameLogBridge extends AbstractAppender implements PropertyChangeListener,AutoCloseable {
    private final LoggerContext game;
    private final Consumer<LogEvent> sink;
    private final ThreadLocal<Boolean> forwarding=ThreadLocal.withInitial(() -> false);
    private final List<LoggerConfig> attached=new ArrayList<>();
    private volatile boolean debug,closed;

    public GameLogBridge(LoggerContext game,boolean debug,Consumer<LogEvent> sink) {
        super("RickTechnologyAddonErrorBridge",null,null,true,Property.EMPTY_ARRAY);
        this.game=game;this.debug=debug;this.sink=sink;
        game.addPropertyChangeListener(this);
        attach();
    }
    public void setDebug(boolean enabled) { debug=enabled;attach(); }
    @Override public void propertyChange(PropertyChangeEvent event) {
        if (LoggerContext.PROPERTY_CONFIG.equals(event.getPropertyName())) attach();
    }
    private synchronized void attach() {
        if (closed) return;
        for (LoggerConfig logger:attached) logger.removeAppender(getName());
        attached.clear();
        Configuration config=game.getConfiguration();
        start();config.addAppender(this);
        attached.add(config.getRootLogger());
        // Non-additive loggers never reach the root. Attach once at each such branch too.
        for (LoggerConfig logger:config.getLoggers().values())
            if (logger!=config.getRootLogger() && !logger.isAdditive()) attached.add(logger);
        for (LoggerConfig logger:attached) logger.addAppender(this,debug?Level.WARN:Level.ERROR,null);
        // LoggerConfig appender controls update atomically. updateLoggers() is unnecessary here
        // and would emit PROPERTY_CONFIG again, recursively re-entering this listener.
    }
    @Override public void append(LogEvent event) {
        if (closed || forwarding.get() || !event.getLevel().isMoreSpecificThan(debug?Level.WARN:Level.ERROR)) return;
        if (!related(event)) return;
        forwarding.set(true);
        try { sink.accept(event); }
        finally { forwarding.remove(); }
    }
    public static boolean related(LogEvent event) {
        if (identity(event.getLoggerName())) return true;
        if (related(event.getThrown())) return true;
        return event.getMessage()!=null && relatedMessage(event.getMessage().getFormattedMessage());
    }
    /** Shared with Diagnostics.observeServerError; wrappers, suppressed failures and cycles are real inputs. */
    public static boolean related(Throwable thrown) {
        Set<Throwable> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        var pending=new ArrayDeque<Throwable>();
        if (thrown!=null) pending.add(thrown);
        while (!pending.isEmpty()) {
            Throwable error=pending.removeFirst();
            if (!seen.add(error)) continue;
            if (error.getClass().getName().startsWith("cn.zzydd.ricktechnology.addon.")
                    || relatedMessage(error.getMessage())) return true;
            for (StackTraceElement frame:error.getStackTrace())
                if (frame.getClassName().startsWith("cn.zzydd.ricktechnology.addon.")
                        || frame.getMethodName().contains("rtaddon$")) return true;
            if (error.getCause()!=null) pending.add(error.getCause());
            Collections.addAll(pending,error.getSuppressed());
        }
        return false;
    }
    private static boolean relatedMessage(String message) {
        if (message==null) return false;
        // A crash report may also be a Throwable message, not just the event's formatted message.
        // Merely listing the installed addon in its inventory is not attribution.
        int inventory=message.indexOf("-- System Details --");
        return identity(inventory<0?message:message.substring(0,inventory));
    }
    private static boolean identity(String text) {
        return text!=null && (text.contains("rick_technology_addon")
            || text.contains("cn.zzydd.ricktechnology.addon.") || text.contains("rtaddon$")
            || text.contains("RickTechnologyAddon") || text.contains("Rick Technology Addon"));
    }
    @Override public synchronized void close() {
        closed=true;game.removePropertyChangeListener(this);
        for (LoggerConfig logger:attached) logger.removeAppender(getName());
        attached.clear();stop();
    }
}
