package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.impl.util.ConfigIOUtil;
import org.metabit.platform.support.config.spi.BasicSecretValue;
import org.metabit.platform.support.config.spi.SecretConfigEntry;
import org.metabit.platform.support.config.interfaces.ConfigEntrySpecification;
import org.metabit.platform.support.config.interfaces.SecretType;
import org.metabit.platform.support.config.interfaces.SecretValue;
import org.metabit.platform.support.config.schema.ConfigSchema;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;

/**
 * Common base class for Configuration implementations.
 * Handles type conversions and default implementations for type-safe getters and setters.
 */
public abstract class AbstractConfiguration implements Configuration
{
    protected boolean exceptionOnNullFlag = false;

    protected AbstractConfiguration()
        {
        }

    private <T> T getTyped(String fullKey, TypedGetter<T> getter)
            throws ConfigException
        {
        try
            {
            ConfigEntry entry = getEntryWithExceptionCheck(fullKey);
            return (entry != null) ? getter.get(entry) : null;
            }
        catch (ConfigCheckedException e)
            {
            // a conversion failure keeps its reason; the value is not put into the message, it may be a secret.
            if (e.getReason() == ConfigCheckedException.ConfigExceptionReason.CONVERSION_FAILURE)
                { throw new ConfigException(ConfigException.ConfigExceptionReason.CONVERSION_FAILURE, "the value of key \""+fullKey+"\" cannot be converted to the requested type"); }
            throw new ConfigException(e);
            }
        }

    private interface TypedGetter<T>
        {
        T get(ConfigEntry entry) throws ConfigCheckedException;
        }

    @Override
    public String getString(String fullKey) throws ConfigException
        { return getTyped(fullKey, ConfigEntry::getValueAsString); }

    @Override
    public Boolean getBoolean(String fullKey) throws ConfigException
        { return getTyped(fullKey, ConfigEntry::getValueAsBoolean); }

    @Override
    public Integer getInteger(String fullKey) throws ConfigException
        { return getTyped(fullKey, ConfigEntry::getValueAsInteger); }

    @Override
    public Long getLong(String fullKey) throws ConfigException
        { return getTyped(fullKey, ConfigEntry::getValueAsLong); }

    @Override
    public Double getDouble(String fullKey) throws ConfigException
        { return getTyped(fullKey, ConfigEntry::getValueAsDouble); }

    @Override
    public BigInteger getBigInteger(String fullKey) throws ConfigException
        { return getTyped(fullKey, ConfigEntry::getValueAsBigInteger); }

    @Override
    public BigDecimal getBigDecimal(String fullKey) throws ConfigException
        { return getTyped(fullKey, ConfigEntry::getValueAsBigDecimal); }

    @Override
    public List<String> getListOfStrings(String fullKey) throws ConfigException
        { return getTyped(fullKey, ConfigEntry::getValueAsStringList); }

    @Override
    public SecretValue getSecret(String fullKey) throws ConfigException
        {
        try
            {
            ConfigEntry entry = getEntryWithExceptionCheck(fullKey);
            if (entry == null) return null;
            if (entry instanceof SecretConfigEntry)
                {
                return ((SecretConfigEntry) entry).getSecretValue();
                }
            if (entry.isSecret())
                {
                byte[] bytes = entry.getValueAsBytes();
                return new BasicSecretValue(bytes, SecretType.PLAIN_TEXT);
                }
            return null;
            }
        catch (ConfigCheckedException e)
            {
            throw new ConfigException(e);
            }
        }

    @Override
    public byte[] getBytes(String fullKey)
            throws ConfigException
        {
        try
            {
            ConfigEntry entry = getEntryWithExceptionCheck(fullKey);
            if (entry == null)
                {
                return null;
                }
            switch (entry.getType())
                {
                case BYTES:
                    return entry.getValueAsBytes();
                case STRING:
                    return ConfigIOUtil.decodeBinaryText(entry.getValueAsString());
                default:
                    throw new ConfigException(ConfigException.ConfigExceptionReason.CONVERSION_FAILURE);
                }
            }
        catch (ConfigCheckedException ccex)
            {
            throw new ConfigException(ccex);
            }
        }

    /**
     * look up an entry for the typed getters; with {@link ConfigFeature#EXCEPTION_ON_MISSING_ENTRY}, throw if none.
     * Implementations that know why nothing was found (a rejected value) override this to report it.
     *
     * @param fullKey the key
     * @return the entry, or null if none and no exception is wanted.
     * @throws ConfigCheckedException on read errors
     */
    protected ConfigEntry getEntryWithExceptionCheck(String fullKey)
            throws ConfigCheckedException
        {
        ConfigEntry entry = getConfigEntryFromFullKey(fullKey, EnumSet.allOf(ConfigScope.class));
        if (entry == null && exceptionOnNullFlag)
            {
            throw new ConfigException(ConfigException.ConfigExceptionReason.NO_MATCHING_ENTRY);
            }
        return entry;
        }

    private ConfigWriteResult putTyped(String fullKey, Object value, ConfigEntryType type, ConfigScope scope)
            throws ConfigException
        {
        try
            {
            return putGeneric(fullKey, value, type, scope);
            }
        catch (ConfigCheckedException e)
            {
            throw new ConfigException(e);
            }
        }

    @Override
    public ConfigWriteResult put(String fullKey, String value, ConfigScope scope) throws ConfigException
        { return putTyped(fullKey, value, ConfigEntryType.STRING, scope); }

    @Override
    public ConfigWriteResult put(String fullKey, Boolean value, ConfigScope scope) throws ConfigException
        { return putTyped(fullKey, value, ConfigEntryType.BOOLEAN, scope); }

    @Override
    public ConfigWriteResult put(String fullKey, Integer value, ConfigScope scope) throws ConfigException
        { return putTyped(fullKey, value, ConfigEntryType.NUMBER, scope); }

    @Override
    public ConfigWriteResult put(String fullKey, Long value, ConfigScope scope) throws ConfigException
        { return putTyped(fullKey, value, ConfigEntryType.NUMBER, scope); }

    @Override
    public ConfigWriteResult put(String fullKey, Double value, ConfigScope scope) throws ConfigException
        { return putTyped(fullKey, value, ConfigEntryType.NUMBER, scope); }

    @Override
    public ConfigWriteResult put(String fullKey, BigInteger value, ConfigScope scope) throws ConfigException
        { return putTyped(fullKey, value, ConfigEntryType.NUMBER, scope); }

    @Override
    public ConfigWriteResult put(String fullKey, BigDecimal value, ConfigScope scope) throws ConfigException
        { return putTyped(fullKey, value, ConfigEntryType.NUMBER, scope); }

    @Override
    public ConfigWriteResult put(String fullKey, byte[] value, ConfigScope scope) throws ConfigException
        { return putTyped(fullKey, value, ConfigEntryType.BYTES, scope); }

    @Override
    public ConfigWriteResult put(String fullKey, List<String> value, ConfigScope scope) throws ConfigException
        { return putTyped(fullKey, value, ConfigEntryType.MULTIPLE_STRINGS, scope); }

    @Override
    public ConfigWriteResult put(String fullKey, String value, EnumSet<ConfigScope> scopes) throws ConfigException
        { return putWithScopes(fullKey, value, ConfigEntryType.STRING, scopes); }

    @Override
    public ConfigWriteResult put(String fullKey, Boolean value, EnumSet<ConfigScope> scopes) throws ConfigException
        { return putWithScopes(fullKey, value, ConfigEntryType.BOOLEAN, scopes); }

    @Override
    public ConfigWriteResult put(String fullKey, Integer value, EnumSet<ConfigScope> scopes) throws ConfigException
        { return putWithScopes(fullKey, value, ConfigEntryType.NUMBER, scopes); }

    @Override
    public ConfigWriteResult put(String fullKey, Long value, EnumSet<ConfigScope> scopes) throws ConfigException
        { return putWithScopes(fullKey, value, ConfigEntryType.NUMBER, scopes); }

    @Override
    public ConfigWriteResult put(String fullKey, Double value, EnumSet<ConfigScope> scopes) throws ConfigException
        { return putWithScopes(fullKey, value, ConfigEntryType.NUMBER, scopes); }

    @Override
    public ConfigWriteResult put(String fullKey, BigInteger value, EnumSet<ConfigScope> scopes) throws ConfigException
        { return putWithScopes(fullKey, value, ConfigEntryType.NUMBER, scopes); }

    @Override
    public ConfigWriteResult put(String fullKey, BigDecimal value, EnumSet<ConfigScope> scopes) throws ConfigException
        { return putWithScopes(fullKey, value, ConfigEntryType.NUMBER, scopes); }

    @Override
    public ConfigWriteResult put(String fullKey, byte[] value, EnumSet<ConfigScope> scopes) throws ConfigException
        { return putWithScopes(fullKey, value, ConfigEntryType.BYTES, scopes); }

    @Override
    public ConfigWriteResult put(String fullKey, List<String> value, EnumSet<ConfigScope> scopes) throws ConfigException
        { return putWithScopes(fullKey, value, ConfigEntryType.MULTIPLE_STRINGS, scopes); }

    /** secret by source: copied where the entry is created ({@code ConfigEntryFactory}), since 0.9.2 */
    @Override
    public ConfigWriteResult put(String fullKey, SecretValue value, ConfigScope scope) throws ConfigException
        { return putTyped(fullKey, value, entryTypeOf(value), scope); }

    @Override
    public ConfigWriteResult put(String fullKey, SecretValue value, EnumSet<ConfigScope> scopes) throws ConfigException
        { return putWithScopes(fullKey, value, entryTypeOf(value), scopes); }

    /**
     * the entry type a secret value is held as: {@code STRING} for text secrets ({@code PLAIN_TEXT},
     * {@code HASHED_TEXT}), {@code BYTES} for the binary ones, as {@code SecretConfigEntryLeaf.getType()} reports it.
     *
     * @param value the secret value; null gives {@code STRING}
     * @return the entry type
     */
    static ConfigEntryType entryTypeOf(SecretValue value)
        {
        if (value == null || value.getType() == null)
            { return ConfigEntryType.STRING; }
        switch (value.getType())
            {
            case PLAIN_TEXT:
            case HASHED_TEXT:
                return ConfigEntryType.STRING;
            default:
                return ConfigEntryType.BYTES;
            }
        }

    private ConfigWriteResult putWithScopes(String fullKey, Object value, ConfigEntryType type, EnumSet<ConfigScope> scopes)
            throws ConfigException
        {
        // no scope = nowhere to write; was ignored silently before 0.9.1, when put() returned nothing
        if (scopes == null || scopes.isEmpty())
            { throw new ConfigException(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID); }

        // Find the best (highest priority) scope among those provided.
        // Priority is determined by the ordinal - higher ordinal means higher priority.
        ConfigScope best = null;
        for (ConfigScope s : scopes)
            {
            if (best == null || s.ordinal() > best.ordinal())
                {
                best = s;
                }
            }
        
        return putTyped(fullKey, value, type, best);
        }

    /**
     * the one write path of an implementation.
     *
     * @return what was written where; never null (failures throw)
     */
    protected abstract ConfigWriteResult putGeneric(String fullKey, Object value, ConfigEntryType type, ConfigScope scope)
            throws ConfigCheckedException;

    private ConfigWriteResult putWithPreferredScope(String fullKey, Object value, ConfigEntryType type)
            throws ConfigException
        {
        ConfigSchema schema = getConfigSchema();
        ConfigScope preferred = null;
        if (schema != null)
            {
            ConfigEntrySpecification spec = schema.getSpecification(fullKey);
            if (spec != null) preferred = spec.getWriteScope();
            }

        if (preferred != null)
            { return putTyped(fullKey, value, type, preferred); }
        return putWithScopes(fullKey, value, type, EnumSet.allOf(ConfigScope.class));
        }

    @Override
    public ConfigWriteResult put(String fullKey, String value) throws ConfigException
        { return putWithPreferredScope(fullKey, value, ConfigEntryType.STRING); }

    @Override
    public ConfigWriteResult put(String fullKey, Boolean value) throws ConfigException
        { return putWithPreferredScope(fullKey, value, ConfigEntryType.BOOLEAN); }

    @Override
    public ConfigWriteResult put(String fullKey, Integer value) throws ConfigException
        { return putWithPreferredScope(fullKey, value, ConfigEntryType.NUMBER); }

    @Override
    public ConfigWriteResult put(String fullKey, Long value) throws ConfigException
        { return putWithPreferredScope(fullKey, value, ConfigEntryType.NUMBER); }

    @Override
    public ConfigWriteResult put(String fullKey, Double value) throws ConfigException
        { return putWithPreferredScope(fullKey, value, ConfigEntryType.NUMBER); }

    @Override
    public ConfigWriteResult put(String fullKey, BigInteger value) throws ConfigException
        { return putWithPreferredScope(fullKey, value, ConfigEntryType.NUMBER); }

    @Override
    public ConfigWriteResult put(String fullKey, BigDecimal value) throws ConfigException
        { return putWithPreferredScope(fullKey, value, ConfigEntryType.NUMBER); }

    @Override
    public ConfigWriteResult put(String fullKey, byte[] value) throws ConfigException
        { return putWithPreferredScope(fullKey, value, ConfigEntryType.BYTES); }

    @Override
    public ConfigWriteResult put(String fullKey, List<String> value) throws ConfigException
        { return putWithPreferredScope(fullKey, value, ConfigEntryType.MULTIPLE_STRINGS); }

    @Override
    public Set<String> getAllConfigurationKeysFlattened(EnumSet<ConfigScope> scopes)
        { return Collections.emptySet(); }

    @Override
    public Map<String, ConfigEntrySpecification> getAllConfigurationKeysWithSchemasFlattened(EnumSet<ConfigScope> scopes)
        { return Collections.emptyMap(); }
}
//___EOF___
