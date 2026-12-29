package org.metabit.platform.support.config;

import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;

import java.util.List;
import java.util.Map;

/**
 * entry point to using mConfig.
 * <p>
 * This builder is used to configure and build the actual ConfigFactory.
 * First, instantiate a builder;
 * second, apply all the configuration and settings the config factory is to have;
 * third, build() the ConfigFactory.
 * (fourth: use the ConfigFactory instance. @see ConfigFactory )
 */
public interface ConfigFactoryBuilder
{
    /**
     * static factory method to create a DefaultConfigFactoryBuilder.
     * @param orgOrCompany organization or company name
     * @param applicationName application name
     * @return a new ConfigFactoryBuilder instance.
     */
    static ConfigFactoryBuilder create(String orgOrCompany, String applicationName)
        {
        return new org.metabit.platform.support.config.impl.DefaultConfigFactoryBuilder(orgOrCompany, applicationName);
        }

    /**
     * static factory method to create a DefaultConfigFactoryBuilder.
     * @param orgOrCompany organization or company name
     * @param applicationName application name
     * @param subPath sub path to use, level(s) below the the application root.
     * @return a new ConfigFactoryBuilder instance.
     */
    static ConfigFactoryBuilder create(String orgOrCompany, String applicationName, String subPath)
        {
        return new org.metabit.platform.support.config.impl.DefaultConfigFactoryBuilder(orgOrCompany, applicationName, subPath);
        }

    /**
     * static factory method to create a DefaultConfigFactoryBuilder.
     * @param configFactoryParameters parameters
     * @return a new ConfigFactoryBuilder instance.
     * @throws ConfigCheckedException if parameters are invalid.
     */
    static ConfigFactoryBuilder create(Map<String, String> configFactoryParameters) throws ConfigCheckedException
        {
        return new org.metabit.platform.support.config.impl.DefaultConfigFactoryBuilder(configFactoryParameters);
        }

    /**
     * forbid test mode.
     * This gate prevents test mode from being activated.
     * <br/>
     * This method is intended for applications where test mode should
     * be restricted for security purposes, to maintain enforced configuration integrity.
     */
    static void forbidTestMode()
        {
        org.metabit.platform.support.config.impl.DefaultConfigFactoryBuilder.forbidTestMode();
        }

    /**
     * permit test mode. There are several ways test mode may be activated (e.g., via configuration parameters, environment variables, or explicit method calls).
     * See test mode in documentation.
     */
    static void permitTestMode()
        {
        org.metabit.platform.support.config.impl.DefaultConfigFactoryBuilder.permitTestMode();
        }


    /**
     * <p>build the ConfigFactory for use.</p>
     */
    ConfigFactory build() throws ConfigException;

    /**
     * activate (or deactivate) test mode for software testing.
     * a different set of default sources will be used, and modules may behave
     * differently.
     * <p>
     * This has only effect if test mode is permitted. See permitTestMode().
     *
     * @param testMode true to activate test mode, false to deactivate.
     * @return this builder for chaining
     */
    ConfigFactoryBuilder setTestMode(boolean testMode);

    /**
     * set (replace) file paths for use in test mode
     *
     * @param scopeToSetFor scope to set the test paths for.
     * @param directories   a list of directory paths on local system to be used as roots
     *                      for test config files.
     * @return this builder for chaining
     * @throws org.metabit.platform.support.config.ConfigCheckedException if the paths are inaccessible.
     */
    ConfigFactoryBuilder setTestConfigPaths(ConfigScope scopeToSetFor, List<String> directories) throws ConfigCheckedException;

    /**
     * environment variables for test mode, as a map from variable name to value.
     * In test mode, the environment-variable source ({@code mconfigsourceenvvar}) reads them on top of the real
     * environment: an entry here wins over a real variable of the same name. Whether the real environment is read
     * in test mode at all is the module's feature {@code ENVVAR_REAL_ENVIRONMENT_IN_TEST_MODE}.
     * Outside test mode, the map is ignored. Library settings ({@code MCONFIG_RUNTIME_*}) are not read from it.
     *
     * @param variables variable names and values; copied. null clears a map set before.
     * @return this builder for chaining
     * @throws org.metabit.platform.support.config.ConfigException if a name or value is null
     */
    ConfigFactoryBuilder setTestEnvironment(Map<String, String> variables) throws ConfigException;

    /**
     * set a feature.
     *
     * @param feature feature to set
     * @param i       an integer. Must match the type of the feature
     * @return the resulting ConfigFactoryBuilder
     */
    ConfigFactoryBuilder setFeature(ConfigFeature feature, Integer i);

    /**
     * Set a feature value by interface.
     * @param feature the feature
     * @param value the value
     * @param <T> value type
     * @return the builder
     */
    <T> ConfigFactoryBuilder setFeature(ConfigFeatureInterface feature, T value);

    /**
     * Set a feature value by name.
     * @param featureName the feature name
     * @param value the value
     * @return the builder
     */
    ConfigFactoryBuilder setFeature(String featureName, Object value);

    /**
     * set a feature.
     *
     * @param feature feature to set
     * @param b       a boolean. Must match the type of the feature
     * @return the resulting ConfigFactoryBuilder
     */
    ConfigFactoryBuilder setFeature(ConfigFeature feature, Boolean b);

    /**
     * set a feature.
     *
     * @param feature feature to set
     * @param s       a string. Must match the type of the feature
     * @return the resulting ConfigFactoryBuilder
     */
    ConfigFactoryBuilder setFeature(ConfigFeature feature, String s);

    /**
     * set a feature.
     *
     * @param feature feature to set
     * @param strs    a list of strings, must match the type of the feature
     * @return the resulting ConfigFactoryBuilder
     */
    ConfigFactoryBuilder setFeature(ConfigFeature feature, List<String> strs);

    /**
     * assert a fact, e.g. the host's name or the role the program fills. The value is EXPLICIT and STABLE: it wins
     * over what modules publish and what mConfig detects, and shared storages accept writes keyed by it.
     *
     * @param key   the fact's key, e.g. {@link ConfigFactKey#ROLE}
     * @param value the value; normalized for keyed locations (lower case, RFC 1123), shown as given
     * @return this builder
     * @throws IllegalArgumentException if key or value is null, or the value is empty
     * @since 0.9.2
     */
    default ConfigFactoryBuilder setFact(ConfigFactKeyInterface key, String value)
        {
        return setFact(key, value, ConfigFact.Stability.STABLE);
        }

    /**
     * assert a fact with a given stability, e.g. a host name that is known to change on redeployment
     * ({@link ConfigFact.Stability#EPHEMERAL}).
     *
     * @param key       the fact's key
     * @param value     the value
     * @param stability the stability
     * @return this builder
     * @throws IllegalArgumentException if an argument is null, or the value is empty
     * @throws UnsupportedOperationException if this builder implementation does not take facts
     * @since 0.9.2
     */
    default ConfigFactoryBuilder setFact(ConfigFactKeyInterface key, String value, ConfigFact.Stability stability)
        {
        throw new UnsupportedOperationException("setFact() is not supported by "+getClass().getName());
        }

    ConfigFactoryBuilder setSpecialFeature(ConfigFeature feature, List<Object> param) throws ConfigCheckedException;

    ConfigFactoryBuilder setSchemas(Map<String, ConfigSchema> schemas) throws ConfigCheckedException;

    /**
     * add a source: a place in a storage instance, with the scope it applies to. The factory creates the instance, or
     * shares one: specs without an instance name share when provider and all parameters are equal (credentials
     * included), so a source with the parameters of a default instance reads through that instance; named specs share
     * by name. The factory initialises the instances it creates for sources and closes them with itself; the location
     * is ranked within its scope like any other ({@code STORAGE_TYPE_PRIORITIES}, storage category); among equal
     * ranks, the source added later wins.
     * <p>
     * A source whose storage is not installed, disabled, or not active with the current settings (in test mode,
     * Vault and AWS Secrets Manager need their {@code BYPASS_TEST} feature) is left out with a log message, and so is
     * one whose new instance refuses to start. {@code build()} fails with {@link ConfigException}
     * ({@code ARGUMENT_INVALID}) if the provider rejects the spec's parameters, or if one instance name is used with
     * different parameters.
     *
     * @param source the source, usually from a module's builder
     * @return this builder
     * @throws IllegalArgumentException if source is null
     * @since 0.9.0
     */
    ConfigFactoryBuilder addSource(SourceSpec source);

    /**
     * add configuration schema(s) using JSON string.
     * Can contain single schema or array with multiple.
     * Name extracted from JSON "name" field.
     * Parsed during build using ConfigSchema.fromJSON.
     * for testing and development; not intended for regular API use.
     *
     * @param jsonSchema the JSON string defining the schema(s)
     * @return this builder for chaining
     */
    ConfigFactoryBuilder addSchemaJson(String jsonSchema);
}
//___EOF___
