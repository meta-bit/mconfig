package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigEntry;
import org.metabit.platform.support.config.ConfigEntryType;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.source.core.InMemoryLayerStorage;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;
import org.metabit.platform.support.config.spi.InMemoryLayer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * since 0.9.1 (MLIB-197): an existing layer in a location its storage marked read-only is no write target, although
 * its format reports the content writeable (an in-memory layer always does, like the Windows registry modules' layers).
 * Core decides by the location; the format is not asked to know about it.
 */
class ReadOnlyLocationWriteBackTest
{
    private static final String NAME = "test";
    private static final String KEY  = "key";

    private static LayeredConfiguration layeredWithExistingLayer(ConfigFactoryInstanceContext ctx, ConfigStorageLocation location, InMemoryLayerStorage storage)
        {
        ctx.getSearchList().insertAtScopeEnd(location, location.getScope());
        LayeredConfiguration layered = new LayeredConfiguration(NAME, null, ctx, null);
        storage.updateConfigurationLayers(NAME, location, layered); // the layer exists already, e.g. a file placed by hand
        ConfigLayerInterface layer = layered.getLayers().get(0);
        ((InMemoryLayer) layer).putEntry(KEY, new GenericConfigEntryLeaf(KEY, "old", ConfigEntryType.STRING, ConfigEntryMetadata.ofLayer(layer)));
        assertTrue(layer.isWriteable(), "precondition: the format reports the content writeable");
        return layered;
        }

    @Test
    void existingLayerInReadOnlyLocationIsNotWrittenTo() throws ConfigCheckedException
        {
        ConfigFactoryInstanceContext ctx = new ConfigFactoryInstanceContext(new ConfigFactorySettings());
        InMemoryLayerStorage storage = new InMemoryLayerStorage();
        storage.init(ctx);
        ConfigStorageLocation readOnly = ConfigStorageLocations.readOnly(ConfigScope.USER, storage, null, "preferences");
        LayeredConfiguration layered = layeredWithExistingLayer(ctx, readOnly, storage);
        ConfigLayerInterface layer = layered.getLayers().get(0);

        assertNull(layered.findWriteTarget(KEY, ConfigScope.USER), "no write target");
        assertFalse(layered.isWriteable(), "nothing in this configuration may be written");
        assertNull(layered.getConfigEntryForWriting(ConfigScope.USER, KEY), "no entry handed out for writing");
        ConfigCheckedException refused = assertThrows(ConfigCheckedException.class,
                ()->layered.putGeneric(KEY, "new", ConfigEntryType.STRING, ConfigScope.USER));
        assertEquals(ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE, refused.getReason());

        // writing through the entry itself is refused as well
        ConfigEntry entry = layer.getEntry(KEY);
        ConfigCheckedException direct = assertThrows(ConfigCheckedException.class, ()->entry.putValue("new", ConfigEntryType.STRING));
        assertEquals(ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE, direct.getReason());
        assertThrows(ConfigCheckedException.class, ()->entry.putString("new"));

        assertEquals("old", layer.getEntry(KEY).getValueAsString(), "the value is unchanged");
        }

    @Test
    void controlExistingLayerInOrdinaryLocationIsWrittenTo() throws ConfigCheckedException
        {
        ConfigFactoryInstanceContext ctx = new ConfigFactoryInstanceContext(new ConfigFactorySettings());
        InMemoryLayerStorage storage = new InMemoryLayerStorage();
        storage.init(ctx);
        ConfigStorageLocation normal = ConfigStorageLocations.of(ConfigScope.USER, storage, null, "normal");
        LayeredConfiguration layered = layeredWithExistingLayer(ctx, normal, storage);
        ConfigLayerInterface layer = layered.getLayers().get(0);

        ConfigLocation target = layered.findWriteTarget(KEY, ConfigScope.USER);
        assertNotNull(target);
        assertEquals(layer.getLocation(), target);
        assertTrue(layered.isWriteable());
        assertNotNull(layered.getConfigEntryForWriting(ConfigScope.USER, KEY));
        layered.putGeneric(KEY, "new", ConfigEntryType.STRING, ConfigScope.USER);
        assertEquals("new", layer.getEntry(KEY).getValueAsString());
        layer.getEntry(KEY).putString("newer");
        assertEquals("newer", layer.getEntry(KEY).getValueAsString());
        layer.getEntry(KEY).putValue("newest", ConfigEntryType.STRING);
        assertEquals("newest", layer.getEntry(KEY).getValueAsString());
        }
}
//___EOF___
