package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.mockups.MockConfigLocation;
import org.metabit.platform.support.config.source.core.InMemoryLayerStorage;

import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Location model (MLIB-133): equality is storage instance plus handle; scope, format and parent are not part of it.
 */
class ConfigLocationImplTest
    {
    @Test
    void twoInstancesOfOneStorageWithTheSameHandleAreNotEqual()
        {
        InMemoryLayerStorage first = new InMemoryLayerStorage();
        InMemoryLayerStorage second = new InMemoryLayerStorage();
        ConfigLocationImpl a = new ConfigLocationImpl(ConfigScope.USER, first, null, "same");
        ConfigLocationImpl b = new ConfigLocationImpl(ConfigScope.USER, second, null, "same");
        assertNotEquals(a, b);
        }

    @Test
    void sameFileAtTwoScopesIsEqual()
        {
        InMemoryLayerStorage storage = new InMemoryLayerStorage();
        Path file = Paths.get("/etc/opt/metabit/app/network.properties");
        ConfigLocationImpl atHost = new ConfigLocationImpl(ConfigScope.HOST, storage, null, file);
        ConfigLocationImpl atUser = new ConfigLocationImpl(ConfigScope.USER, storage, null, Paths.get(file.toString()));
        assertEquals(atHost, atUser);
        assertEquals(atHost.hashCode(), atUser.hashCode());
        }

    @Test
    void differentHandlesAreNotEqual()
        {
        InMemoryLayerStorage storage = new InMemoryLayerStorage();
        assertNotEquals(new ConfigLocationImpl(ConfigScope.USER, storage, null, "a"),
                        new ConfigLocationImpl(ConfigScope.USER, storage, null, "b"));
        }

    @Test
    void parentIsIgnoredForEquality()
        {
        InMemoryLayerStorage storage = new InMemoryLayerStorage();
        ConfigLocationImpl search = new ConfigLocationImpl(ConfigScope.USER, storage, null, "dir");
        ConfigStorageLocation child = search.child(null, "file");
        ConfigLocationImpl plain = new ConfigLocationImpl(ConfigScope.USER, storage, null, "file");
        assertEquals(plain, child);
        assertEquals(child, plain);
        assertNotEquals(search, child);
        }

    @Test
    void anotherImplementationIsNeverEqual()
        {
        InMemoryLayerStorage storage = new InMemoryLayerStorage();
        ConfigLocationImpl impl = new ConfigLocationImpl(ConfigScope.USER, storage, null, null);
        MockConfigLocation other = new MockConfigLocation(ConfigScope.USER, "x");
        assertNotEquals(impl, other);
        }

    @Test
    void childTakesStorageScopeAndWriteabilityFromParent()
        {
        InMemoryLayerStorage storage = new InMemoryLayerStorage();
        ConfigLocationImpl search = new ConfigLocationImpl(ConfigScope.HOST, storage, null, "dir");
        ConfigStorageLocation child = search.child(null, "file");
        assertSame(search, child.getParent());
        assertNull(search.getParent());
        assertSame(storage, child.getStorage());
        assertEquals(ConfigScope.HOST, child.getScope());
        assertEquals(search.isWriteable(), child.isWriteable());
        assertEquals("file", child.getHandle());
        }

    @Test
    void deriveKeepsTheParentLink()
        {
        InMemoryLayerStorage storage = new InMemoryLayerStorage();
        ConfigLocationImpl search = new ConfigLocationImpl(ConfigScope.USER, storage, null, Paths.get("/tmp"));
        Path file = Paths.get("/tmp/x.properties");
        ConfigStorageLocation derived = search.derive(file);
        assertSame(search, derived.getParent());
        assertEquals(file, derived.getHandle());
        assertEquals(file.toUri(), derived.getURI("k", null));
        }

    @Test
    void nullArgumentsAreRejected()
        {
        InMemoryLayerStorage storage = new InMemoryLayerStorage();
        assertThrows(ConfigException.class, ()->new ConfigLocationImpl(null, storage, null, null));
        assertThrows(ConfigException.class, ()->new ConfigLocationImpl(ConfigScope.USER, null, null, null));
        assertThrows(ConfigException.class, ()->new ConfigLocationImpl((ConfigStorageLocation) null, null, null));
        }

    /* since 0.9.1: a storage can mark a location read-only; locations found through it are read-only, too */
    @Test
    void readOnlyMarkAppliesToChildren()
        {
        InMemoryLayerStorage storage = new InMemoryLayerStorage(); // generally writeable
        ConfigStorageLocation readOnly = org.metabit.platform.support.config.spi.ConfigStorageLocations.readOnly(ConfigScope.USER, storage, null, Paths.get("/prefs"));
        ConfigStorageLocation normal = org.metabit.platform.support.config.spi.ConfigStorageLocations.of(ConfigScope.USER, storage, null, Paths.get("/conf"));
        assertFalse(readOnly.isWriteable());
        assertFalse(readOnly.child(null, Paths.get("/prefs/a.properties")).isWriteable());
        assertFalse(readOnly.derive(Paths.get("/prefs/b.properties")).isWriteable());
        assertTrue(normal.isWriteable());
        assertTrue(normal.child(null, Paths.get("/conf/a.properties")).isWriteable());
        }

    /* the storage is asked when needed, not when the location is made: a secret store may become writeable later */
    @Test
    void writeabilityFollowsTheStorage()
        {
        boolean[] writeable = { false };
        InMemoryLayerStorage storage = new InMemoryLayerStorage()
            {
            @Override public boolean isGenerallyWriteable() { return writeable[0]; }
            };
        ConfigLocationImpl search = new ConfigLocationImpl(ConfigScope.USER, storage, null, "x");
        ConfigStorageLocation child = search.child(null, "y");
        assertFalse(search.isWriteable());
        assertFalse(child.isWriteable());
        writeable[0] = true;
        assertTrue(search.isWriteable());
        assertTrue(child.isWriteable());
        }
    }
//___EOF___
