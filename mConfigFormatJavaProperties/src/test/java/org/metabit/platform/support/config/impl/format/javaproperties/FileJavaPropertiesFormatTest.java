package org.metabit.platform.support.config.impl.format.javaproperties;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigScope;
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
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class FileJavaPropertiesFormatTest
{
    @Test
    public void testGetFormatID()
        {
        FileJavaPropertiesFormat format = new FileJavaPropertiesFormat();
        assertEquals("properties", format.getFormatID());
        }

    @Test
    public void testGetFilenameExtensions()
        {
        FileJavaPropertiesFormat format = new FileJavaPropertiesFormat();
        assertTrue(format.getFilenameExtensions().contains(".properties"));
        }

    @Test
    public void testReadStream() throws Exception
        {
        FileJavaPropertiesFormat format = new FileJavaPropertiesFormat();
        format.testComponent(FactorySettings.of(Map.of()), ConfigLoggers.none());

        String properties = "foo=bar\n" +
                           "nested/key=value\n";

        ByteArrayInputStream inputStream = new ByteArrayInputStream(properties.getBytes(StandardCharsets.UTF_8));
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), format, null);

        ConfigLayerInterface layer = format.readStream(inputStream, location);

        assertNotNull(layer);
        assertEquals("bar", layer.getEntry("foo").getValueAsString());
        assertEquals("value", layer.getEntry("nested/key").getValueAsString());
        }

    @Test
    public void testCommentsRoundTrip() throws Exception
        {
        FileJavaPropertiesFormat format = new FileJavaPropertiesFormat();
        format.testComponent(FactorySettings.of(Map.of()), ConfigLoggers.none());

        String properties = ""
                + "# top comment\n"
                + "foo=bar\n"
                + "! mid comment\n"
                + "key\\ with\\ spaces: value\n";

        Path tempFile = Files.createTempFile("mConfigPropsTest", ".properties");
        try
            {
            Files.writeString(tempFile, properties, StandardCharsets.UTF_8);
            ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), format, tempFile);
            ConfigLayerInterface layer;
            try (java.io.InputStream in = Files.newInputStream(tempFile))
                { layer = format.readStream(in, location); }
            assertNotNull(layer);
            format.writeFile(layer);

            List<String> lines = Files.readAllLines(tempFile, StandardCharsets.UTF_8);
            String joined = String.join("\n", lines);
            assertTrue(joined.contains("# top comment"));
            assertTrue(joined.contains("foo=bar"));
            assertTrue(joined.contains("! mid comment"));
            assertTrue(joined.contains("key\\ with\\ spaces=value"));
            }
        finally
            {
            Files.deleteIfExists(tempFile);
            }
        }

    private static final class TestStorage implements ConfigStorageInstance
        {
        @Override
        public String getProviderID()
            {
            return "test";
            }

        @Override
        public String getInstanceID()
            {
            return "test";
            }

        @Override
        public boolean init(org.metabit.platform.support.config.interfaces.ConfigFactoryContext ctx)
            {
            return true;
            }

        @Override
        public void close()
            {
            }

        @Override
        public boolean isGenerallyWriteable()
            {
            return true;
            }

        @Override
        public URI getURIforConfigLocation(ConfigStorageLocation configLocation, String key, String optionalFragment)
            {
            return URI.create("test://properties");
            }

        @Override
        public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation possibleSource, org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface layeredCfg)
            {
            }

        @Override
        public org.metabit.platform.support.config.interfaces.ConfigLayerInterface createConfigurationLayer(String configName, ConfigStorageLocation location, ConfigSchema configScheme, org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface layeredConfiguration)
            {
            return null;
            }

        @Override
        public java.util.Set<org.metabit.platform.support.config.ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location)
            {
            return Collections.emptySet();
            }

        @Override
        public boolean hasChangedSincePreviousCheck(Object storageInstanceHandle)
            {
            return false;
            }

        @Override
        public void triggerChangeCheck(Object storageInstanceHandle)
            {
            }
        }
}
