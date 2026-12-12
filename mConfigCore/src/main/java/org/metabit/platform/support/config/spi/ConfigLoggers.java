package org.metabit.platform.support.config.spi;

import org.metabit.platform.support.config.impl.logging.ConsoleLogging;
import org.metabit.platform.support.config.impl.logging.NullLogging;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;

/**
 * Loggers for modules that need one before, or without, a factory's logger.
 */
public final class ConfigLoggers
{
    private ConfigLoggers() { }

    /** @return a logger that discards everything; one shared, stateless instance. */
    public static ConfigLoggingInterface none()
        { return NullLogging.getSingletonInstance(); }

    /**
     * @return a new logger writing to the console (INFO and above), as mConfig's own console logger does; for tools
     * and for watching a test
     * @since 0.9.0
     */
    public static ConfigLoggingInterface console()
        { return new ConsoleLogging(); }
}
//___EOF___
