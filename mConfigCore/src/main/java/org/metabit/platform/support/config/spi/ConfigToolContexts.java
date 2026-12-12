package org.metabit.platform.support.config.spi;

import org.metabit.platform.support.config.ConfigEventList;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.schema.repository.ConfigSchemaRepository;
import org.metabit.platform.support.config.schema.repository.DefaultConfigSchemaRepository;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Contexts for formats, schemas and storages used on their own, outside a factory: tools, converters, tests.
 * <p>
 * Such a context has the settings and logger given to it, the formats given to it (none by default), a schema
 * repository and an event list of its own, and drops change notices. Events a component records go into its
 * {@link ConfigFactoryContext#getEvents()} list, so a caller (or a test) can look at them.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.0
 */
public final class ConfigToolContexts
{
    private static final int EVENT_LIST_SIZE = 1000;

    private ConfigToolContexts() { }

    /**
     * a context with settings and a logger, and nothing else.
     *
     * @param settings the settings; null for the defaults
     * @param logger   the logger; null for {@link ConfigLoggers#none()}
     * @return a new context
     */
    public static ConfigFactoryContext standalone(FactorySettings settings, ConfigLoggingInterface logger)
        {
        return builder().settings(settings).logger(logger).build();
        }

    /** @return a builder for a context with more parts (formats, class loader) */
    public static Builder builder() { return new Builder(); }

    /** builds a standalone context; every part has a default. */
    public static final class Builder
    {
        private FactorySettings                    settings;
        private ConfigLoggingInterface             logger;
        private Map<String, ConfigFormatInterface> formats = Collections.emptyMap();
        private ClassLoader                        classLoader;

        private Builder() { }

        /** @param settings the settings; null for the defaults (no feature set) @return this builder */
        public Builder settings(FactorySettings settings) { this.settings = settings; return this; }

        /** @param logger the logger; null for {@link ConfigLoggers#none()} @return this builder */
        public Builder logger(ConfigLoggingInterface logger) { this.logger = logger; return this; }

        /** @param formats the formats by ID; copied. Default: none @return this builder */
        public Builder formats(Map<String, ConfigFormatInterface> formats)
            {
            this.formats = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(formats, "formats")));
            return this;
            }

        /** @param classLoader the class loader; null for the one of this class @return this builder */
        public Builder classLoader(ClassLoader classLoader) { this.classLoader = classLoader; return this; }

        /** @return the context */
        public ConfigFactoryContext build()
            {
            return new StandaloneContext(
                    (settings != null) ? settings : FactorySettings.of(Collections.emptyMap()),
                    (logger != null) ? logger : ConfigLoggers.none(),
                    formats,
                    (classLoader != null) ? classLoader : ConfigToolContexts.class.getClassLoader());
            }
    }

    private static final class StandaloneContext implements ConfigFactoryContext
    {
        private final FactorySettings                    settings;
        private final ConfigLoggingInterface             logger;
        private final Map<String, ConfigFormatInterface> formats;
        private final ClassLoader                        classLoader;
        private final ConfigSchemaRepository             schemaRepository = new DefaultConfigSchemaRepository();
        private final ConfigEventList                    events           = new ConfigEventList(EVENT_LIST_SIZE);

        StandaloneContext(FactorySettings settings, ConfigLoggingInterface logger, Map<String, ConfigFormatInterface> formats, ClassLoader classLoader)
            {
            this.settings = settings;
            this.logger = logger;
            this.formats = formats;
            this.classLoader = classLoader;
            }

        @Override public FactorySettings getSettings() { return settings; }
        @Override public ConfigLoggingInterface getLogger() { return logger; }
        @Override public Map<String, ConfigFormatInterface> getConfigFormats() { return formats; }
        @Override public ClassLoader getClassLoader() { return classLoader; }
        @Override public ConfigSchemaRepository getSchemaRepository() { return schemaRepository; }
        @Override public ConfigEventList getEvents() { return events; }

        /** no factory, nobody to notify. */
        @Override public void notifyLocationChanged(ConfigLocation changedLocation) { }

        @Override public String toString() { return "standalone context"; }
    }
}
//___EOF___
