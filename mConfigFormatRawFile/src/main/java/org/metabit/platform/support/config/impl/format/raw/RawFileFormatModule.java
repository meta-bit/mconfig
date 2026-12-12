package org.metabit.platform.support.config.impl.format.raw;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

/** describes this module: whole files read as one text or binary value. */
public final class RawFileFormatModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("format-raw")
                .format("text_file", ()->new FileRawTextFormat())
                .format("binary_file", ()->new FileRawBinaryFormat())
                .build();
        }
}
//___EOF___
