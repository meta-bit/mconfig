package org.metabit.platform.support.config.spi;

import org.metabit.platform.support.config.interfaces.SecretValue;

/**
 * An entry that holds its value as a {@link SecretValue}, so the value can be wiped and is not handed out as a plain
 * string by accident. Core recognises secret entries by this type, e.g. when a layer is erased or for
 * {@code getSecret()}.
 * <p>
 * For module authors whose storage creates such entries. Not a schema entry type: applications mark entries secret
 * with {@code "SECRET": true} in the schema and read them with {@code getSecret()}.
 */
public interface SecretConfigEntry extends org.metabit.platform.support.config.ConfigEntry
{
    /**
     * @return the secret value contained in this entry.
     */
    SecretValue getSecretValue();
}
//___EOF___
