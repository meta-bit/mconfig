package org.metabit.platform.support.config.impl.logging;

import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;

/**
 * log-to-/dev/null instance: no output at all.
 */
public class NullLogging implements ConfigLoggingInterface
    {
    @Override
    public final String getServiceModuleName()
        { return "null"; }

    @Override
    public int getServiceModulePriority()
        { return 0; } // lowest

    @Override
    public boolean init(FactorySettings settings)
        { return true; }

    @Override
    public void exit()
        { }

    @Override
    public void error(final String msg)
        { }

    @Override
    public void error(final String msg, final Throwable t)
        { }

    @Override
    public void error(final String format, final Object... arguments)
        { }

    @Override
    public void warn(final String msg)
        { }

    @Override
    public void warn(final String msg, final Throwable t)
        { }

    @Override
    public void warn(final String format, final Object... arguments)
        { }

    @Override
    public void info(final String msg)
        { }

    @Override
    public void info(final String msg, final Throwable t)
        { }

    @Override
    public void info(final String format, final Object... arguments)
        { }

    @Override
    public void debug(final String msg)
        { }

    @Override
    public void debug(final String msg, final Throwable t)
        { }

    @Override
    public void debug(final String format, final Object... arguments)
        { }

    @Override
    public void trace(final String msg)
        { }

    @Override
    public void trace(final String msg, final Throwable t)
        { }

    @Override
    public void trace(final String format, final Object... arguments)
        { }

    @Override
    public boolean isErrorEnabled()
        { return false; }

    @Override
    public boolean isWarnEnabled()
        { return false; }

    @Override
    public boolean isInfoEnabled()
        { return false; }

    @Override
    public boolean isDebugEnabled()
        { return false; }

    @Override
    public boolean isTraceEnabled()
        { return false; }

    // simple singleton suitable for this use.
    private static final ConfigLoggingInterface instance = new NullLogging();

    public static ConfigLoggingInterface getSingletonInstance()
        {
        return instance;
        }
    }
//___EOF___
