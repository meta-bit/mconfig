package org.metabit.platform.support.config.impl.format.yaml.snakeyaml;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

/** describes this module: the YAML format, read with SnakeYAML. */
public final class YamlSnakeYamlFormatModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("format-yaml-snakeyaml")
                .format("YAMLwithSnakeYAML", ()->new YAMLwithSnakeYAMLFormat())
                .build();
        }
}
//___EOF___
