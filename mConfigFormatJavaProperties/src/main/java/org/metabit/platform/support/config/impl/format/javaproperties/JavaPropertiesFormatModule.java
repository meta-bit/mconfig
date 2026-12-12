package org.metabit.platform.support.config.impl.format.javaproperties;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

/** describes this module: the Java {@code .properties} format. */
public final class JavaPropertiesFormatModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("format-javaproperties")
                .format("properties", ()->new FileJavaPropertiesFormat())
                .build();
        }
}
//___EOF___
