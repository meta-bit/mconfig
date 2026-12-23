package org.metabit.platform.support.config.test;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.SecretValue;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.ConfigSchemaEntry;
import org.metabit.platform.support.config.schema.ConfigSchemaFactory;

import java.nio.charset.StandardCharsets;
import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.*;

/**
 * a schema-SECRET entry through a real factory. The secrets adapter itself: SecretsStorageInstanceTest (F1–F6) and
 * SecretAccessEndToEndTest in integrationtestSecretsJCE.
 */
class SecretsIntegrationTest
{
    @Test
    void testSchemeBasedSecret()
            throws Exception
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "TEST");
        // No additional user directories here, we use SESSION scope which is in-memory and safe.
        try (ConfigFactory factory = builder.build())
            {
            ConfigSchemaFactory schemeFactory = ConfigSchemaFactory.create();
            ConfigSchema scheme = schemeFactory.createSchema();
            ConfigSchemaEntry schemeEntry = schemeFactory.createEntry("api/key", ConfigEntryType.STRING);
            schemeEntry.setSecret(true);
            scheme.addSchemaEntry(schemeEntry);

            Configuration config = factory.getConfig("test", scheme);
            config.put("api/key", "my-api-key", ConfigScope.SESSION);

            ConfigEntry entry = config.getConfigEntryFromFullKey("api/key", EnumSet.allOf(ConfigScope.class));
            assertNotNull(entry);
            assertTrue(entry.isSecret(), "Entry should be recognized as a secret");
            assertEquals("my-api-key", entry.getValueAsString());
            assertTrue(entry.toString().contains("[REDACTED]"), "toString should redact secret value");
            assertFalse(entry.toString().contains("my-api-key"), "toString should NOT contain the secret value");

            SecretValue secret = config.getSecret("api/key");
            assertNotNull(secret);
            assertArrayEquals("my-api-key".getBytes(StandardCharsets.UTF_8), secret.getValue());
            }
        }
}
//___EOF___
