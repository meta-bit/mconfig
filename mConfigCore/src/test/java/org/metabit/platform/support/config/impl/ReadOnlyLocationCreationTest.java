package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.source.core.InMemoryLayerStorage;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;

import static org.junit.jupiter.api.Assertions.*;

/**
 * since 0.9.1: core creates no configuration in a location its storage marked read-only, and does not name one as
 * write target, even where the storage itself would create one (here: an in-memory storage that creates anywhere).
 */
class ReadOnlyLocationCreationTest
{
    /** creates wherever it is asked, and counts the requests */
    private static final class CountingStorage extends InMemoryLayerStorage
    {
        int requests;

        @Override
        public ConfigLayerInterface createConfigurationLayer(String name, ConfigStorageLocation location, ConfigSchema schema, LayeredConfigurationInterface layered)
            {
            requests++;
            return super.createConfigurationLayer(name, location, schema, layered);
            }
    }

    @Test
    void readOnlyLocationIsSkippedForCreationAndAsWriteTarget() throws ConfigCheckedException
        {
        ConfigFactoryInstanceContext ctx = new ConfigFactoryInstanceContext(new ConfigFactorySettings());
        CountingStorage storage = new CountingStorage();
        storage.init(ctx);
        ConfigStorageLocation readOnly = ConfigStorageLocations.readOnly(ConfigScope.USER, storage, null, "preferences");
        ctx.getSearchList().insertAtScopeEnd(readOnly, ConfigScope.USER);
        LayeredConfiguration layered = new LayeredConfiguration("test", null, ctx, null);

        assertNull(layered.findWriteTarget("key", ConfigScope.USER), "no write target in a read-only location");
        ConfigCheckedException refused = assertThrows(ConfigCheckedException.class, ()->layered.tryToCreateConfigLayer("test", ConfigScope.USER, null));
        assertEquals(ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE, refused.getReason());
        assertEquals(0, storage.requests, "the storage was not even asked");

        // control: an ordinary location in the same scope is used
        ConfigStorageLocation normal = ConfigStorageLocations.of(ConfigScope.USER, storage, null, "normal");
        ctx.getSearchList().insertAtScopeEnd(normal, ConfigScope.USER);
        ConfigLocation target = layered.findWriteTarget("key", ConfigScope.USER);
        assertNotNull(target);
        assertEquals("normal", ((ConfigStorageLocation) target).getHandle());
        assertNotNull(layered.tryToCreateConfigLayer("test", ConfigScope.USER, null));
        assertEquals(1, storage.requests);
        }
}
//___EOF___
