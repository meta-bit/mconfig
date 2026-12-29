package org.metabit.platform.support.config.spi;

import org.metabit.platform.support.config.ConfigEntry;
import org.metabit.platform.support.config.ConfigEntryType;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.ConfigEntrySpecification;
import org.metabit.platform.support.config.interfaces.SecretType;
import org.metabit.platform.support.config.interfaces.SecretValue;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.NullConfigSchema;


/**
 * Factory for creating ConfigEntry instances based on type and schema.
 * It would be punny if this was a ConfigTree; alas, it is not.
 */
public class ConfigEntryFactory
{
    /**
     * Create a new ConfigEntry instance.
     *
     * @param fullKey the full key of the entry
     * @param value the value to be stored
     * @param type the type of the entry
     * @param schema the config schema (optional)
     * @param source the config source
     * @return the created ConfigEntry
     */
    public static ConfigEntry createEntry(String fullKey, Object value, ConfigEntryType type, ConfigSchema schema, ConfigStorageLocation source)
        {
        return createEntry(fullKey, value, type, schema, new ConfigEntryMetadata(source));
        }

    /**
     * Create a new ConfigEntry instance belonging to a layer; writing it back goes to that layer.
     *
     * @param fullKey the full key of the entry
     * @param value the value to be stored
     * @param type the type of the entry
     * @param schema the config schema (optional)
     * @param layer the layer the entry belongs to
     * @return the created ConfigEntry
     */
    public static ConfigEntry createEntryInLayer(String fullKey, Object value, ConfigEntryType type, ConfigSchema schema, ConfigLayerInterface layer)
        {
        return createEntry(fullKey, value, type, schema, ConfigEntryMetadata.ofLayer(layer));
        }

    private static ConfigEntry createEntry(String fullKey, Object value, ConfigEntryType type, ConfigSchema schema, ConfigEntryMetadata meta)
        {
        if (schema == null)
            {
            schema = NullConfigSchema.INSTANCE;
            }
        ConfigEntrySpecification spec = schema.getSpecification(fullKey);
        if (spec == null) // schema implementations predating the never-null contract
            { spec = org.metabit.platform.support.config.schema.NullConfigEntrySpecification.INSTANCE; }
        meta.setSpecification(spec);

        if (!(spec instanceof org.metabit.platform.support.config.schema.NullConfigEntrySpecification))
            {
            type = spec.getType();
            }

        // a SecretValue makes the entry secret by its source, with or without a schema saying so (since 0.9.2; before,
        // it became a plain entry handing out the caller's object to every reader)
        boolean isSecret = spec.isSecret() || (value instanceof SecretValue);

        if (isSecret)
            {
            SecretValue sv;
            if (value instanceof SecretValue)
                {
                sv = copyOf((SecretValue) value); // the caller keeps its object and may erase it; the entry owns the copy
                }
            else
                {
                SecretType secretType = SecretType.PLAIN_TEXT;
                if (type == ConfigEntryType.BYTES)
                    {
                    secretType = SecretType.SYMMETRIC_KEY; // Or some other binary secret type
                    }
                if (value instanceof byte[])
                    {
                    sv = new BasicSecretValue((byte[]) value, secretType); // copied; the caller's array stays untouched
                    }
                else
                    {
                    byte[] tmpBytes = String.valueOf(value).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    sv = new BasicSecretValue(tmpBytes, secretType);
                    java.util.Arrays.fill(tmpBytes, (byte) 0); // the constructor copied it
                    }
                }

            // core's own secret entry: the same with or without mConfigSecrets (MLIB-152, 2026-12-03)
            return new SecretConfigEntryLeaf(fullKey, sv, meta);
            }

        return new GenericConfigEntryLeaf(fullKey, value, type, meta);
        }

    /**
     * a copy of a secret value with its own bytes and the same secret type, for an entry that owns its value.
     *
     * @param value the value to copy; not null
     * @return the copy
     */
    static SecretValue copyOf(SecretValue value)
        {
        // getValue() hands out the value's own array (BasicSecretValue); the constructor copies it, and the original
        // stays untouched: it belongs to the caller
        return new BasicSecretValue(value.getValue(), value.getType());
        }
}
//___EOF___
