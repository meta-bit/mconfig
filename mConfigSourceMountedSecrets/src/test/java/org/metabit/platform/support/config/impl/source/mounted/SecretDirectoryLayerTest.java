package org.metabit.platform.support.config.impl.source.mounted;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.source.mounted.SecretDirectoryStorage;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;

import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/** MLIB-180: one file is one secret entry; bytes unchanged, one trailing line end dropped in the text view. */
class SecretDirectoryLayerTest
{
    @Test
    void textViewDropsOneLineEndOnly()
        {
        assertEquals("pw", new String(MountedSecretValue.textOf(bytes("pw\n"))));
        assertEquals("pw", new String(MountedSecretValue.textOf(bytes("pw\r\n"))));
        assertEquals("pw\n", new String(MountedSecretValue.textOf(bytes("pw\n\n"))), "at most one");
        assertEquals("pw\r", new String(MountedSecretValue.textOf(bytes("pw\r"))), "a lone CR is content");
        assertEquals("", new String(MountedSecretValue.textOf(bytes(""))));
        assertEquals("Grüße", new String(MountedSecretValue.textOf(bytes("Grüße\n"))), "UTF-8");
        assertNull(MountedSecretValue.textOf(null));
        }

    @Test
    void bytesStayUnchanged()
        {
        byte[] binary = {0x30, (byte) 0x82, 0x0a}; // ends in 0x0a, like a DER file might
        assertArrayEquals(binary, new MountedSecretValue(binary).getValue());
        }

    @Test
    void eraseWipesTheValues()
        {
        byte[] value = bytes("secret");
        TreeMap<String, byte[]> data = new TreeMap<>();
        data.put("pw", value);
        SecretDirectoryStorage storage = new SecretDirectoryStorage("test-secret-mounts", ConfigScope.SESSION, settings->Collections.emptyList());
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, storage, null, Paths.get("/x"));
        SecretDirectoryLayer layer = new SecretDirectoryLayer(location, data);
        assertNotNull(layer.getEntry("pw"));
        layer.erase();
        assertArrayEquals(new byte[6], value, "the layer's bytes are zeroed");
        assertNull(layer.getEntry("pw"));
        assertTrue(layer.isEmpty());
        }

    private static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
}
//___EOF___
