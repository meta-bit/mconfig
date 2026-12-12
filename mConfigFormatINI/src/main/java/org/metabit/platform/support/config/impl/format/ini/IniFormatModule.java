package org.metabit.platform.support.config.impl.format.ini;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

/** describes this module: the INI format. */
public final class IniFormatModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("format-ini")
                .format("INI", ()->new INIFileFormat())
                .build();
        }
}
//___EOF___
