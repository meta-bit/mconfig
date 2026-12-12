package org.metabit.platform.support.config.schema.provider;

import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.schema.ConfigSchema;
import java.util.Map;

/**
 * Discovers configuration schemas: from the class path, the filesystem, or external registries.
 */
public interface ConfigSchemaProvider
{
    /**
     * discover the schemas this provider can list.
     *
     * @param ctx the factory instance context
     * @return the schemas by configuration name
     */
    Map<String, ConfigSchema> discoverSchemas(ConfigFactoryContext ctx);

    /**
     * find the schema of one configuration by its name, without listing anything. The factory asks when a
     * configuration is opened (also for a module's bootstrap read) and no schema is registered for it yet, so a
     * provider that can't list its resources (e.g. a JAR without directory entries) still serves the schema.
     *
     * @param configName the configuration name (sanitized)
     * @param ctx        the factory context
     * @return the schema, or null if this provider has none for that name
     * @since 0.9.0
     */
    default ConfigSchema findSchema(String configName, ConfigFactoryContext ctx)
        {
        return null;
        }
}
//___EOF___
