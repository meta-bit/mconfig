package org.metabit.platform.support.config.impl.format.yaml.snakeyaml;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class YAMLwithSnakeYAMLFormatTest
{
    @Test
    public void testReadYAMLFromResources() throws Exception
        {
        // Use ConfigFactoryBuilder in test mode to discover the YAML file in resources
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "yamltest");
        builder.setFeature(ConfigFeature.TEST_MODE, true);
        
        try (ConfigFactory factory = builder.build())
            {
            Configuration config = factory.getConfig("testConfig");
            assertNotNull(config);
            
            // Check basic entry retrieval
            assertEquals("YAML Test App", config.getString("name"));
            assertEquals("1.2.3", config.getString("version"));
            assertEquals("true", config.getString("enabled"));
            assertEquals("42", config.getString("count"));
            assertEquals("value", config.getString("nested/key"));

            // Use ConfigCursor and POJO mapping
            ConfigCursor cursor = config.getConfigCursor();
            assertNotNull(cursor);
            
            YAMLTestPojo pojo = new YAMLTestPojo();
            int mapped = cursor.copyMapToObject(pojo, "set", "");
            
            assertTrue(mapped >= 4, "Should have mapped at least 4 entries (name, version, enabled, count)");
            assertEquals("YAML Test App", pojo.getName());
            assertEquals("1.2.3", pojo.getVersion());
            assertTrue(pojo.isEnabled());
            assertEquals(42, pojo.getCount());
            }
        }

    @Test
    public void testReadYAML() throws Exception
        {
        YAMLwithSnakeYAMLFormat format = new YAMLwithSnakeYAMLFormat();
        format.testComponent(FactorySettings.of(Map.of()), ConfigLoggers.console());

        String yaml = "foo: bar\n" +
                      "nested:\n" +
                      "  key: value\n" +
                      "number: 42\n" +
                      "bool: true";
        
        ByteArrayInputStream inputStream = new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8));
        ConfigStorageInstance mockStorage = Mockito.mock(ConfigStorageInstance.class);
        Mockito.when(mockStorage.getInstanceID()).thenReturn("mock");
        Mockito.when(mockStorage.getProviderID()).thenReturn("mock");

        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, mockStorage, format, null);
        
        ConfigLayerInterface layer = format.readStream(inputStream, location);
        
        assertNotNull(layer);
        assertEquals("bar", layer.getEntry("foo").getValueAsString());
        assertEquals("value", layer.getEntry("nested/key").getValueAsString());
        assertEquals("42", layer.getEntry("number").getValueAsString());
        assertEquals("true", layer.getEntry("bool").getValueAsString());
        }

    /** the YAML 1.1 resolver tags yes/no/on/off as bool; Boolean.valueOf() used to read "yes" and "on" as false. */
    @Test
    public void yaml11BooleanLiteralsKeepTheirMeaning() throws Exception
        {
        YAMLwithSnakeYAMLFormat format = new YAMLwithSnakeYAMLFormat();
        format.testComponent(FactorySettings.of(Map.of()), ConfigLoggers.console());
        String yaml = "a: yes\nb: On\nc: NO\nd: off\ne: True\nf: 'yes'\n";
        ConfigStorageInstance mockStorage = Mockito.mock(ConfigStorageInstance.class);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, mockStorage, format, null);

        ConfigLayerInterface layer = format.readStream(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)), location);

        assertEquals(Boolean.TRUE, layer.getEntry("a").getValueAsBoolean());
        assertEquals(Boolean.TRUE, layer.getEntry("b").getValueAsBoolean());
        assertEquals(Boolean.FALSE, layer.getEntry("c").getValueAsBoolean());
        assertEquals(Boolean.FALSE, layer.getEntry("d").getValueAsBoolean());
        assertEquals(Boolean.TRUE, layer.getEntry("e").getValueAsBoolean());
        assertEquals("yes", layer.getEntry("f").getValueAsString(), "quoted: a string");
        }

    @Test
    public void testGetFilenameExtensions()
        {
        YAMLwithSnakeYAMLFormat format = new YAMLwithSnakeYAMLFormat();
        assertTrue(format.getFilenameExtensions().contains(".yaml"));
        assertTrue(format.getFilenameExtensions().contains(".yml"));
        }

    @Test
    public void testGetFormatID()
        {
        YAMLwithSnakeYAMLFormat format = new YAMLwithSnakeYAMLFormat();
        assertEquals("YAMLwithSnakeYAML", format.getFormatID());
        }
}
