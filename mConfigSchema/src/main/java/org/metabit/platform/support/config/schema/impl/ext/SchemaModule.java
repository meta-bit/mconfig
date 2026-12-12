package org.metabit.platform.support.config.schema.impl.ext;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

/** describes this module: the schema factory, which creates and parses mConfig schemas. */
public final class SchemaModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("schema")
                .schemaFactory("schema", ()->new DefaultConfigSchemaFactory())
                .build();
        }
}
//___EOF___
