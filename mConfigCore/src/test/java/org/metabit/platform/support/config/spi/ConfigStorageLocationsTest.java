package org.metabit.platform.support.config.spi;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.source.core.InMemoryLayerStorage;

import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-93: the public factory for locations gives what the constructor gave, with the same equality.
 */
class ConfigStorageLocationsTest
{
    @Test
    void searchLocationCarriesItsParts()
        {
        InMemoryLayerStorage storage = new InMemoryLayerStorage();
        Path dir = Paths.get("/etc/opt/metabit/app");
        ConfigStorageLocation loc = ConfigStorageLocations.of(ConfigScope.HOST, storage, null, dir);
        assertSame(storage, loc.getStorage());
        assertEquals(dir, loc.getHandle());
        assertEquals(ConfigScope.HOST, loc.getScope());
        assertNull(loc.getParent(), "a search location has no parent");
        assertEquals(dir.toUri(), loc.getURI("x", null));
        }

    @Test
    void equalityIsStorageAndHandleNotScope()
        {
        InMemoryLayerStorage storage = new InMemoryLayerStorage();
        Path file = Paths.get("/etc/opt/metabit/app/network.properties");
        ConfigStorageLocation atHost = ConfigStorageLocations.of(ConfigScope.HOST, storage, null, file);
        ConfigStorageLocation atUser = ConfigStorageLocations.of(ConfigScope.USER, storage, null, Paths.get(file.toString()));
        assertEquals(atHost, atUser);
        assertEquals(atHost.hashCode(), atUser.hashCode());
        assertNotEquals(atHost, ConfigStorageLocations.of(ConfigScope.HOST, new InMemoryLayerStorage(), null, file));
        }

    @Test
    void childKeepsStorageAndScope()
        {
        InMemoryLayerStorage storage = new InMemoryLayerStorage();
        ConfigStorageLocation search = ConfigStorageLocations.of(ConfigScope.USER, storage, null, Paths.get("/home/u/.config"));
        ConfigStorageLocation layer = search.child(null, Paths.get("/home/u/.config/app.properties"));
        assertSame(search, layer.getParent());
        assertSame(storage, layer.getStorage());
        assertEquals(ConfigScope.USER, layer.getScope());
        }

    /** MLIB-170 Q6: a file outside any factory (Mapper export); the file is the handle, URI and child work as for files */
    @Test
    void detachedLocationPointsAtTheFile()
        {
        Path file = Paths.get("/tmp/export/app.properties");
        ConfigStorageLocation loc = ConfigStorageLocations.detached(ConfigScope.SESSION, file, null);
        assertEquals(file, loc.getHandle());
        assertEquals(ConfigScope.SESSION, loc.getScope());
        assertTrue(loc.isWriteable());
        assertEquals("detached-file", loc.getStorage().getProviderID());
        assertEquals(file.toUri(), loc.getURI("a/b", null));
        assertEquals(file.toUri()+"#/a/b", loc.getURI("a/b", "/a/b").toString(), "the format's fragment is kept");
        ConfigStorageLocation layer = loc.child(null, file);
        assertSame(loc.getStorage(), layer.getStorage());
        assertTrue(layer.isWriteable());
        // no change checks, no discovery: harmless to call
        layer.getStorage().triggerChangeCheck(file);
        assertFalse(layer.getStorage().hasChangedSincePreviousCheck(file));
        assertTrue(layer.getStorage().listAvailableConfigurations(loc).isEmpty());
        }

    @Test
    void detachedLocationNeedsScopeAndFile()
        {
        assertThrows(ConfigException.class, () -> ConfigStorageLocations.detached(null, Paths.get("/tmp/x.properties"), null));
        assertThrows(ConfigException.class, () -> ConfigStorageLocations.detached(ConfigScope.SESSION, null, null));
        }

    @Test
    void scopeAndStorageAreRequired()
        {
        InMemoryLayerStorage storage = new InMemoryLayerStorage();
        assertThrows(ConfigException.class, () -> ConfigStorageLocations.of(null, storage, null, null));
        assertThrows(ConfigException.class, () -> ConfigStorageLocations.of(ConfigScope.USER, null, null, null));
        }
}
//___EOF___
