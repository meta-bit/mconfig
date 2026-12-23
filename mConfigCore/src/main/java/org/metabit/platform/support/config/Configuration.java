package org.metabit.platform.support.config;

import org.metabit.platform.support.config.interfaces.BasicConfiguration;
import org.metabit.platform.support.config.interfaces.ConfigEntrySpecification;
import org.metabit.platform.support.config.interfaces.SecretValue;
import org.metabit.platform.support.config.schema.ConfigSchema;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * <p>Configuration interface.</p>
 *
 * 
 * @version $Id: $Id
 */
public interface Configuration extends BasicConfiguration
{
    /**
     * get a String entry from a config.
     *
     * @param fullKey full key to the entry; if tree structure, including full path.
     * @return String value. If there was format specific escaping, it has been un-escaped.
     * @throws org.metabit.platform.support.config.ConfigException if neither a configuration, nor a default for this could be read;
     *                         or, if the type was not matching and not convertible either.
     *                         In some cases, you may want to check the exception whether it reports a constructed/composite type.
     *                         If that happens, your key is not fully describing the entry yet.
     */
    String getString(final String fullKey)
            throws ConfigException;

    /**
     * get a Boolean entry from a config.
     * Formats for which no matching type is defined will be subject to interpretation and conversion,
     * matching typical string values to the range of the output type:
     * {@code true/false}, {@code yes/no}, {@code on/off} and {@code 1/0}, in any case, with surrounding blanks.
     * Any other value, an empty one included, is not convertible (since 0.8.17; before, as
     * {@link Boolean#parseBoolean(String)}: anything but "true" was false). That behaviour is available through
     * {@link ConfigFeature#LENIENT_BOOLEAN_CONVERSION}.
     * <br/>
     * If a schema declares the entry BOOLEAN, a value that is not convertible is skipped: the next layer, or the
     * schema default, applies. Without a schema, the first value found is used, and the exception is thrown.
     *
     * @param fullKey full key to the entry; if tree structure, including full path.
     * @return Boolean value
     * @throws org.metabit.platform.support.config.ConfigException if neither a configuration, nor a default for this could be read;
     *                         or, if the type was not matching and not convertible either (reason CONVERSION_FAILURE).
     *                         In some cases, you may want to check the exception whether it reports a constructed/composite type.
     *                         If that happens, your key is not fully describing the entry yet.
     */
    Boolean getBoolean(final String fullKey)
            throws ConfigException;

    /**
     * get an Integer entry from a config.
     * Formats for which no matching type is defined will be subject to interpretation and conversion,
     * matching typical string values to the range of the output type.
     * <br/>
     * see java.lang.Integer.parseInteger for details, decimal interpretation as default.
     *
     * @param fullKey full key to the entry; if tree structure, including full path.
     * @return String value. If there was format specific escaping, it has been un-escaped.
     * @throws org.metabit.platform.support.config.ConfigException if neither a configuration, nor a default for this could be read;
     *                         or, if the type was not matching and not convertible either.
     *                         In some cases, you may want to check the exception whether it reports a constructed/composite type.
     *                         If that happens, your key is not fully describing the entry yet.
     */
    Integer getInteger(final String fullKey)
            throws ConfigException;

    /**
     * get a Long integer entry from a config.
     * Formats for which no matching type is defined will be subject to interpretation and conversion,
     * matching typical string values to the range of the output type.
     * <br/>
     * see java.lang.Long.parseLong for details, decimal interpretation as default.
     *
     * @param fullKey full key to the entry; if tree structure, including full path.
     * @return String value. If there was format specific escaping, it has been un-escaped.
     * @throws org.metabit.platform.support.config.ConfigException if neither a configuration, nor a default for this could be read;
     *                         or, if the type was not matching and not convertible either.
     *                         In some cases, you may want to check the exception whether it reports a constructed/composite type.
     *                         If that happens, your key is not fully describing the entry yet.
     */
    Long getLong(final String fullKey)
            throws ConfigException;

    /**
     * get a Double precision floating point entry from a config.
     * Formats for which no matching type is defined will be subject to interpretation and conversion,
     * matching typical string values to the range of the output type.
     * <br/>
     * see java.lang.Double.parseDouble for details, decimal interpretation as default.
     *
     * @param fullKey full key to the entry; if tree structure, including full path.
     * @return String value. If there was format specific escaping, it has been un-escaped.
     * @throws org.metabit.platform.support.config.ConfigException if neither a configuration, nor a default for this could be read;
     *                         or, if the type was not matching and not convertible either.
     *                         In some cases, you may want to check the exception whether it reports a constructed/composite type.
     *                         If that happens, your key is not fully describing the entry yet.
     */
    Double getDouble(final String fullKey)
            throws ConfigException;

    /**
     * <p>getBigInteger.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @return a {@link java.math.BigInteger} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     */
    BigInteger getBigInteger(final String fullKey)
            throws ConfigException;

    /**
     * <p>getBigDecimal.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @return a {@link java.math.BigDecimal} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     */
    BigDecimal getBigDecimal(final String fullKey)
            throws ConfigException;



    /**
     * get an array of bytes entry from a config.
     * Formats for which no matching type is defined will be subject to interpretation and conversion,
     * matching typical string values to the range of the output type.
     * <br/>
     * strings will be converted to byte arrays, using base64 if applicable, hex as a fallback, UTF-8 as last resort.
     *
     * @param fullKey full key to the entry; if tree structure, including full path.
     * @return String value. If there was format specific escaping, it has been un-escaped.
     * @throws org.metabit.platform.support.config.ConfigException if neither a configuration, nor a default for this could be read;
     *                         or, if the type was not matching and not convertible either.
     *                         In some cases, you may want to check the exception whether it reports a constructed/composite type.
     *                         If that happens, your key is not fully describing the entry yet.
     */
    byte[] getBytes(final String fullKey)
            throws ConfigException;

    /**
     * get a List of Strings a config entry.
     * Formats for which no matching type is defined will be subject to interpretation and conversion,
     * matching typical string values to the range of the output type.
     * <br/>
     * Strings will result in a List with a single element.
     *
     * @param fullKey full key to the entry; if tree structure, including full path.
     * @return List of String
     * @throws org.metabit.platform.support.config.ConfigException if neither a configuration, nor a default for this could be read;
     *                         or, if the type was not matching and not convertible either.
     *                         In some cases, you may want to check the exception whether it reports a constructed/composite type.
     *                         If that happens, your key is not fully describing the entry yet.
     */
    List<String> getListOfStrings(final String fullKey);

    /**
     * get a SecretValue entry from a config.
     *
     * @param fullKey full key to the entry; if tree structure, including full path.
     * @return SecretValue instance.
     * @throws org.metabit.platform.support.config.ConfigException if neither a configuration, nor a default for this could be read;
     *                         or, if the type was not matching and not convertible either.
     */
    SecretValue getSecret(final String fullKey)
            throws ConfigException;

    // ---- writing interface ----
    // put as opposed to putString etc, because compiler knows the type
    // we can't do that for the gets, because you may want conversion.

    /**
     * put = write a value to a key, using the preferred scope from the schema if available.
     * <p>
     * If the schema defines a {@code WRITE_SCOPE} for this entry, that scope is used.
     * Otherwise, the library attempts to write to the most specific available scope.
     *
     * @param fullKey the full key of the entry to be written
     * @param value the value to be written. variations of the function with different types exist.
     * @throws org.metabit.platform.support.config.ConfigException  if not writable in general;
     *                          or if a parameter was invalid.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final String value) throws ConfigException;

    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.lang.Boolean} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final Boolean value) throws ConfigException;

    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.lang.Integer} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final Integer value) throws ConfigException;

    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.lang.Long} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final Long value) throws ConfigException;

    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.lang.Double} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final Double value) throws ConfigException;

    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.math.BigInteger} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final BigInteger value) throws ConfigException;

    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.math.BigDecimal} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final BigDecimal value) throws ConfigException;

    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value the value as a {@code byte[]}
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final byte[] value) throws ConfigException;

    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.util.List} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final List<String> value) throws ConfigException;

    /**
     * put = write a value to a key, single scope.
     * <p>
     * automatic creation of new configurations is controlled by settings in the CFB and ConfigFactory.
     *
     * @param fullKey the full key of the entry to be written
     * @param value the value to be written. variations of the function with different types exist.
     * @param scope the Configuration Scope this entry is to be written to.
     * @throws org.metabit.platform.support.config.ConfigException  if not writable in general;
     *                          if the entry could not be written anywhere in the specified scope,
     *                          or if a parameter was invalid.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final String value, final ConfigScope scope)  throws ConfigException;

    /**
     * put = write a value to a key, multiple scopes with fall-forward.
     * <p>
     * automatic creation of new configurations is controlled by settings in the CFB and ConfigFactory.
     *
     * @param fullKey the full key of the entry to be written
     * @param value the value to be written. variations of the function with different types exist.
     * @param scopes a set of valid scopes. If the value cannot be written to the most generic/global scope in the set,
     *               then the other scopes are attempted in succession, from the most general to the most specific.
     * @throws org.metabit.platform.support.config.ConfigException  if not writable in general;
     *                          if the entry could not be written anywhere in one the specified scopes,
     *                          or if a parameter was invalid.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final String value, final EnumSet<ConfigScope> scopes) throws ConfigException;

    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.lang.Boolean} object
     * @param scope a {@link org.metabit.platform.support.config.ConfigScope} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final Boolean value, final ConfigScope scope) throws ConfigException;
    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.lang.Boolean} object
     * @param scopes a {@link java.util.EnumSet} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final Boolean value, final EnumSet<ConfigScope> scopes) throws ConfigException;

    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.lang.Integer} object
     * @param scope a {@link org.metabit.platform.support.config.ConfigScope} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final Integer value, final ConfigScope scope) throws ConfigException;
    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.lang.Integer} object
     * @param scopes a {@link java.util.EnumSet} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final Integer value, final EnumSet<ConfigScope> scopes) throws ConfigException;
    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.lang.Long} object
     * @param scope a {@link org.metabit.platform.support.config.ConfigScope} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final Long value, final ConfigScope scope) throws ConfigException;
    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.lang.Long} object
     * @param scopes a {@link java.util.EnumSet} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final Long value, final EnumSet<ConfigScope> scopes) throws ConfigException;
    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.lang.Double} object
     * @param scope a {@link org.metabit.platform.support.config.ConfigScope} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final Double value, final ConfigScope scope) throws ConfigException;
    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.lang.Double} object
     * @param scopes a {@link java.util.EnumSet} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final Double value, final EnumSet<ConfigScope> scopes) throws ConfigException;

    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.math.BigInteger} object
     * @param scope a {@link org.metabit.platform.support.config.ConfigScope} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final BigInteger value, final ConfigScope scope) throws ConfigException;
    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.math.BigInteger} object
     * @param scopes a {@link java.util.EnumSet} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final BigInteger value, final EnumSet<ConfigScope> scopes) throws ConfigException;

    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.math.BigDecimal} object
     * @param scope a {@link org.metabit.platform.support.config.ConfigScope} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final BigDecimal value, final ConfigScope scope) throws ConfigException;
    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.math.BigDecimal} object
     * @param scopes a {@link java.util.EnumSet} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final BigDecimal value, final EnumSet<ConfigScope> scopes) throws ConfigException;

    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value the value as a {@code byte[]}
     * @param scope a {@link org.metabit.platform.support.config.ConfigScope} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final byte[] value, final ConfigScope scope) throws ConfigException;
    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value the value as a {@code byte[]}
     * @param scopes a {@link java.util.EnumSet} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final byte[] value, final EnumSet<ConfigScope> scopes) throws ConfigException;

    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.util.List} object
     * @param scope a {@link org.metabit.platform.support.config.ConfigScope} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final List<String> value, final ConfigScope scope) throws ConfigException;
    /**
     * <p>put.</p>
     *
     * @param fullKey a {@link java.lang.String} object
     * @param value a {@link java.util.List} object
     * @param scopes a {@link java.util.EnumSet} object
     * @throws org.metabit.platform.support.config.ConfigException if any.
     * @return where the value was written, and whether reads now return it (since 0.9.1)
     */
    ConfigWriteResult put(final String fullKey, final List<String> value, final EnumSet<ConfigScope> scopes) throws ConfigException;

    /**
     * get a list of all ConfigEvents for this Configuration.
     * for ConfigEvents not specific to any single Configuration, see the respective function in the {@link ConfigFactory}.
     *
     * @return ConfigEventList
     */
    ConfigEventList getEvents();

    /**
     * check every value of this configuration against its schema, in all locations, whether the key was read or not.
     * <p>
     * Meant for start-up: a misconfiguration shows up at once, not only when the key happens to be read.
     * Each rejected value gives one {@link ConfigEvent.Kind#VALUE_REJECTED} event: config name, key, scope,
     * location, reason and rule, and what is used instead. Values of confidential entries are shown as
     * {@code [REDACTED]}. Values not reported before are also logged as WARNING and recorded in the event lists,
     * as when they are read. Nothing is thrown for a rejected value, whatever {@code ON_INVALID} says.
     * <pre>{@code
     * List<ConfigEvent> rejected = config.validate();
     * if (!rejected.isEmpty()) { ... refuse to start, listing rejected ... }
     * }</pre>
     *
     * @return the rejected values; empty if all values pass. Never null.
     * @throws UnsupportedOperationException if this implementation cannot validate.
     * @see ConfigFactory#validateAll()
     * @since 0.9.0
     */
    default List<ConfigEvent> validate()
        {
        throw new UnsupportedOperationException("validate() is not supported by "+getClass().getName());
        }

    /**
     * every entry for a key, in all scopes, highest priority first: where a value comes from, and what it overrides.
     * <p>
     * For diagnostics ("where does this value come from, and why not that one?"). The first entry whose
     * {@link ConfigEntry#getValidationResult()} is valid is the one the getters return. Values the schema rejects
     * are included, with the failing result; schema defaults appear as the last entry. Nothing is reported, logged
     * or thrown for rejected values here, whatever {@code ON_INVALID} says; use {@link #validate()} for that.
     * Secret entries stay secret: read them through {@link ConfigEntry} as usual.
     *
     * @param fullKey the key
     * @return the entries, highest priority first; empty if no layer holds the key. Never null.
     * @throws UnsupportedOperationException if this implementation cannot trace.
     * @since 0.9.0
     */
    default List<ConfigEntry> getEntryTrace(final String fullKey)
        {
        return getEntryTrace(fullKey, EnumSet.allOf(ConfigScope.class));
        }

    /**
     * like {@link #getEntryTrace(String)}, limited to some scopes.
     *
     * @param fullKey the key
     * @param scopes  the scopes to look in
     * @return the entries in those scopes, highest priority first; never null
     * @throws UnsupportedOperationException if this implementation cannot trace.
     * @since 0.9.0
     */
    default List<ConfigEntry> getEntryTrace(final String fullKey, final EnumSet<ConfigScope> scopes)
        {
        throw new UnsupportedOperationException("getEntryTrace() is not supported by "+getClass().getName());
        }

    /**
     * where {@code put(fullKey, value, scope)} would write: a dry run, nothing is created or changed.
     * <p>
     * Follows the same steps as {@code put()}: the layer in that scope that holds the key; otherwise the first
     * writable layer in that scope; otherwise the search location where a new layer would be created, for example
     * a directory. In that last case the file name and format are decided only when the write happens; the result
     * is the write <i>target</i>, not the file.
     *
     * @param fullKey the key to be written
     * @param scope   the scope to write to
     * @return the target location, or null if nothing in that scope is writable
     * @throws UnsupportedOperationException if this implementation cannot tell.
     * @since 0.9.0
     */
    default ConfigLocation findWriteTarget(final String fullKey, final ConfigScope scope)
        {
        throw new UnsupportedOperationException("findWriteTarget() is not supported by "+getClass().getName());
        }

    /**
     * get the config scheme associated with this configuration.
     *
     * @return return the config scheme; or return null if this configuration hasn't any.
     */
    ConfigSchema getConfigSchema();

    /**
     * get notified when the configuration changes: once per changed layer, with that layer's location, after the
     * layer has been read anew, so reading in the listener returns the new values. Layers that appear after
     * subscribing (a file created later) notify too (since 0.9.1).
     * Note: notifications cover all scopes by default, RUNTIME included; changes are picked up by the periodic
     * update check (UPDATE_CHECK_FREQUENCY_MS) or reported by the storage. You can set the scope filter globally with
     * UPDATE_CHECK_SCOPES.
     *
     * @param listener the listener to be executed upon an update.
     */
    void subscribeToUpdates(Consumer<ConfigLocation> listener);

    /**
     * Per-entry subscriptions for changes: called with the location of each layer in which the entry's value changed,
     * appeared or disappeared, after that layer has been read anew. Use carefully, it adds overhead: while anyone is
     * subscribed, the configuration keeps a digest of each value to compare with (never the value itself).
     * @param fullKey  full key of the configuration entry to which receive update notifications for
     * @param listener the listener to be executed upon an update.
     */
    void subscribeToUpdates(final String fullKey, Consumer<ConfigLocation> listener);

    /**
     * Remove subscription for all updates where this listener might be called
     *
     * @param listener listener to unsubscribe.
     */
    void unsubscribeFromUpdates(Consumer<ConfigLocation> listener);

    /*
    Missing feature: 2D-access
    2D iterator for tree-like structures. This interface to have an an accessor (obtain, release? simple get?)
    The iterator, e.g. ConfigIterator, to contain the actual functionality.

     */
    /**
     * <p>getConfigCursor.</p>
     *
     * @return a {@link org.metabit.platform.support.config.ConfigCursor} object
     */
    ConfigCursor getConfigCursor();

    /**
     * Returns the list of active {@link ConfigLocation}s that currently exist and contributed
     * active data layers to this specific configuration instance.
     * <p>
     * Unlike {@link ConfigFactory#getSearchList()} (which lists all candidate search paths across the
     * factory, including directories that do not yet exist), this method returns only the instantiated
     * source locations from which configuration data was actually loaded for this handle.
     *
     * @return a list of active {@link ConfigLocation} entries contributing to this configuration.
     * @see ConfigFactory#getSearchList()
     * @see ConfigFactory#listAvailableConfigurations()
     */
    List<ConfigLocation> getSourceLocations();

    /**
     * Retrieves all configuration keys from all configuration layers,
     * combining them into a single set with keys flattened into a string format.
     * The method collects keys recursively from each configuration layer.
     *
     * @param scopes the scopes to retrieve keys from.
     * @return a {@link Set} containing all flattened configuration keys
     *         across all configuration layers.
     */
    Set<String> getAllConfigurationKeysFlattened(EnumSet<ConfigScope> scopes);

    /**
     * Retrieves all configuration keys from all configuration layers,
     * along with their corresponding schema entries.
     *
     * @param scopes the scopes to retrieve keys from.
     * @return a {@link Map} with flattened keys as keys and their {@link ConfigEntrySpecification} as values.
     *         Values are never null: keys without a matching schema entry map to
     *         {@link org.metabit.platform.support.config.schema.NullConfigEntrySpecification#INSTANCE}.
     *         (Up to 0.8.14, such values could be null, or such keys could be missing.)
     */
    Map<String, ConfigEntrySpecification> getAllConfigurationKeysWithSchemasFlattened(EnumSet<ConfigScope> scopes);

}

//___EOF___
