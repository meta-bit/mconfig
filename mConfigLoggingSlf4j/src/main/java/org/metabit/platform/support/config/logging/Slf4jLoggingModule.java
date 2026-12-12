package org.metabit.platform.support.config.logging;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

/** describes this module: mConfig's own messages through SLF4J 2. */
public final class Slf4jLoggingModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("logging-slf4j")
                .logger("slf4j", ()->new Slf4j2Logger())
                .build();
        }
}
//___EOF___
