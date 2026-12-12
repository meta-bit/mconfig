package org.metabit.platform.support.config.impl.format.yaml.snakeyaml;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.ConfigParseException;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigLoggers;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * SnakeYAML parse errors: position (1-based) in the message, the snippet of the content only in the parser detail.
 * SnakeYAML cannot tell the key at the error position.
 */
class SnakeYAMLParseErrorTest
{
    @Test
    void brokenContentReportsPositionButNotTheContent()
        {
        YAMLwithSnakeYAMLFormat format = new YAMLwithSnakeYAMLFormat();
        format.testComponent(FactorySettings.of(Map.of()), ConfigLoggers.none());
        String yaml = "db:\n  password: s3cr3t-VALUE: broken\n";

        ConfigParseException e = assertThrows(ConfigParseException.class,
                ()->format.readStream(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)), mock(ConfigStorageLocation.class)));
        assertFalse(e.getMessage().contains("s3cr3t"), e.getMessage());
        assertEquals(2, e.getLine(), e.getMessage());
        assertNull(e.getKeyPath());
        assertNotNull(e.getParserDetail());
        }
}
//___EOF___
