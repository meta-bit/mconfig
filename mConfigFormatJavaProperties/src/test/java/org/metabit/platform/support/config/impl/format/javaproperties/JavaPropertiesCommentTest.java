package org.metabit.platform.support.config.impl.format.javaproperties;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;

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

public class JavaPropertiesCommentTest
{
    @Test
    public void testReadComments() throws Exception
        {
        FileJavaPropertiesFormat format = new FileJavaPropertiesFormat();
        Map<ConfigFeature, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_READING, true);
        format.testComponent(FactorySettings.of(values), ConfigLoggers.none());

        String properties = ""
                + "# leading comment line 1\n"
                + "# leading comment line 2\n"
                + "foo=bar\n";

        ByteArrayInputStream inputStream = new ByteArrayInputStream(properties.getBytes(StandardCharsets.UTF_8));
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), format, null);

        ConfigLayerInterface layer = format.readStream(inputStream, location);
        ConfigEntry entry = layer.getEntry("foo");
        assertNotNull(entry);
        assertEquals("bar", entry.getValueAsString());
        assertEquals("# leading comment line 1\n# leading comment line 2", entry.getComment());
        }

    @Test
    public void testWriteComments() throws Exception
        {
        FileJavaPropertiesFormat format = new FileJavaPropertiesFormat();
        Map<ConfigFeature, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_WRITING, true);
        format.testComponent(FactorySettings.of(values), ConfigLoggers.none());

        Path tempFile = Files.createTempFile("mConfigPropsCommentWriteTest", ".properties");
        try
            {
            ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), format, tempFile);
            JavaPropertiesConfigLayer layer = new JavaPropertiesConfigLayer(FactorySettings.of(values), location, format);

            ConfigEntry entry = layer.getEntry("newKey");
            assertNull(entry);

            // Create entry with comment
            ConfigEntry newEntry = new org.metabit.platform.support.config.spi.GenericConfigEntryLeaf("newKey", "newValue", ConfigEntryType.STRING, new org.metabit.platform.support.config.spi.ConfigEntryMetadata((ConfigStorageLocation)location));
            newEntry.setComment("this is a programmatic comment");
            layer.writeEntry(newEntry);
            layer.flush();

            String content = Files.readString(tempFile, StandardCharsets.UTF_8);
            assertTrue(content.contains("# this is a programmatic comment"), "Content should contain the comment");
            assertTrue(content.contains("newKey=newValue"), "Content should contain the key-value pair");
            }
        finally
            {
            Files.deleteIfExists(tempFile);
            }
        }

    @Test
    public void testMultiLineComments() throws Exception
        {
        FileJavaPropertiesFormat format = new FileJavaPropertiesFormat();
        Map<ConfigFeature, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_READING, true);
        format.testComponent(FactorySettings.of(values), ConfigLoggers.none());

        String properties = ""
                + "# Line 1\n"
                + "# Line 2\n"
                + "foo=bar\n";

        ByteArrayInputStream inputStream = new ByteArrayInputStream(properties.getBytes(StandardCharsets.UTF_8));
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), format, null);

        ConfigLayerInterface layer = format.readStream(inputStream, location);
        ConfigEntry entry = layer.getEntry("foo");
        assertEquals("# Line 1\n# Line 2", entry.getComment());
        }

    @Test
    public void testGlobalHeaderComments() throws Exception
        {
        FileJavaPropertiesFormat format = new FileJavaPropertiesFormat();
        Map<ConfigFeature, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_READING, true);
        format.testComponent(FactorySettings.of(values), ConfigLoggers.none());

        String properties = ""
                + "# Global Header\n"
                + "\n"
                + "# Entry Comment\n"
                + "foo=bar\n";

        ByteArrayInputStream inputStream = new ByteArrayInputStream(properties.getBytes(StandardCharsets.UTF_8));
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), format, null);

        JavaPropertiesConfigLayer layer = (JavaPropertiesConfigLayer) format.readStream(inputStream, location);
        assertEquals(List.of("# Global Header"), layer.internalGetGlobalHeaderComments());
        assertEquals("# Entry Comment", layer.getEntry("foo").getComment());
        }

    @Test
    public void testAppendProgrammaticComment() throws Exception
        {
        FileJavaPropertiesFormat format = new FileJavaPropertiesFormat();
        Map<ConfigFeature, Object> values = new HashMap<>();
        values.put(ConfigFeature.COMMENTS_WRITING, true);
        values.put(ConfigFeature.COMMENTS_READING, false); // Scenario B: Preserve-Only
        format.testComponent(FactorySettings.of(values), ConfigLoggers.none());

        Path tempFile = Files.createTempFile("mConfigPropsAppendTest", ".properties");
        try
            {
            String initial = "# Existing Comment\nkey=value\n";
            Files.writeString(tempFile, initial);

            ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), format, tempFile);
            JavaPropertiesConfigLayer layer;
            try (java.io.InputStream in = Files.newInputStream(tempFile))
                { layer = (JavaPropertiesConfigLayer) format.readStream(in, location); }

            ConfigEntry entry = layer.getEntry("key");
            entry.setComment("New Comment");
            layer.writeEntry(entry);
            layer.flush();

            String content = Files.readString(tempFile);
            assertTrue(content.contains("# Existing Comment\n# New Comment\nkey=value"), "Should append new comment after existing one");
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
        @Override public URI getURIforConfigLocation(ConfigStorageLocation configLocation, String key, String optionalFragment) { return URI.create("test://properties"); }
        @Override public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation possibleSource, org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface layeredCfg) { }
        @Override public org.metabit.platform.support.config.interfaces.ConfigLayerInterface createConfigurationLayer(String configName, ConfigStorageLocation location, ConfigSchema configScheme, org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface layeredConfiguration) { return null; }
        @Override public java.util.Set<org.metabit.platform.support.config.ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location) { return Collections.emptySet(); }
        @Override public boolean hasChangedSincePreviousCheck(Object storageInstanceHandle) { return false; }
        @Override public void triggerChangeCheck(Object storageInstanceHandle) { }
        }
}
