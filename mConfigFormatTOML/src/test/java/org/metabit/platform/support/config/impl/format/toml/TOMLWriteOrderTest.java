package org.metabit.platform.support.config.impl.format.toml;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigEntry;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;
import org.metabit.platform.support.config.interfaces.ConfigFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.FactorySettings;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TOMLWriteOrderTest
{
    @Test
    void testNewEntryAddedAtTopLevel() throws Exception
        {
        TOMLFileFormat format = new TOMLFileFormat();
        format.testComponent(FactorySettings.of(Map.of()), ConfigLoggers.none());

        String toml = "[section]\n" +
                "key = \"value\"\n";

        InputStream is = new ByteArrayInputStream(toml.getBytes(StandardCharsets.UTF_8));
        ConfigStorageLocation location = new TestConfigLocation();

        TOMLConfigLayer layer = (TOMLConfigLayer) format.readStream(is, location);
        assertNotNull(layer);

        // Add a new entry that should be at the top level
        ConfigEntry newEntry = new GenericConfigEntryLeaf("newKey", "newValue", org.metabit.platform.support.config.ConfigEntryType.STRING, null);
        layer.writeEntry(newEntry);

        TomlWriter writer = new TomlWriter();
        String output = writer.write(layer.getRoot());

        // The issue is that newKey might be placed AFTER [section]
        // In TOML, anything after [section] belongs to [section]
        
        int sectionIndex = output.indexOf("[section]");
        int newKeyIndex = output.indexOf("newKey = \"newValue\"");
        
        assertTrue(newKeyIndex < sectionIndex, "New top-level key should be written before any sections, but was:\n" + output);
        }

    private static final class TestConfigLocation implements ConfigStorageLocation
        {
        @Override
        public String toLocationString() { return "test://toml"; }
        @Override
        public URI getURI(String key, String optionalFragment) { return URI.create("test://toml"); }
        @Override
        public ConfigScope getScope() { return ConfigScope.SESSION; }
        @Override
        public boolean isWriteable() { return true; }
        @Override
        public ConfigStorageInstance getStorage() { return null; }
        @Override
        public Object getHandle() { return null; }
        @Override
        public ConfigFormatInterface getStorageFormat() { return null; }
        @Override
        public ConfigStorageLocation getParent() { return null; }
        @Override
        public ConfigStorageLocation child(ConfigFormatInterface format, Object handle) { return ConfigStorageLocations.of(ConfigScope.SESSION, new TOMLFileFormatTest.TestStorage(), null, null).child(format, handle); }
        @Override
        public ConfigStorageLocation derive(Path file) { return this; }
        }
}
