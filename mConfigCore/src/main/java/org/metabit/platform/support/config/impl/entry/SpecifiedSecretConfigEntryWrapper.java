package org.metabit.platform.support.config.impl.entry;

import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigEntryType;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.interfaces.ConfigEntrySpecification;
import org.metabit.platform.support.config.interfaces.SecretValue;
import org.metabit.platform.support.config.schema.ValidationResult;
import org.metabit.platform.support.config.spi.BasicSecretValue;
import org.metabit.platform.support.config.spi.SecretConfigEntry;

import java.util.Arrays;

/**
 * a schema's view of a secret entry: still a {@link SecretConfigEntry}, so {@code getSecret()} and every other check
 * for secret entries see the source's {@link SecretValue}, with its type and without a copy through a String
 * (MLIB-198; before 0.9.1 the schema wrapper hid it). Created by {@link SpecifiedConfigEntryWrapper#of}.
 */
public final class SpecifiedSecretConfigEntryWrapper extends SpecifiedConfigEntryWrapper implements SecretConfigEntry
{
    private final SecretConfigEntry secretDelegate;

    SpecifiedSecretConfigEntryWrapper(SecretConfigEntry delegate, ConfigEntrySpecification specification, ValidationResult validationResult)
        {
        super(delegate, specification, validationResult);
        this.secretDelegate = delegate;
        }

    /**
     * the source's secret value. If the schema declares BYTES over a secret held as text (Base64 or hex), the bytes the
     * text stands for, as {@link #getValueAsBytes()} gives them, with the source's secret type.
     */
    @Override
    public SecretValue getSecretValue()
        {
        SecretValue original = secretDelegate.getSecretValue();
        if (original == null || getType() != ConfigEntryType.BYTES || secretDelegate.getStorageType() != ConfigEntryType.STRING)
            { return original; }
        byte[] decoded = null;
        try
            {
            decoded = getValueAsBytes();
            return new BasicSecretValue(decoded, original.getType()); // the constructor copies
            }
        catch (ConfigCheckedException e)
            { throw new ConfigException(e); } // as getBytes() for this key fails
        finally
            {
            if (decoded != null)
                { Arrays.fill(decoded, (byte) 0); }
            }
        }
}
//___EOF___
