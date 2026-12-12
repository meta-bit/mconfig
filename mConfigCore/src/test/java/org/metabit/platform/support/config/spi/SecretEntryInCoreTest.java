package org.metabit.platform.support.config.spi;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigEntry;
import org.metabit.platform.support.config.ConfigEntryType;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.SecretValue;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.ConfigSchemaEntry;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * MLIB-152 / MLIB-170 (2026-12-03): core makes a SecretValue-backed entry for what its schema marks SECRET, without
 * mConfigSecrets (not on this module's class path). Before, core then fell back to an entry holding the raw value.
 */
class SecretEntryInCoreTest
{
    private static ConfigSchema schemaWithSecret(String key)
        {
        ConfigSchemaEntry secret = new ConfigSchemaEntry(key, ConfigEntryType.STRING);
        secret.setSecret(true);
        ConfigSchema schema = mock(ConfigSchema.class);
        when(schema.getSpecification(key)).thenReturn(secret);
        return schema;
        }

    @Test
    void schemaSecretBecomesASecretEntryWithoutMConfigSecrets() throws ConfigCheckedException
        {
        ConfigStorageLocation location = mock(ConfigStorageLocation.class);
        when(location.getScope()).thenReturn(ConfigScope.USER);
        ConfigEntry entry = ConfigEntryFactory.createEntry("db/password", "pässwörd", ConfigEntryType.STRING, schemaWithSecret("db/password"), location);

        assertInstanceOf(SecretConfigEntryLeaf.class, entry);
        assertTrue(entry.isSecret());
        SecretValue value = ((SecretConfigEntry) entry).getSecretValue();
        assertArrayEquals("pässwörd".getBytes(StandardCharsets.UTF_8), value.getValue(), "held as UTF-8 bytes");
        assertEquals("pässwörd", entry.getValueAsString(), "read back as UTF-8, whatever the platform charset");
        assertFalse(entry.toString().contains("pässwörd"), entry.toString());
        assertThrows(ConfigCheckedException.class, entry::getValueAsInteger, "no conversions of secrets");
        }

    @Test
    void entriesNotMarkedSecretStayGeneric()
        {
        ConfigEntry entry = ConfigEntryFactory.createEntry("db/user", "app", ConfigEntryType.STRING, schemaWithSecret("db/password"), mock(ConfigStorageLocation.class));
        assertInstanceOf(GenericConfigEntryLeaf.class, entry);
        assertFalse(entry.isSecret());
        }

    @Test
    void puttingANewValueKeepsItSecretAndWritesTheNewValue() throws ConfigCheckedException
        {
        ConfigStorageLocation location = mock(ConfigStorageLocation.class);
        when(location.isWriteable()).thenReturn(true);
        ConfigLayerInterface layer = mock(ConfigLayerInterface.class);
        when(layer.getLocation()).thenReturn(location);
        ConfigEntry entry = ConfigEntryFactory.createEntryInLayer("db/password", "old", ConfigEntryType.STRING, schemaWithSecret("db/password"), layer);

        entry.putString("new");

        verify(layer).writeEntry(entry);
        assertEquals("new", entry.getValueAsString(), "before 0.9.0 the new value was dropped and the old one written back");
        assertNotNull(((SecretConfigEntry) entry).getSecretValue(), "still held as a SecretValue");
        }
}
//___EOF___
