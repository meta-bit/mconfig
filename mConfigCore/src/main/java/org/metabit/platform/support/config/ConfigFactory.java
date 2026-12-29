package org.metabit.platform.support.config;

import org.metabit.platform.support.config.schema.ConfigSchema;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;

/**
 * <p>ConfigFactory interface.</p>
 */
public interface ConfigFactory extends AutoCloseable
{
    /**
     * explicit shutdown.
     * Since we have no reliable deterministic destructor in Java,
     * we need to provide a different way to explicitly close the handles opened,
     * and so on.
     * <p>
     * after calling this, the ConfigFactory instance becomes invalid.
     */
    void close();


    /**
     * Scans all candidate search locations (as returned by {@link #getSearchList()}) and discovers
     * configuration files and sources that currently exist across all registered storage backends.
     * <p>
     * Unlike {@link #getSearchList()} which provides the static candidate search path including
     * non-existent directories, this method actively inspects storage targets and returns metadata
     * (name, format, scope, location) for configurations that are present and available to be loaded.
     *
     * @return a set of {@link ConfigDiscoveryInfo} representing all currently available configurations.
     * @see #getSearchList()
     * @see #getConfig(String)
     * @see Configuration#getSourceLocations()
     */
    java.util.Set<ConfigDiscoveryInfo> listAvailableConfigurations();


    /// get a configuration instance for reading.
    ///
    /// @param configName name to look up by. (special value: null returns an empty Configuration, intentionally.)
    /// @return configuration handle.
    ///
    /// @throws org.metabit.platform.support.config.ConfigException if no such configuration was found (including fallbacks and defaults).
    ///
    ///                                                                                                                         We intentionally use ConfigException (a runtime exception) instead of ConfigCheckedException,
    ///                                                                                                                         because we want to avoid unnecessary overhead of checked exceptions for common use cases.
    ///                                                                                                                         Checks are handled at initialization time, defaults and fallbacks exist;
    ///                                                                                                                         anything severe enough to be left here is indeed a runtime error.
    ///                                                                                                                         Please use the default and schema mechanisms.
    Configuration getConfig(final String configName)
            throws ConfigException;

    /**
     * info: where will this ConfigFactory search for configurations, and in which order?
     * <p>
     * Returns the ordered list of all candidate {@link ConfigLocation}s across active storage modules.
     * Candidate directories are included even if they do not exist at initialization time; storages
     * that watch their locations (such as the filesystem storage) pick up lazily created files at runtime.
     * <p>
     * To inspect only the locations that actually exist and contributed active data layers to a loaded
     * configuration instance, see {@link Configuration#getSourceLocations()}. To discover configuration
     * files that currently exist across these candidate locations, see {@link #listAvailableConfigurations()}.
     *
     * @return an ordered list of candidate {@link ConfigLocation} entries.
     * @see Configuration#getSourceLocations()
     * @see #listAvailableConfigurations()
     */
    List<ConfigLocation> getSearchList();


    /**
     * get a list of all ConfigEvents for this ConfigFactory.
     * ConfigEvents specific to a Configuration are found there.
     *
     * @return ConfigEventList
     */
    ConfigEventList getEvents();

    /**
     * check every configuration for which a schema is known, whether opened yet or not, against all its locations.
     * Same checks and same events as {@link Configuration#validate()}, for all those configurations together.
     * <p>
     * Typical use: at start-up, refuse to start while anything is rejected.
     * <pre>{@code
     * List<ConfigEvent> rejected = factory.validateAll();
     * if (!rejected.isEmpty()) { rejected.forEach(e -> log.error(e.getMessage())); System.exit(1); }
     * }</pre>
     *
     * Environments with tight memory constraints (e.g. embedded) should be carefully testing the
     * RAM consumption if they are using this, because of the amount of temporary objects created.
     *
     * @return the rejected values of all configurations with a schema; empty if all pass. Never null.
     * @throws UnsupportedOperationException if this implementation cannot validate.
     * @since 0.9.0
     */
    default List<ConfigEvent> validateAll()
        {
        throw new UnsupportedOperationException("validateAll() is not supported by "+getClass().getName());
        }

    /**
     * what mConfig found out, or was told, about its environment: host, user, operating system, and what code and
     * modules published (role, zone, ...). Fixed for the factory's lifetime.
     *
     * @return the facts, read-only; never null
     * @since 0.9.2
     */
    default ConfigFacts getFacts()
        {
        return ConfigFacts.empty();
        }

    /**
     * get configuration instance, with explicit schemas
     * <p>
     * A schema passed only here is not registered with the factory, so {@link #validateAll()} does not know it and
     * does not check this configuration against it; call {@link Configuration#validate()} on the returned instance.
     *
     * @param configName   the key/name for the configuration
     * @param configSchema the schema for the configuration - may be "null" for none.
     * @return Configuration instance. (see also Feature EXCEPTION_ON_NULL)
     * @throws org.metabit.platform.support.config.ConfigCheckedException if the Configuration could not be found.
     */
    Configuration getConfig(final String configName, final ConfigSchema configSchema)
            throws ConfigCheckedException;


    /**
     * special config instance access.
     *
     * @param configName the raw name of the configuration desired
     * @param scopes     the scopes the special config is to be used in/searched for
     * @param wanted     attributes wanted with this
     * @return a configuration matching the requested.
     *
     * @throws org.metabit.platform.support.config.ConfigCheckedException if no configuration matching the wanted parameters is found.
     */
    Configuration getConfigSpecial(final String configName, final EnumSet<ConfigScope> scopes, final Map<String,String> wanted)
            throws ConfigCheckedException;


    /**
     * add a configuration schema to the overall pool of known config schemas.
     * <p/>
     * The primary use case is for tests. Production code should place its
     * schemas in the resource folder, if it is distributed as a JAR.
     *
     * @param configName                the configuration to set this schema for
     * @param jsonFormattedConfigSchema the JSON-formatted config schema
     * @throws org.metabit.platform.support.config.ConfigCheckedException   if the string is not in a valid ConfigSchema format
     */
    void addConfigSchema(final String configName, final String jsonFormattedConfigSchema)
            throws ConfigCheckedException;

}
//___EOF___
