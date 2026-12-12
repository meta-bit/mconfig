package org.metabit.platform.support.config.impl.format.toml;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.schema.ConfigSchema;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class TOMLCommentTest
{
    @TempDir
    Path tempDir;

    @Test
    public void testReadComments() throws Exception
        {
        Map<ConfigFeature, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_READING, true);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), null, null);
        TOMLFileFormat format = new TOMLFileFormat();
        format.testComponent(FactorySettings.of(values), ConfigLoggers.none());
        
        String toml = "# leading comment\n" +
                      "key = \"value\" # inline comment\n";
        
        TOMLConfigLayer layer = (TOMLConfigLayer) format.readStream(new ByteArrayInputStream(toml.getBytes(StandardCharsets.UTF_8)), location);
        
        ConfigEntry entry = layer.getEntry("key");
        assertNotNull(entry);
        assertEquals("value", entry.getValueAsString());
        assertEquals("# leading comment # inline comment", entry.getComment());
        }

    @Test
    public void testWriteComments() throws Exception
        {
        Map<ConfigFeature, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_WRITING, true);
        values.put(ConfigFeature.WRITE_SYNC, true);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), null, null);
        TOMLFileFormat format = new TOMLFileFormat();
        format.testComponent(FactorySettings.of(values), ConfigLoggers.none());

        Path tempFile = tempDir.resolve("test.toml");
        TOMLConfigLayer layer = (TOMLConfigLayer) format.createFile(tempFile, location);

        ConfigEntry newEntry = new GenericConfigEntryLeaf("section/key", "value", ConfigEntryType.STRING, new ConfigEntryMetadata(layer.getLocation()));
        newEntry.setComment("programmatic comment");
        layer.writeEntry(newEntry);

        String content = Files.readString(tempFile, StandardCharsets.UTF_8);
        assertTrue(content.contains("# programmatic comment"));
        assertTrue(content.contains("[section]"));
        assertTrue(content.contains("key = \"value\""));
        }

    @Test
    public void testMultiLineComments() throws Exception
        {
        Map<ConfigFeature, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_READING, true);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), null, null);
        TOMLFileFormat format = new TOMLFileFormat();
        format.testComponent(FactorySettings.of(values), ConfigLoggers.none());

        String toml = "# Line 1\n" +
                      "# Line 2\n" +
                      "key = \"value\"\n";

        TOMLConfigLayer layer = (TOMLConfigLayer) format.readStream(new ByteArrayInputStream(toml.getBytes(StandardCharsets.UTF_8)), location);

        ConfigEntry entry = layer.getEntry("key");
        assertEquals("# Line 1\n# Line 2", entry.getComment());
        }

    @Test
    public void testGlobalHeaderComments() throws Exception
        {
        Map<ConfigFeature, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_READING, true);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), null, null);
        TOMLFileFormat format = new TOMLFileFormat();
        format.testComponent(FactorySettings.of(values), ConfigLoggers.none());

        String toml = "# Global Header\n" +
                      "\n" +
                      "# Entry Comment\n" +
                      "key = \"value\"\n";

        TOMLConfigLayer layer = (TOMLConfigLayer) format.readStream(new ByteArrayInputStream(toml.getBytes(StandardCharsets.UTF_8)), location);

        assertEquals(List.of("# Global Header"), layer.getGlobalHeaderComments());
        assertEquals("# Entry Comment", layer.getEntry("key").getComment());
        }

    @Test
    public void testAppendProgrammaticComment() throws Exception
        {
        Map<ConfigFeature, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_WRITING, true);
        values.put(ConfigFeature.COMMENTS_READING, false);
        values.put(ConfigFeature.WRITE_SYNC, true);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), null, null);
        TOMLFileFormat format = new TOMLFileFormat();
        format.testComponent(FactorySettings.of(values), ConfigLoggers.none());

        Path tempFile = tempDir.resolve("append.toml");
        Files.writeString(tempFile, "# Existing\nkey = \"value\"\n");
        
        TOMLConfigLayer layer;
        try (java.io.InputStream in = Files.newInputStream(tempFile))
            { layer = (TOMLConfigLayer) format.readStream(in, location.child(format, tempFile)); }

        ConfigEntry entry = layer.getEntry("key");
        entry.setComment("New");
        layer.writeEntry(entry);

        String content = Files.readString(tempFile);
        // Should contain both
        assertTrue(content.contains("# Existing"));
        assertTrue(content.contains("# New"));
        }

    private static final class TestStorage implements ConfigStorageInstance
        {
        @Override public String getProviderID() { return "test"; }
        @Override public String getInstanceID() { return "test"; }
        @Override public boolean init(org.metabit.platform.support.config.interfaces.ConfigFactoryContext ctx) { return true; }
        @Override public void close() { }
        @Override public boolean isGenerallyWriteable() { return true; }
        @Override public URI getURIforConfigLocation(ConfigStorageLocation configLocation, String key, String optionalFragment) { return URI.create("test://toml"); }
        @Override public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation possibleSource, org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface layeredCfg) { }
        @Override public org.metabit.platform.support.config.interfaces.ConfigLayerInterface createConfigurationLayer(String configName, ConfigStorageLocation location, ConfigSchema configScheme, org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface layeredConfiguration) { return null; }
        @Override public java.util.Set<org.metabit.platform.support.config.ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location) { return Collections.emptySet(); }
        @Override public boolean hasChangedSincePreviousCheck(Object storageInstanceHandle) { return false; }
        @Override public void triggerChangeCheck(Object storageInstanceHandle) { }
        }
}
