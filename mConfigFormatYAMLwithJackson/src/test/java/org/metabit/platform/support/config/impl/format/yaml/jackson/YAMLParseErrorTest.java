package org.metabit.platform.support.config.impl.format.yaml.jackson;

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
 * Parse errors are thrown as ConfigParseException: position in the message, the parser's quote of the content only in
 * the parser detail.
 */
class YAMLParseErrorTest
{
    private static YAMLwithJacksonFormat format()
        {
        YAMLwithJacksonFormat format = new YAMLwithJacksonFormat();
        format.testComponent(FactorySettings.of(Map.of()), ConfigLoggers.none());
        return format;
        }

    @Test
    void brokenContentReportsPositionButNotTheContent()
        {
        String yaml = "db:\n  password: \"s3cr3t-VALUE\n  host: x\n";
        ConfigParseException e = assertThrows(ConfigParseException.class,
                ()->format().readStream(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)), mock(ConfigStorageLocation.class)));
        assertFalse(e.getMessage().contains("s3cr3t"), e.getMessage());
        assertTrue(e.getLine() > 0, e.getMessage());
        assertNotNull(e.getParserDetail());
        }

    @Test
    void emptyContentGivesAnEmptyLayer() throws Exception
        {
        assertNotNull(format().readStream(new ByteArrayInputStream(new byte[0]), mock(ConfigStorageLocation.class)));
        }
}
//___EOF___
