package org.metabit.platform.support.config.impl.format.yaml.jackson;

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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class YAMLwithJacksonFormatTest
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

            // Use ConfigCursor and POJO mapping (as seen in ConfigMapper tests)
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
        YAMLwithJacksonFormat format = new YAMLwithJacksonFormat();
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

    @Test
    public void testGetFilenameExtensions()
        {
        YAMLwithJacksonFormat format = new YAMLwithJacksonFormat();
        assertTrue(format.getFilenameExtensions().contains(".yaml"));
        assertTrue(format.getFilenameExtensions().contains(".yml"));
        }

    @Test
    public void testGetFormatID()
        {
        YAMLwithJacksonFormat format = new YAMLwithJacksonFormat();
        assertEquals("YAMLwithJackson", format.getFormatID());
        }
}
