package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.SecretValue;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * a reader's erase() after getSecret() wipes the reader's copy only (MLIB-198). The documentation asks callers to
 * erase a secret after use; for a secret kept in memory (written at RUNTIME, with "SECRET": true in the schema), the
 * stored value must survive it, as secrets from storages that read anew always did.
 * <p>
 * Realistic input: a password written at RUNTIME, the schema marking it secret, read and erased twice.
 */
class SecretReaderCopyTest
{
    @Test
    void erasingTheReadValueLeavesTheStoredOneIntact() throws Exception
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "SECRET-COPY-TEST");
        builder.setTestMode(true);
        try (ConfigFactory factory = builder.build())
            {
            factory.addConfigSchema("db", "[{\"KEY\":\"password\",\"TYPE\":\"STRING\",\"SECRET\":true}]");
            Configuration db = factory.getConfig("db");
            db.put("password", "s3cr3t-value", ConfigScope.RUNTIME);

            for (int i = 0; i < 2; i++)
                {
                SecretValue secret = db.getSecret("password");
                assertArrayEquals("s3cr3t-value".getBytes(StandardCharsets.UTF_8), secret.getValue(), "read "+(i+1));
                secret.erase();
                }

            db.put("password", "changed", ConfigScope.RUNTIME);
            assertArrayEquals("changed".getBytes(StandardCharsets.UTF_8), db.getSecret("password").getValue(), "a later write still takes effect");
            }
        }
}
//___EOF___
