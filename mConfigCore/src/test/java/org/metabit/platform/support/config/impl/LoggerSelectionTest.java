package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.impl.logging.NullLogging;
import org.metabit.platform.support.config.impl.logging.StartupBufferLogger;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.FactorySettings;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * choice of mConfig's own logger: every logger used has been initialised; the choice comes after module selection,
 * so a disabled module never provides it; messages written before it exists reach it.
 */
class LoggerSelectionTest
{
    // ---- findLoggerForConfigUse ------------------------------------------------------------------------------

    @Test
    void namedLoggerIsInitialised()
        {
        RecordingLogger named = new RecordingLogger("named", 1, true);
        RecordingLogger higher = new RecordingLogger("higher", 9, true);
        List<String> problems = new ArrayList<>();
        ConfigLoggingInterface chosen = DefaultConfigFactoryBuilder.findLoggerForConfigUse(created(higher, named), "NAMED", new ConfigFactorySettings(), problems);
        assertSame(named, chosen);
        assertEquals(1, named.inits, "the named logger gets init() before it is used");
        assertTrue(problems.isEmpty());
        }

    @Test
    void namedLoggerFailingInitFallsBackToPriority()
        {
        RecordingLogger named = new RecordingLogger("named", 9, false);
        RecordingLogger other = new RecordingLogger("other", 1, true);
        List<String> problems = new ArrayList<>();
        ConfigLoggingInterface chosen = DefaultConfigFactoryBuilder.findLoggerForConfigUse(created(named, other), "named", new ConfigFactorySettings(), problems);
        assertSame(other, chosen);
        assertEquals(1, named.inits, "a failed named logger is not tried a second time by priority");
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).contains("failed to initialise"), problems.get(0));
        }

    @Test
    void namedLoggerNotInstalledIsReported()
        {
        RecordingLogger other = new RecordingLogger("other", 1, true);
        List<String> problems = new ArrayList<>();
        ConfigLoggingInterface chosen = DefaultConfigFactoryBuilder.findLoggerForConfigUse(created(other), "missing", new ConfigFactorySettings(), problems);
        assertSame(other, chosen);
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).contains("not installed"), problems.get(0));
        }

    @Test
    void noNameChoosesHighestPriorityWithoutProblems()
        {
        RecordingLogger low = new RecordingLogger("low", 1, true);
        RecordingLogger high = new RecordingLogger("high", 5, true);
        List<String> problems = new ArrayList<>();
        assertSame(high, DefaultConfigFactoryBuilder.findLoggerForConfigUse(created(low, high), "", new ConfigFactorySettings(), problems));
        assertTrue(problems.isEmpty());
        assertSame(NullLogging.getSingletonInstance(),
                DefaultConfigFactoryBuilder.findLoggerForConfigUse(created(), "", new ConfigFactorySettings(), problems));
        }

    // ---- in build() ------------------------------------------------------------------------------------------

    @Test
    void loggerOfDisabledModuleIsNotUsed() throws Exception
        {
        RecordingLogger moduleLogger = new RecordingLogger("lseltest-logger", 99, true);
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "loggerSelectionApp");
        b.setTestMode(true);
        b.additionalModulesForTest.add(()->ConfigModuleDescriptor.builder("lseltest").logger("lseltest-logger", ()->moduleLogger).build());
        b.setFeature(ConfigFeature.DISABLED_MODULE_IDS, Collections.singletonList("lseltest"));
        try (ConfigFactory factory = b.build())
            {
            assertNotSame(moduleLogger, loggerOf(factory), "a disabled module's logger is never mConfig's logger");
            }
        }

    @Test
    void loggerOfAcceptedModuleGetsTheStartupMessages() throws Exception
        {
        RecordingLogger moduleLogger = new RecordingLogger("lseltest-logger", 99, true);
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "loggerSelectionApp");
        b.setTestMode(true);
        b.additionalModulesForTest.add(()->ConfigModuleDescriptor.builder("lseltest").logger("lseltest-logger", ()->moduleLogger).build());
        try (ConfigFactory factory = b.build())
            {
            assertSame(moduleLogger, loggerOf(factory));
            assertEquals(1, moduleLogger.inits);
            assertTrue(moduleLogger.lines.contains("INFO test mode enabled"), "written before the logger was chosen: "+moduleLogger.lines);
            int replayed = moduleLogger.lines.indexOf("INFO test mode enabled");
            int started = moduleLogger.lines.indexOf("TRACE logging started");
            assertTrue(started >= 0 && started < replayed, "held messages follow the start line: "+moduleLogger.lines);
            }
        }

    @Test
    void loggerNamedInTheComponentFileIsUsed() throws Exception
        {
        // priority 0: never chosen by priority, so only the name in the component file can choose it
        RecordingLogger moduleLogger = new RecordingLogger("lseltest-logger", 0, true);
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "loggerNamedInFileApp");
        b.setTestMode(true);
        b.additionalModulesForTest.add(()->ConfigModuleDescriptor.builder("lseltest").logger("lseltest-logger", ()->moduleLogger).build());
        try (ConfigFactory factory = b.build())
            {
            assertSame(moduleLogger, loggerOf(factory), "LOGGING_TO_USE_IN_CONFIGLIB from mconfig.properties takes effect");
            assertEquals(1, moduleLogger.inits);
            }
        }

    @Test
    void refusedRedirectTargetIsReportedAndAnotherLoggerUsed(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp)
        {
        RecordingLogger other = new RecordingLogger("other", 1, true);
        ConfigFactorySettings settings = new ConfigFactorySettings();
        settings.setString(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+tmp.toAbsolutePath()); // a directory
        List<String> problems = new ArrayList<>();
        assertSame(other, DefaultConfigFactoryBuilder.findLoggerForConfigUse(created(other), "", settings, problems));
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).contains("refused: it exists but is not a regular file"), problems.get(0));
        }

    // ---- StartupBufferLogger ---------------------------------------------------------------------------------

    @Test
    void bufferReplaysInOrderAndKeepsForm()
        {
        StartupBufferLogger buffer = new StartupBufferLogger();
        buffer.warn("one");
        buffer.debug("two {}", "x");
        buffer.error("three", new IllegalStateException("t"));
        RecordingLogger target = new RecordingLogger("t", 1, true);
        buffer.replayTo(target);
        assertEquals(Arrays.asList("WARN one", "DEBUG two {} [x]", "ERROR three !t"), target.lines);
        buffer.replayTo(target);
        assertEquals(3, target.lines.size(), "replayed messages are forgotten");
        }

    @Test
    void bufferIsBounded()
        {
        StartupBufferLogger buffer = new StartupBufferLogger();
        for (int i = 0; i < 1005; i++)
            { buffer.info("m"+i); }
        RecordingLogger target = new RecordingLogger("t", 1, true);
        buffer.replayTo(target);
        assertEquals(1001, target.lines.size());
        assertTrue(target.lines.get(1000).startsWith("WARN 5 start-up log messages were dropped"), target.lines.get(1000));
        }

    // ---- helpers ---------------------------------------------------------------------------------------------

    private static List<ContributionLoader.Created<ConfigLoggingInterface>> created(ConfigLoggingInterface... loggers)
        {
        List<ContributionLoader.Created<ConfigLoggingInterface>> list = new ArrayList<>();
        for (ConfigLoggingInterface l : loggers)
            { list.add(new ContributionLoader.Created<>("test", null, l)); }
        return list;
        }

    private static ConfigLoggingInterface loggerOf(ConfigFactory factory) throws Exception
        {
        java.lang.reflect.Field f = DefaultConfigFactory.class.getDeclaredField("ctx");
        f.setAccessible(true);
        return ((ConfigFactoryInstanceContext) f.get(factory)).getLogger();
        }

    /** records what it is given, as "LEVEL text", with " [args]" for format calls and " !message" for throwables. */
    static final class RecordingLogger implements ConfigLoggingInterface
    {
        final String       name;
        final int          priority;
        final boolean      initResult;
        final List<String> lines = new ArrayList<>();
        int                inits = 0;

        RecordingLogger(String name, int priority, boolean initResult)
            {
            this.name = name;
            this.priority = priority;
            this.initResult = initResult;
            }

        private void rec(String level, String msg) { lines.add(level+" "+msg); }
        private void rec(String level, String msg, Throwable t) { lines.add(level+" "+msg+" !"+t.getMessage()); }
        private void rec(String level, String format, Object[] args) { lines.add(level+" "+format+" "+Arrays.toString(args)); }

        @Override public String getServiceModuleName() { return name; }
        @Override public int getServiceModulePriority() { return priority; }
        @Override public boolean init(FactorySettings settings) { inits++; return initResult; }
        @Override public void exit() { }
        @Override public void error(String msg) { rec("ERROR", msg); }
        @Override public void error(String msg, Throwable t) { rec("ERROR", msg, t); }
        @Override public void error(String format, Object... arguments) { rec("ERROR", format, arguments); }
        @Override public void warn(String msg) { rec("WARN", msg); }
        @Override public void warn(String msg, Throwable t) { rec("WARN", msg, t); }
        @Override public void warn(String format, Object... arguments) { rec("WARN", format, arguments); }
        @Override public void info(String msg) { rec("INFO", msg); }
        @Override public void info(String msg, Throwable t) { rec("INFO", msg, t); }
        @Override public void info(String format, Object... arguments) { rec("INFO", format, arguments); }
        @Override public void debug(String msg) { rec("DEBUG", msg); }
        @Override public void debug(String msg, Throwable t) { rec("DEBUG", msg, t); }
        @Override public void debug(String format, Object... arguments) { rec("DEBUG", format, arguments); }
        @Override public void trace(String msg) { rec("TRACE", msg); }
        @Override public void trace(String msg, Throwable t) { rec("TRACE", msg, t); }
        @Override public void trace(String format, Object... arguments) { rec("TRACE", format, arguments); }
        @Override public boolean isErrorEnabled() { return true; }
        @Override public boolean isWarnEnabled() { return true; }
        @Override public boolean isInfoEnabled() { return true; }
        @Override public boolean isDebugEnabled() { return true; }
        @Override public boolean isTraceEnabled() { return true; }
    }
}
//___EOF___
