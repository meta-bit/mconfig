package org.metabit.platform.support.config.impl.format.json.jackson;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

/**
 * describes this module: JSON and JSON5, read with Jackson. Lambdas, not constructor references, so that a Jackson
 * version this JVM can't load refuses the formats, not the module description (see {@link ConfigModuleDescriptor}).
 */
public final class JsonJacksonFormatModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("format-json-jackson")
                .format("JSONwithJackson", ()->new JSONwithJacksonFormat())
                .format("JSON5withJackson", ()->new JSON5withJacksonFormat())
                .build();
        }
}
//___EOF___
