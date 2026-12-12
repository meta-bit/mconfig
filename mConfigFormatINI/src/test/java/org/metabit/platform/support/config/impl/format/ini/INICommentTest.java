package org.metabit.platform.support.config.impl.format.ini;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.schema.ConfigSchema;

import java.io.BufferedReader;
import java.io.StringReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class INICommentTest
{
    @Test
    public void testReadComments() throws Exception
        {
        Map<ConfigFeature, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_READING, true);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), null, null);
        INIFileFormat format = new INIFileFormat();
        INIConfigLayer layer = new INIConfigLayer(FactorySettings.of(values), location.child(format, null), format);

        String ini = ""
                + "; leading comment\n"
                + "key=value # inline comment\n";

        layer.load(new BufferedReader(new StringReader(ini)));

        ConfigEntry entry = layer.getEntry("key");
        assertNotNull(entry);
        assertEquals("value", entry.getValueAsString());
        // INIConfigLayer joins leading with \n and appends inline with a space
        assertEquals("; leading comment # inline comment", entry.getComment());
        }

    @Test
    public void testWriteComments() throws Exception
        {
        Map<ConfigFeature, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_WRITING, true);
        values.put(ConfigFeature.WRITE_SYNC, true);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), null, null);
        INIFileFormat format = new INIFileFormat();

        Path tempFile = Files.createTempFile("mConfigINICommentWriteTest", ".ini");
        try
            {
            INIConfigLayer layer = new INIConfigLayer(FactorySettings.of(values), location.child(format, tempFile), format);

            ConfigEntry newEntry = new GenericConfigEntryLeaf("section/key", "value", ConfigEntryType.STRING, new ConfigEntryMetadata(layer.getLocation()));
            newEntry.setComment("programmatic comment");
            layer.writeEntry(newEntry);

            String content = Files.readString(tempFile, StandardCharsets.UTF_8);
            assertTrue(content.contains("; programmatic comment"));
            assertTrue(content.contains("[section]"));
            assertTrue(content.contains("key=value"));
            }
        finally
            {
            Files.deleteIfExists(tempFile);
            }
        }

    @Test
    public void testMultiLineComments() throws Exception
        {
        Map<ConfigFeature, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_READING, true);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), null, null);
        INIFileFormat format = new INIFileFormat();
        INIConfigLayer layer = new INIConfigLayer(FactorySettings.of(values), location.child(format, null), format);

        String ini = ""
                + "; Line 1\n"
                + "; Line 2\n"
                + "key=value\n";

        layer.load(new BufferedReader(new StringReader(ini)));

        ConfigEntry entry = layer.getEntry("key");
        assertEquals("; Line 1\n; Line 2", entry.getComment());
        }

    @Test
    public void testGlobalHeaderComments() throws Exception
        {
        Map<ConfigFeature, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_READING, true);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), null, null);
        INIFileFormat format = new INIFileFormat();
        INIConfigLayer layer = new INIConfigLayer(FactorySettings.of(values), location.child(format, null), format);

        String ini = ""
                + "# Global Header\n"
                + "\n"
                + "; Entry Comment\n"
                + "key=value\n";

        layer.load(new BufferedReader(new StringReader(ini)));

        assertEquals(List.of("# Global Header"), layer.getGlobalHeaderComments());
        assertEquals("; Entry Comment", layer.getEntry("key").getComment());
        }

    @Test
    public void testAppendProgrammaticComment() throws Exception
        {
        Map<ConfigFeature, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_WRITING, true);
        values.put(ConfigFeature.COMMENTS_READING, false);
        values.put(ConfigFeature.WRITE_SYNC, true);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), null, null);
        INIFileFormat format = new INIFileFormat();

        Path tempFile = Files.createTempFile("mConfigINIAppendTest", ".ini");
        try
            {
            Files.writeString(tempFile, "; Existing\nkey=value\n");
            INIConfigLayer layer = new INIConfigLayer(FactorySettings.of(values), location.child(format, tempFile), format);
            layer.load(new BufferedReader(new StringReader("; Existing\nkey=value\n")));

            ConfigEntry entry = layer.getEntry("key");
            entry.setComment("New");
            layer.writeEntry(entry);

            String content = Files.readString(tempFile);
            assertTrue(content.contains("; Existing\n; New\nkey=value"));
            }
        finally
            {
            Files.deleteIfExists(tempFile);
            }
        }

    private static final class TestStorage implements ConfigStorageInstance
        {
        @Override public String getProviderID() { return "test"; }
        @Override public String getInstanceID() { return "test"; }
        @Override public boolean init(org.metabit.platform.support.config.interfaces.ConfigFactoryContext ctx) { return true; }
        @Override public void close() { }
        @Override public boolean isGenerallyWriteable() { return true; }
        @Override public URI getURIforConfigLocation(ConfigStorageLocation configLocation, String key, String optionalFragment) { return URI.create("test://ini"); }
        @Override public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation possibleSource, org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface layeredCfg) { }
        @Override public org.metabit.platform.support.config.interfaces.ConfigLayerInterface createConfigurationLayer(String configName, ConfigStorageLocation location, ConfigSchema configScheme, org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface layeredConfiguration) { return null; }
        @Override public java.util.Set<org.metabit.platform.support.config.ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location) { return Collections.emptySet(); }
        @Override public boolean hasChangedSincePreviousCheck(Object storageInstanceHandle) { return false; }
        @Override public void triggerChangeCheck(Object storageInstanceHandle) { }
        }
}
