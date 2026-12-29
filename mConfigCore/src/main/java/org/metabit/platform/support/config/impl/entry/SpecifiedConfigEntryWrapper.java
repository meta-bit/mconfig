package org.metabit.platform.support.config.impl.entry;

import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigEntrySpecification;
import org.metabit.platform.support.config.schema.ValidationResult;
import org.metabit.platform.support.config.spi.SecretConfigEntry;
import org.metabit.platform.support.config.spi.SecretRedaction;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.Path;
import java.util.List;

/**
 * (decorator pattern)
 * a wrapper for ConfigEntry which applies a specification (e.g. from a schema)
 */
public class SpecifiedConfigEntryWrapper implements ConfigEntry
{
    private final ConfigEntry delegate;
    private final ConfigEntrySpecification specification;
    private final ValidationResult validationResult; // null: ask the delegate

    public SpecifiedConfigEntryWrapper(ConfigEntry delegate, ConfigEntrySpecification specification)
        {
        this(delegate, specification, null);
        }

    /**
     * the wrapper for an entry; for an entry holding a secret (a secret store's), one that is a secret entry itself,
     * so the secret value keeps its type and is not copied through a String (since 0.9.1). An entry secret only by
     * this schema (a value from a file) gets the plain wrapper: it holds no SecretValue; GenericConfigEntryLeaf
     * implements SecretConfigEntry but gives none unless it is secret itself.
     *
     * @param delegate         the entry
     * @param specification    its specification
     * @param validationResult outcome of the schema check, for diagnostics; null to use the delegate's
     * @return the wrapper
     */
    public static SpecifiedConfigEntryWrapper of(ConfigEntry delegate, ConfigEntrySpecification specification, ValidationResult validationResult)
        {
        if (delegate instanceof SecretConfigEntry && delegate.isSecret())
            { return new SpecifiedSecretConfigEntryWrapper((SecretConfigEntry) delegate, specification, validationResult); }
        return new SpecifiedConfigEntryWrapper(delegate, specification, validationResult);
        }

    /** @see #of(ConfigEntry, ConfigEntrySpecification, ValidationResult) */
    public static SpecifiedConfigEntryWrapper of(ConfigEntry delegate, ConfigEntrySpecification specification)
        {
        return of(delegate, specification, null);
        }

    /**
     * @param delegate         the entry
     * @param specification    its specification
     * @param validationResult outcome of the schema check, carried for diagnostics (entry trace); null to use the
     *                         delegate's
     */
    public SpecifiedConfigEntryWrapper(ConfigEntry delegate, ConfigEntrySpecification specification, ValidationResult validationResult)
        {
        this.delegate = delegate;
        this.specification = specification;
        this.validationResult = validationResult;
        }

    @Override
    public ValidationResult getValidationResult()
        { return (validationResult != null) ? validationResult : delegate.getValidationResult(); }

    /* a schema's BYTES held as bytes (a typed default, a binary registry value): Base64, the form text storages use */
    @Override
    public String getValueAsString() throws ConfigCheckedException
        {
        if (getType() == ConfigEntryType.BYTES && delegate.getStoredType() == ConfigEntryType.BYTES)
            {
            byte[] bytes = delegate.getValueAsBytes();
            return (bytes == null) ? null : java.util.Base64.getEncoder().encodeToString(bytes);
            }
        return delegate.getValueAsString();
        }
    @Override public Boolean getValueAsBoolean() throws ConfigCheckedException { return delegate.getValueAsBoolean(); }
    @Override public Integer getValueAsInteger() throws ConfigCheckedException { return delegate.getValueAsInteger(); }
    @Override public Long getValueAsLong() throws ConfigCheckedException { return delegate.getValueAsLong(); }
    @Override public Double getValueAsDouble() throws ConfigCheckedException { return delegate.getValueAsDouble(); }
    @Override public BigInteger getValueAsBigInteger() throws ConfigCheckedException { return delegate.getValueAsBigInteger(); }
    @Override public BigDecimal getValueAsBigDecimal() throws ConfigCheckedException { return delegate.getValueAsBigDecimal(); }
    /* a schema's BYTES over a text value (.properties, environment): the bytes the text stands for (since 0.9.1) */
    @Override
    public byte[] getValueAsBytes() throws ConfigCheckedException
        {
        if (getType() == ConfigEntryType.BYTES && delegate.getStoredType() == ConfigEntryType.STRING)
            { return org.metabit.platform.support.config.impl.util.ConfigIOUtil.decodeBinaryText(delegate.getValueAsString()); }
        return delegate.getValueAsBytes();
        }
    @Override public List<String> getValueAsStringList() throws ConfigCheckedException { return delegate.getValueAsStringList(); }
    @Override public URI getValueAsURI() throws ConfigCheckedException { return delegate.getValueAsURI(); }
    @Override public Path getValueAsPath() throws ConfigCheckedException { return delegate.getValueAsPath(); }
    @Override public Path getValueAsPath(FileSystem fs) throws ConfigCheckedException { return delegate.getValueAsPath(fs); }
    @Override public java.time.LocalDate getValueAsLocalDate() throws ConfigCheckedException { return delegate.getValueAsLocalDate(); }
    @Override public java.time.LocalTime getValueAsLocalTime() throws ConfigCheckedException { return delegate.getValueAsLocalTime(); }
    @Override public java.time.LocalDateTime getValueAsLocalDateTime() throws ConfigCheckedException { return delegate.getValueAsLocalDateTime(); }
    @Override public java.time.OffsetDateTime getValueAsOffsetDateTime() throws ConfigCheckedException { return delegate.getValueAsOffsetDateTime(); }
    @Override public java.time.ZonedDateTime getValueAsZonedDateTime() throws ConfigCheckedException { return delegate.getValueAsZonedDateTime(); }
    @Override public java.time.Duration getValueAsDuration() throws ConfigCheckedException { return delegate.getValueAsDuration(); }
    @Override public String getKey() { return delegate.getKey(); }
    @Override public ConfigScope getScope() { return delegate.getScope(); }
    /**
     * the schema's type (since 0.9.1); STRING if the schema entry has none. The storage's type for an entry that
     * failed its schema check: its value need not fit the schema's type.
     */
    @Override
    public ConfigEntryType getType()
        {
        ValidationResult result = getValidationResult();
        if (result != null && !result.isValid())
            { return delegate.getStoredType(); }
        ConfigEntryType declared = specification.getType();
        return (declared != null) ? declared : ConfigEntryType.STRING;
        }

    @Override public ConfigEntryType getStoredType() { return delegate.getStoredType(); }
    @Deprecated @Override public ConfigEntryType getStorageType() { return getStoredType(); }
    @Override public ConfigLocation getLocation() { return delegate.getLocation(); }
    @Override public URI getURI() { return delegate.getURI(); }
    @Override public ConfigEntrySpecification getSpecification() throws ConfigCheckedException { return specification; }
    @Override public boolean isSecret() { return specification.isSecret() || delegate.isSecret(); }

    @Override
    public void putString(String value) throws ConfigCheckedException
        {
        delegate.putString(value);
        }

    @Override
    public void putValue(Object value, ConfigEntryType valueType) throws ConfigCheckedException
        {
        delegate.putValue(value, valueType);
        }

    @Override
    public String toString()
        {
        if (isSecret())
            {
            return delegate.getClass().getSimpleName() + "{key='" + getKey() + "', value='" + SecretRedaction.REDACTED + "', scope=" + getScope() + "}";
            }
        return delegate.toString();
        }
}
//___EOF___
