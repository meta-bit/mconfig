package org.metabit.platform.support.config.spi;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;
import org.metabit.platform.support.config.spi.SecretRedaction;
import org.metabit.platform.support.config.impl.entry.SimpleKeyConfigEntryWrapper;
import org.metabit.platform.support.config.spi.SecretConfigEntryLeaf;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.SecretType;
import org.metabit.platform.support.config.interfaces.SecretValue;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-130: the central decision which values must not be exported or shown. In core since 0.9.0 (MLIB-170 phase C):
 * it checks a core-internal wrapper, which other modules can't see.
 */
class SecretRedactionTest
{
    @Test
    void secretsFromSourcesAreConfidential()
        {
        SecretValue value = new org.metabit.platform.support.config.spi.BasicSecretValue("s3cr3t".getBytes(java.nio.charset.StandardCharsets.UTF_8), SecretType.PLAIN_TEXT);
        ConfigEntry secret = new SecretConfigEntryLeaf("db/password", value, new ConfigEntryMetadata((ConfigStorageLocation) null));

        assertTrue(SecretRedaction.isConfidential(secret));
        // wrappers used by the cursor must keep the flag
        assertTrue(SecretRedaction.isConfidential(new SimpleKeyConfigEntryWrapper(secret, "password")));
        assertFalse(secret.toString().contains("s3cr3t"));
        assertTrue(secret.toString().contains(SecretRedaction.REDACTED));
        }

    @Test
    void plainEntriesAreNotConfidential()
        {
        ConfigEntry plain = new GenericConfigEntryLeaf("db/host", "dbserver", ConfigEntryType.STRING, new ConfigEntryMetadata((ConfigStorageLocation) null));
        assertFalse(SecretRedaction.isConfidential(plain));
        assertFalse(SecretRedaction.isConfidential(null));
        }
}
//___EOF___
