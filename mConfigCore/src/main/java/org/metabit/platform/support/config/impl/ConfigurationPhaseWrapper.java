package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.SecretValue;
import org.metabit.platform.support.config.schema.ConfigSchema;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;

/**
 * A wrapper for Configuration that ignores getSecret calls.
 * Used during the initialization phase of secret providers to prevent circular dependencies.
 */
public class ConfigurationPhaseWrapper extends AbstractConfiguration implements Configuration
{
    private final Configuration delegate;

    public ConfigurationPhaseWrapper(Configuration delegate)
        {
        this.delegate = delegate;
        }

    @Override
    public ConfigEventList getEvents()
        {
        return delegate.getEvents();
        }

    @Override
    public java.util.List<ConfigEvent> validate()
        {
        return delegate.validate();
        }

    @Override
    public java.util.List<ConfigEntry> getEntryTrace(String fullKey, EnumSet<ConfigScope> scopes)
        {
        return delegate.getEntryTrace(fullKey, scopes);
        }

    @Override
    public ConfigLocation findWriteTarget(String fullKey, ConfigScope scope)
        {
        return delegate.findWriteTarget(fullKey, scope);
        }

    @Override
    public SecretValue getSecret(String fullKey)
            throws ConfigException
        {
        // This is the main reason for this wrapper: ignore getSecret calls during init phase
        return null;
        }

    @Override
    public ConfigWriteResult put(String fullKey, String value)
            throws ConfigException
        {
        return delegate.put(fullKey, value);
        }

    @Override
    public ConfigWriteResult put(String fullKey, Boolean value)
            throws ConfigException
        {
        return delegate.put(fullKey, value);
        }

    @Override
    public ConfigWriteResult put(String fullKey, Integer value)
            throws ConfigException
        {
        return delegate.put(fullKey, value);
        }

    @Override
    public ConfigWriteResult put(String fullKey, Long value)
            throws ConfigException
        {
        return delegate.put(fullKey, value);
        }

    @Override
    public ConfigWriteResult put(String fullKey, Double value)
            throws ConfigException
        {
        return delegate.put(fullKey, value);
        }

    @Override
    public ConfigWriteResult put(String fullKey, java.math.BigInteger value)
            throws ConfigException
        {
        return delegate.put(fullKey, value);
        }

    @Override
    public ConfigWriteResult put(String fullKey, java.math.BigDecimal value)
            throws ConfigException
        {
        return delegate.put(fullKey, value);
        }

    @Override
    public ConfigWriteResult put(String fullKey, byte[] value)
            throws ConfigException
        {
        return delegate.put(fullKey, value);
        }

    @Override
    public ConfigWriteResult put(String fullKey, List<String> value)
            throws ConfigException
        {
        return delegate.put(fullKey, value);
        }

    @Override
    public ConfigWriteResult put(String fullKey, String value, ConfigScope scope)
            throws ConfigException
        {
        return delegate.put(fullKey, value, scope);
        }

    @Override
    protected ConfigWriteResult putGeneric(String fullKey, Object value, ConfigEntryType type, ConfigScope scope)
            throws ConfigCheckedException
        {
        if (delegate instanceof AbstractConfiguration)
            { return ((AbstractConfiguration) delegate).putGeneric(fullKey, value, type, scope); }
        if (value instanceof org.metabit.platform.support.config.interfaces.SecretValue)
            { return delegate.put(fullKey, (org.metabit.platform.support.config.interfaces.SecretValue) value, scope); }
        return delegate.put(fullKey, String.valueOf(value), scope);
        }

    @Override
    public ConfigWriteResult put(String fullKey, org.metabit.platform.support.config.interfaces.SecretValue value, ConfigScope scope)
            throws ConfigException
        {
        return delegate.put(fullKey, value, scope);
        }

    @Override
    public ConfigWriteResult put(String fullKey, org.metabit.platform.support.config.interfaces.SecretValue value, EnumSet<ConfigScope> scopes)
            throws ConfigException
        {
        return delegate.put(fullKey, value, scopes);
        }

    @Override
    public ConfigWriteResult put(String fullKey, byte[] value, ConfigScope scope)
            throws ConfigException
        {
        return delegate.put(fullKey, value, scope);
        }

    @Override
    public ConfigWriteResult put(String fullKey, String value, EnumSet<ConfigScope> scopes)
            throws ConfigException
        {
        return delegate.put(fullKey, value, scopes);
        }

    @Override
    public ConfigWriteResult put(String fullKey, byte[] value, EnumSet<ConfigScope> scopes)
            throws ConfigException
        {
        return delegate.put(fullKey, value, scopes);
        }

    @Override
    public ConfigWriteResult put(String fullKey, List<String> value, EnumSet<ConfigScope> scopes)
            throws ConfigException
        {
        return delegate.put(fullKey, value, scopes);
        }

    @Override
    public ConfigWriteResult put(String fullKey, List<String> value, ConfigScope scope)
            throws ConfigException
        {
        return delegate.put(fullKey, value, scope);
        }

    @Override
    public ConfigWriteResult put(String fullKey, Integer value, ConfigScope scope)
            throws ConfigException
        {
        return delegate.put(fullKey, value, scope);
        }

    @Override
    public ConfigWriteResult put(String fullKey, Double value, ConfigScope scope)
            throws ConfigException
        {
        return delegate.put(fullKey, value, scope);
        }

    @Override
    public ConfigWriteResult put(String fullKey, BigInteger value, ConfigScope scope)
            throws ConfigException
        {
        return delegate.put(fullKey, value, scope);
        }

    @Override
    public ConfigWriteResult put(String fullKey, BigDecimal value, ConfigScope scope)
            throws ConfigException
        {
        return delegate.put(fullKey, value, scope);
        }

    @Override
    public ConfigWriteResult put(String fullKey, Long value, ConfigScope scope)
            throws ConfigException
        {
        return delegate.put(fullKey, value, scope);
        }

    @Override
    public ConfigWriteResult put(String fullKey, Long value, EnumSet<ConfigScope> scopes)
            throws ConfigException
        {
        return delegate.put(fullKey, value, scopes);
        }

    @Override
    public ConfigWriteResult put(String fullKey, Boolean value, ConfigScope scope)
            throws ConfigException
        {
        return delegate.put(fullKey, value, scope);
        }

    @Override
    public ConfigSchema getConfigSchema()
        {
        return delegate.getConfigSchema();
        }

    @Override
    public void subscribeToUpdates(Consumer<ConfigLocation> listener)
        {
        delegate.subscribeToUpdates(listener);
        }

    @Override
    public void subscribeToUpdates(String fullKey, Consumer<ConfigLocation> listener)
        {
        delegate.subscribeToUpdates(fullKey, listener);
        }

    @Override
    public void unsubscribeFromUpdates(Consumer<ConfigLocation> listener)
        {
        delegate.unsubscribeFromUpdates(listener);
        }

    @Override
    public ConfigCursor getConfigCursor()
        {
        return delegate.getConfigCursor();
        }

    @Override
    public List<ConfigLocation> getSourceLocations()
        {
        return delegate.getSourceLocations();
        }

    @Override
    public String getConfigName()
        {
        return delegate.getConfigName();
        }

    @Override
    public ConfigEntry getConfigEntryFromFullKey(String fullKey, EnumSet<ConfigScope> scopes)
        {
        return delegate.getConfigEntryFromFullKey(fullKey, scopes);
        }

    @Override
    public void setConfigSchema(ConfigSchema schema)
        {
        delegate.setConfigSchema(schema);
        }

    @Override
    public boolean isWriteable()
        {
        return delegate.isWriteable();
        }

    @Override
    public int flush()
            throws ConfigCheckedException
        {
        return delegate.flush();
        }

    @Override
    public boolean reload()
            throws ConfigCheckedException
        {
        return delegate.reload();
        }

    @Override
    public boolean isEmpty()
        {
        return delegate.isEmpty();
        }

    @Override
    public Iterator<String> getEntryKeyTreeIterator()
        {
        return delegate.getEntryKeyTreeIterator();
        }

    @Override
    public boolean isClosed()
        {
        return delegate.isClosed();
        }

    @Override
    public void close()
        {
        try
            {
            delegate.close();
            }
        catch (Exception e)
            {
            // Nothing we can do here besides logging, but we don't have a logger in this wrapper
            }
        }
}
//___EOF___
