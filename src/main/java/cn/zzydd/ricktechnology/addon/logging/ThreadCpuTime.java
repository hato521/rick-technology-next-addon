/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code portal/HeightCorrection.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.logging;

/** Optional per-call diagnostics only. Does not enable global JVM CPU tracking or run a sampler.
 * Lazy loading keeps java.management out of the quiet path and tolerates stripped runtimes.
 */
public final class ThreadCpuTime {
    private ThreadCpuTime(){}
    public static long read(){
        try{return Clock.read();}catch(LinkageError|RuntimeException unavailable){return -1;}
    }
    private static final class Clock {
        private static final java.lang.management.ThreadMXBean BEAN=java.lang.management.ManagementFactory.getThreadMXBean();
        static long read(){
            return BEAN.isCurrentThreadCpuTimeSupported()&&BEAN.isThreadCpuTimeEnabled()?BEAN.getCurrentThreadCpuTime():-1;
        }
    }
}
