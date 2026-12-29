package org.metabit.platform.support.config.impl.logging;

import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;

import org.metabit.platform.support.config.spi.LogSafe;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Internal logger for mConfig that can redirect to stdout, stderr, or a file.
 */
public class InternalLogger implements ConfigLoggingInterface
{
    private int logLevel;
    private final String target;
    private OutputStream out;
    private PrintWriter writer;
    private boolean shouldClose;
    private String initProblem;
    private final DateTimeFormatter dtf = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    public InternalLogger(String target)
    {
        this.target = target;
        this.logLevel = 2; // Default to warn
    }

    @Override
    public String getServiceModuleName()
    {
        return "universal-logger";
    }

    @Override
    public int getServiceModulePriority()
    {
        return 100; // High priority when explicitly requested
    }

    @Override
    public boolean init(FactorySettings settings)
    {
        this.logLevel = settings.getInteger(ConfigFeature.LOGLEVEL_NUMBER);
        this.initProblem = null;

        try
        {
            if ("stdout".equalsIgnoreCase(target))
            {
                out = System.out;
                shouldClose = false;
            }
            else if ("stderr".equalsIgnoreCase(target))
            {
                out = System.err;
                shouldClose = false;
            }
            else if ("quiet".equalsIgnoreCase(target))
            {
                logLevel = 0;
                out = new OutputStream() { @Override public void write(int b) {} };
                shouldClose = false;
            }
            else if (target.startsWith("file:"))
            {
                Path file;
                String refusal;
                try
                {
                    file = Paths.get(target.substring(5));
                    refusal = checkFile(file);
                }
                catch (InvalidPathException e)
                {
                    file = null;
                    refusal = "not a valid path";
                }
                if (refusal != null)
                {
                    initProblem = refusal;
                    return false;
                }
                out = Files.newOutputStream(file, StandardOpenOption.CREATE, StandardOpenOption.APPEND, StandardOpenOption.WRITE);
                shouldClose = true;
                writer = new PrintWriter(out, true);
                // a relative path depends on the working directory: say where the file is, once
                info("mConfig log file "+LogSafe.text(file.toAbsolutePath().toString())+" (LOGGING_REDIRECT_TARGET "+LogSafe.text(target)+")");
                return true;
            }
            else
            {
                // Fallback to stderr
                initProblem = "not one of stdout, stderr, quiet, file:<path>; stderr is used";
                out = System.err;
                shouldClose = false;
            }
            writer = new PrintWriter(out, true);
        }
        catch (IOException e)
        {
            initProblem = "the file could not be opened: "+LogSafe.text(String.valueOf(e.getMessage()));
            return false;
        }
        return true;
    }

    /**
     * the rule for a log file, the same whichever way the target arrived (code, runtime settings, component file):
     * the write must go to a regular file. An existing target that is something else (a directory, a device, a FIFO,
     * whose opening for writing blocks until some process reads from it) is refused; a symbolic link counts as what it
     * points to. A relative path is
     * resolved against the working directory; {@link #init(FactorySettings)} logs the resolved path once at INFO.
     *
     * @param file the log file
     * @return why the file is refused; null if it is accepted
     */
    static String checkFile(Path file)
    {
        if (file.toString().isEmpty())
            return "no file name";
        if (Files.exists(file) && !Files.isRegularFile(file))
            return "it exists but is not a regular file";
        return null;
    }

    /**
     * @return why {@link #init(FactorySettings)} refused the target, or a note if it fell back to stderr; null if
     *         there is nothing to report. Holds no outside text unescaped.
     */
    public String getInitProblem()
    {
        return initProblem;
    }

    @Override
    public void exit()
    {
        if (shouldClose && out != null)
        {
            try { out.close(); } catch (IOException ignored) {}
        }
    }

    private void log(String level, String msg, Throwable t)
    {
        if (writer == null) return;
        String timestamp = LocalDateTime.now().format(dtf);
        writer.printf("%s [%s] %s%n", timestamp, level, msg);
        if (t != null)
        {
            t.printStackTrace(writer);
        }
    }

    @Override public void error(String msg) { if (isErrorEnabled()) log("ERROR", msg, null); }
    @Override public void error(String msg, Throwable t) { if (isErrorEnabled()) log("ERROR", msg, t); }
    @Override public void error(String format, Object... args) { if (isErrorEnabled()) log("ERROR", String.format(format, args), null); }
    
    @Override public void warn(String msg) { if (isWarnEnabled()) log("WARN", msg, null); }
    @Override public void warn(String msg, Throwable t) { if (isWarnEnabled()) log("WARN", msg, t); }
    @Override public void warn(String format, Object... args) { if (isWarnEnabled()) log("WARN", String.format(format, args), null); }

    @Override public void info(String msg) { if (isInfoEnabled()) log("INFO", msg, null); }
    @Override public void info(String msg, Throwable t) { if (isInfoEnabled()) log("INFO", msg, t); }
    @Override public void info(String format, Object... args) { if (isInfoEnabled()) log("INFO", String.format(format, args), null); }

    @Override public void debug(String msg) { if (isDebugEnabled()) log("DEBUG", msg, null); }
    @Override public void debug(String msg, Throwable t) { if (isDebugEnabled()) log("DEBUG", msg, t); }
    @Override public void debug(String format, Object... args) { if (isDebugEnabled()) log("DEBUG", String.format(format, args), null); }

    @Override public void trace(String msg) { if (isTraceEnabled()) log("TRACE", msg, null); }
    @Override public void trace(String msg, Throwable t) { if (isTraceEnabled()) log("TRACE", msg, t); }
    @Override public void trace(String format, Object... args) { if (isTraceEnabled()) log("TRACE", String.format(format, args), null); }

    @Override public boolean isErrorEnabled() { return logLevel >= 1; }
    @Override public boolean isWarnEnabled() { return logLevel >= 2; }
    @Override public boolean isInfoEnabled() { return logLevel >= 3; }
    @Override public boolean isDebugEnabled() { return logLevel >= 4; }
    @Override public boolean isTraceEnabled() { return logLevel >= 5; }
}
//___EOF___
