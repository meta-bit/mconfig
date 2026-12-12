package org.metabit.platform.support.config.impl.format.json.jackson;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class JSON5withJacksonFormatTest {

    @Test
    void testJSON5Parsing() throws Exception {
        JSON5withJacksonFormat format = new JSON5withJacksonFormat();
        format.testComponent(FactorySettings.of(Map.of()), ConfigLoggers.none());

        String json5 = "{\n" +
                "  // comments\n" +
                "  unquoted: 'single quotes',\n" +
                "  trailing: \"comma\",\n" +
                "  leadingDot: 0.5,\n" +
                "  plusSign: 10\n" +
                "}";

        InputStream is = new ByteArrayInputStream(json5.getBytes(StandardCharsets.UTF_8));
        ConfigStorageLocation location = mock(ConfigStorageLocation.class);

        ConfigLayerInterface layer = format.readStream(is, location);
        if (layer == null) {
            System.out.println("[DEBUG_LOG] layer is null in test");
        }
        assertNotNull(layer);
        assertEquals("single quotes", layer.getEntry("unquoted").getValueAsString());
        assertEquals("comma", layer.getEntry("trailing").getValueAsString());
        assertEquals("0.5", layer.getEntry("leadingDot").getValueAsString());
        assertEquals("10", layer.getEntry("plusSign").getValueAsString());
    }
}
