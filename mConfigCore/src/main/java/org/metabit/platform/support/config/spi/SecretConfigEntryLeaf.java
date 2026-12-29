package org.metabit.platform.support.config.spi;

import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigEntry;
import org.metabit.platform.support.config.ConfigEntryType;
import org.metabit.platform.support.config.interfaces.SecretType;
import org.metabit.platform.support.config.interfaces.SecretValue;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * a secret configuration entry: the value is held as a {@link SecretValue}. Core creates it for entries its schema marks
 * {@code SECRET}; storages whose data is secret by nature (Vault, AWS Secrets Manager, Kubernetes Secrets) and the
 * secrets adapter create it for theirs. So a secret entry is the same, with or without {@code mConfigSecrets}.
 * <p>
 * Since 0.9.0 in core ({@code config.spi}); before, {@code impl.secrets} in {@code mConfigSecrets} (MLIB-152, MLIB-170).
 * <p>
 * conversions are intentionally blocked; you either get a SecretValue object,
 * a byte[] or char[], or if you really have to, a String object.
 * ```java
 * SecretValue secret = leaf.getSecretValue();
 * try
 *   {
 *   // use the secret value here, e.g.
 *   char[] password = leaf.getValueAsChars();
 *   // ...
 *   }
 * finally
 *   { // Call erase on the container to wipe the underlying byte array
 *   secret.erase();
 *   }
 * ```
 */
public class SecretConfigEntryLeaf extends AbstractConfigEntry implements SecretConfigEntry
{
    private SecretValue secretValue; // replaced by putValue(); the previous one is not erased, others may hold it

    /**
     * get the secret value. this is the primary function you should use,
     * and erase() the secret value when you are done with it.
     * @return the secret value.
     */
    public SecretValue getSecretValue()
        { return secretValue; }

    // -----

    /**
     * @param key         the entry's key
     * @param secretValue the value; held, not copied
     * @param meta        the entry's metadata (location, layer, specification)
     */
    public SecretConfigEntryLeaf(String key, SecretValue secretValue, ConfigEntryMetadata meta)
        {
        super(key, meta);
        if (secretValue == null)
            { throw new IllegalArgumentException("secret value missing"); }
        this.secretValue = secretValue;
        }

    /**
     * <p>getValueAsString</p>
     * be warned: using this will expose the secret value as a string, which may have security implications.
     * Try to use other methods (e.g. getValueAsChars ) which do not instantiate a String object whose lifetime is longer than
     * strictly necessary, and which cannot be effectively nulled (since they are immutable).
     * However, if you are going to use a String later on anyway, you might as well use this method.
     *
     * @throws ConfigCheckedException
     */
    @Override
    public String getValueAsString()
            throws ConfigCheckedException
        {
        // For security reasons, we might not want to allow secret values as strings in generic contexts,
        // but for PLAIN_TEXT secrets it might be necessary.
        // "special handling for security reasons", see issue details.
        // if caller explicitly requests it..
        return new String(secretValue.getValue(), StandardCharsets.UTF_8);
        }

    @Override
    public Boolean getValueAsBoolean()
            throws ConfigCheckedException
        {
        throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INVALID_USE);
        }

    @Override
    public Integer getValueAsInteger()
            throws ConfigCheckedException
        {
        throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INVALID_USE);
        }

    @Override
    public Long getValueAsLong()
            throws ConfigCheckedException
        {
        throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INVALID_USE);
        }

    @Override
    public Double getValueAsDouble()
            throws ConfigCheckedException
        {
        throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INVALID_USE);
        }

    @Override
    public BigInteger getValueAsBigInteger()
            throws ConfigCheckedException
        {
        throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INVALID_USE);
        }

    @Override
    public BigDecimal getValueAsBigDecimal()
            throws ConfigCheckedException
        {
        throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INVALID_USE);
        }

    @Override
    public byte[] getValueAsBytes()
            throws ConfigCheckedException
        { return secretValue.getValue(); }

    @Override
    public List<String> getValueAsStringList()
            throws ConfigCheckedException
        { throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INVALID_USE); }


    @Override
    public ConfigEntryType getType()
        {
        switch (secretValue.getType())
            {
            case PLAIN_TEXT:
            case HASHED_TEXT:
                return ConfigEntryType.STRING;
            case PRIVATE_KEY:
            case SYMMETRIC_KEY:
            case CERTIFICATE:
            default:
                return ConfigEntryType.BYTES;
            }
        }

    @Override
    public boolean isSecret()
        { return true; }

    @Override
    public void putString(String value)
            throws ConfigCheckedException
        { this.putValue(value, ConfigEntryType.STRING); }

    @Override
    public char[] getValueAsChars()
            throws ConfigCheckedException
        { return secretValue.getChars(); }

    @Override
    public void putValue(Object value, ConfigEntryType valueType)
            throws ConfigCheckedException
        {
        if (!getLocation().isWriteable())
            {
            throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE);
            }
        // the new value stays a secret: held as a SecretValue like the old one (before 0.9.0 it was dropped, and the
        // old value written back)
        if (value instanceof SecretValue)
            {
            this.secretValue = ConfigEntryFactory.copyOf((SecretValue) value); // the caller keeps its object (since 0.9.2)
            }
        else if (value instanceof byte[])
            {
            this.secretValue = new BasicSecretValue((byte[]) value, SecretType.SYMMETRIC_KEY); // copied
            }
        else if (value instanceof char[])
            {
            byte[] bytes = new String((char[]) value).getBytes(StandardCharsets.UTF_8);
            this.secretValue = new BasicSecretValue(bytes, SecretType.PLAIN_TEXT);
            java.util.Arrays.fill(bytes, (byte) 0); // the constructor copied it
            }
        else if (value != null)
            {
            byte[] bytes = String.valueOf(value).getBytes(StandardCharsets.UTF_8);
            this.secretValue = new BasicSecretValue(bytes, SecretType.PLAIN_TEXT);
            java.util.Arrays.fill(bytes, (byte) 0);
            }
        else
            {
            throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INVALID_USE);
            }
        this.writeBack();
        }



    /**
     * the entry a layer that keeps its entries (in memory) hands out: for a secret entry of this class, a copy holding
     * its own copy of the secret value, so a reader's {@code erase()} after {@code getSecret()} leaves the stored value
     * intact, as with storages that create entries anew on every read; any other entry as it is. A write through the
     * copy replaces the stored entry ({@code writeBack()} stores the entry written). The copied value has the bytes
     * and the secret type of the original, not its metadata.
     *
     * @param stored the entry as the layer keeps it; may be null
     * @return the entry to hand out
     * @since 0.9.1
     */
    public static ConfigEntry forReader(ConfigEntry stored)
        {
        if (stored == null || stored.getClass() != SecretConfigEntryLeaf.class) // subclasses may add behaviour a copy loses
            { return stored; }
        SecretConfigEntryLeaf leaf = (SecretConfigEntryLeaf) stored;
        SecretValue value = leaf.secretValue;
        return new SecretConfigEntryLeaf(leaf.key, new BasicSecretValue(value.getValue(), value.getType()), leaf.meta); // the constructor copies
        }

    @Override
    public String toString()
        {
        return "SecretConfigEntryLeaf{key='"+key+"', type="+secretValue.getType()+", value="+SecretRedaction.REDACTED+"}";
        }
}
//___EOF___
