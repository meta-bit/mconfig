package org.metabit.platform.support.config.impl.format.toml;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

/** describes this module: the TOML format, without external dependencies. */
public final class TomlFormatModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("format-toml")
                .format("TOML", ()->new TOMLFileFormat())
                .build();
        }
}
//___EOF___
