package org.metabit.platform.support.config.impl.format.toml.jackson;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

/** describes this module: the TOML format, read with Jackson. */
public final class TomlJacksonFormatModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("format-toml-jackson")
                .format("TOMLwithJackson", ()->new TOMLwithJacksonFormat())
                .build();
        }
}
//___EOF___
