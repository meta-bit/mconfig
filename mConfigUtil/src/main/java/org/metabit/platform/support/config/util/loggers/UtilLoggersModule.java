package org.metabit.platform.support.config.util.loggers;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

/** describes this module's contributions: the {@code System.Logger} and stderr loggers for mConfig's own messages. */
public final class UtilLoggersModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("util")
                .logger("java-system-logger", ()->new JavaSystemLogger())
                .logger("stderr-logger", ()->new StdErrLogger())
                .build();
        }
}
//___EOF___
