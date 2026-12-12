package org.metabit.platform.support.config.impl.format.yaml.jackson;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

/** describes this module: the YAML format, read with Jackson. */
public final class YamlJacksonFormatModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("format-yaml-jackson")
                .format("YAMLwithJackson", ()->new YAMLwithJacksonFormat())
                .build();
        }
}
//___EOF___
