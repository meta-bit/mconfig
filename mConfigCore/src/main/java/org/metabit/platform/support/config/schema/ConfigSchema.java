package org.metabit.platform.support.config.schema;

import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigEntryType;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.DefaultsSink;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.ConfigEntry;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * a specification for a configuration.
 * fields to expect,
 * - by which name
 * - which type
 * - optional restrictions for acceptable values
 * - default value
 * - description text (or description ID, for documentation lookups)
 * - flags, e.g. "mandatory/optional", "secret", "hidden"
 * - scopes for which this entry is valid
 * - ...
 * 
 * @version $Id: $Id
 */
public interface ConfigSchema
{

    /**
     * check config entry for validity based on this Scheme.
     *
     * @param fullKey the (full) key
     * @param entry the config entry, including value.
     * @return true if it passes the test as valid, false if not;
     * threw ConfigException if the entry is inconsistent or other severe issues arise. Not to be used for invalid data.
     */
    boolean checkConfigEntryValidity(final String fullKey, final ConfigEntry entry);

    /**
     * check a config entry against this schema, with the reason if it fails.
     * <p>
     * The default implementation calls {@link #checkConfigEntryValidity(String, ConfigEntry)} and so cannot tell
     * the reason; implementations that can, override this method and let the boolean variant delegate to it.
     *
     * @param fullKey the (full) key
     * @param entry   the config entry, including value.
     * @return {@link ValidationResult#VALID}, or the reason and rule of the failure. Never null.
     * @since 0.9.0
     */
    default ValidationResult validateConfigEntry(final String fullKey, final ConfigEntry entry)
        {
        if (checkConfigEntryValidity(fullKey, entry))
            { return ValidationResult.VALID; }
        return ValidationResult.invalid(ValidationResult.Reason.UNSPECIFIED, getSpecification(fullKey).getValueLimitations());
        }

    /**
     * add Scheme entries in a single-string format, described thus:
     * INVALID NEEDS REPHRASING KEY ";" DESCRIPTION ";" TYPE ("(" DEFAULT_VALUE ")"){0,1} (, VALIDITY_Scheme)* (";" (FLAG )+)*
     * in detail:
     * KEY is the mandatory string, full hierarchical key within the Configuration. For flat configs, that's the name.
     * <p/>
     * TYPE: see `ConfigEntryType` enum (case insensitive)
     * type is case insensitive.
     * <p/>
     * VALIDITY_Scheme is a pattern, format depending on type
     * ** none for boolean yet; may add more variants beyond true/false, 1/0, yes/no in the future.
     * ** for INTEGER, LOWEST_VALUE "-" HIGHEST_VALUE both may start with a "-" for negative values.
     * ** special ranges here named "uint8", "uint16", "uint32", "uint64" for unsigned,
     *    "int7", "int15", "int31", "int63" for signed integers.
     * ** for REAL, planned: LOWEST_VALUE "-" HIGHEST_VALUE (complex syntax).
     * ** for STRING, this is a Java RegExp.
     * ** for STRINGS, the same; it's expected to match *all* entries which are to be considered valid.
     * <p/>
     * DEFAULT_VALUE is what you provide; it may be checked automatically against the VALIDITY_Scheme.
     * <p/>
     * FLAG is an identifier for further checks. Defined flags so far:
     * ** MANDATORY - if this value is not set, neither in DEFAULT_VALUE nor any other config,
     * then the simplified Configuration access will throw an exception on first reading.
     * <p/>
     * DESCRIPTION is a text, reference or whatever to describe the Scheme entry. May contain whitespace and all.
     * <p/>
     *
     * test; integer (0-99), default 1, optional; just a test value.
     *
     * @param format1 string formatted Scheme entry; see above for format description.
     * @throws org.metabit.platform.support.config.ConfigCheckedException
     * -- INVALID_DEFAULT if the DEFAULT_VALUE provided does not match with the VALIDITY_Scheme
     */
    void addSchemaEntry(final String format1) throws ConfigCheckedException;

    /**
     * <p>addSchemaEntry.</p>
     *
     * @param fullKey the hierarchical key; for flat Configurations, the name.
     * @param type type of the entry.
     * @param validitySchema schema to check by. may be null or empty, meaning no checks are performed.
     * @param defaultValue default value. may be null.
     * @param description description. may be empty.
     * @param flags flags. null for defaults
     * @param scopes scopes for which the entry is valid. null for defaults.
     * @throws org.metabit.platform.support.config.ConfigCheckedException on format or logic errors
     */
    void addSchemaEntry(final String fullKey, ConfigEntryType type, final String validitySchema, final Object defaultValue /* or String?*/, final String description, EnumSet<ConfigEntry.ConfigEntryFlags> flags, EnumSet<ConfigScope> scopes) throws
            ConfigCheckedException;

    /**
     * <p>addSchemaEntry.</p>
     *
     * @param entry a {@link ConfigSchemaEntry} object
     */
    void addSchemaEntry(ConfigSchemaEntry entry);

    /**
     * not called by mConfig. A schema is data, independent of the factory using it; the factory's settings
     * (SCHEMA_STRICT_MODE) are applied by the configuration.
     *
     * @param ctx the factory's context
     * @deprecated never called; does nothing (since 0.9.1). Removed in 0.9.10.
     */
    @Deprecated
    default void init(ConfigFactoryContext ctx) { }

    /**
     * internal function: set the default layer with the defaults found in the scheme.
     *
     * @param defaultLayer where to put the defaults
     */
    void transferDefaults(DefaultsSink defaultLayer);

    /**
     * <p>getEntryKeys.</p>
     *
     * @return a {@link java.util.Set} object
     */
    Set<String> getEntryKeys();

    /**
     * get the specification for a given key.
     * <p>
     * Never returns null: for a key this schema does not define, the result is
     * {@link NullConfigEntrySpecification#INSTANCE}, which accepts any value.
     * To check whether a key is defined, use {@code getEntryKeys().contains(fullKey)}.
     * (Up to 0.8.14, some implementations returned null for undefined keys.)
     *
     * @param fullKey the key to look up
     * @return the specification; {@link NullConfigEntrySpecification#INSTANCE} if none is defined in this schema.
     */
    org.metabit.platform.support.config.interfaces.ConfigEntrySpecification getSpecification(String fullKey);

    /**
     * Check if this schema is a permissive "null" schema that doesn't define any specific constraints.
     *
     * @return true if this is a permissive schema, false otherwise.
     */
    default boolean isNullSchema()
        {
        return false;
        }

    /**
     * Get the version of this schema.
     *
     * @return the version string (SemVer), or null if not versioned.
     */
    default String getVersion()
        {
        return null;
        }

    /**
     * Check if this schema is compatible with the given version.
     *
     * @param version the version to check compatibility against.
     * @return true if compatible, false otherwise.
     */
    default boolean isCompatible(String version)
        {
        return true;
        }

    /**
     * Convert this schema to its JSON representation.
     *
     * @param name the name of the configuration
     * @param filterHidden if true, entries marked as HIDDEN are omitted.
     * @param sanitizeSecrets if true, DEFAULT values for SECRET entries are omitted.
     * @return the JSON string.
     */
    default String toJSON(String name, boolean filterHidden, boolean sanitizeSecrets)
        {
        return null;
        }

    //------------------------------------------------------------------------------------------------------------------
    // java 11 doesn't need the class statics workaround anymore.
    // may have to reactivate for legacy support.
    /**
     * parse schemas with the first schema factory that accepts the JSON.
     * <p>
     * If none does, the refusal thrown is the last checked one (a factory saying why it refuses the schema); without
     * one, the last runtime exception is the cause, so a parser defect is not mistaken for "wrong format". The other
     * refusals are attached as suppressed exceptions (since 0.9.1; before, runtime exceptions were dropped).
     *
     * @param jsonFormattedConfigSchema the schema JSON
     * @param ctx                       the factory's context
     * @return the schemas, by configuration name ("" for a schema that names none)
     * @throws ConfigCheckedException if no schema factory accepts the JSON
     */
    static Map<String, ConfigSchema> fromJSON(final String jsonFormattedConfigSchema, ConfigFactoryContext ctx)
            throws ConfigCheckedException {
        java.util.List<ConfigSchemaFactory> factories = org.metabit.platform.support.config.impl.ModuleContributions.createAll(
                org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor.ContributionKind.SCHEMA_FACTORY, ConfigSchemaFactory.class, ctx.getClassLoader());
        org.metabit.platform.support.config.interfaces.ConfigLoggingInterface logger = ctx.getLogger();
        java.util.List<Exception> refusals = new java.util.ArrayList<>(2);
        ConfigCheckedException lastChecked = null;
        RuntimeException lastRuntime = null;
        for (ConfigSchemaFactory factory : factories) {
            try {
                return factory.createSchemasFromJSON(jsonFormattedConfigSchema, ctx);
            } catch (ConfigCheckedException e) {
                lastChecked = e;
                refusals.add(e);
            } catch (RuntimeException e) {
                lastRuntime = e;
                refusals.add(e);
            }
            // the type only: a parser's message may quote the schema, which may hold a secret's DEFAULT
            if (logger != null)
                logger.debug("schema factory "+factory.getClass().getName()+" did not accept the JSON: "+refusals.get(refusals.size()-1).getClass().getName());
        }
        ConfigCheckedException thrown;
        Exception inside; // the refusal already contained in what is thrown
        if (lastChecked != null) {
            thrown = lastChecked;
            inside = lastChecked;
        } else if (lastRuntime != null) {
            thrown = new ConfigCheckedException(new IllegalArgumentException("no schema factory could parse the JSON ("
                    +factories.size()+" tried); the cause is the last one's refusal", lastRuntime));
            inside = lastRuntime;
        } else {
            throw new ConfigCheckedException(new IllegalStateException("No ConfigSchemaFactory found that can parse the provided JSON: none is available (mConfigSchema missing?)"));
        }
        for (Exception refusal : refusals) {
            if (refusal != inside)
                thrown.addSuppressed(refusal);
        }
        throw thrown;
    }

    static ConfigSchema fromSchemaEntries(Set<ConfigSchemaEntry> entries) throws ConfigCheckedException {
        try {
            return ConfigSchemaFactory.create().createSchemaFromEntries(entries);
        } catch (UnsupportedOperationException e) {
            throw new ConfigCheckedException(new RuntimeException("Schema creation from entries is available in mConfigSchema module.", e));
        }
    }



}
//___EOF___
