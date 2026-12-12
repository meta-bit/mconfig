package org.metabit.platform.support.config.impl.format.ini;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.ConfigEntryType;
import org.metabit.platform.support.config.ConfigParseException;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * INI content is UTF-8 whatever the platform charset (MLIB-138, CodeQL). The surefire execution
 * {@code non-utf8-default-charset} runs this class with {@code -Dfile.encoding=ISO-8859-1}; there the old code
 * read "ä" as two characters and wrote "€" as "?".
 */
class INICharsetTest
{
    private static final String TEXT = "Grüße, 5 € – ok";

    @TempDir
    Path dir;

    @Test
    void readsUtf8FromFileAndStream() throws Exception
        {
        byte[] content = ("[greeting]\ntext="+TEXT+"\n").getBytes(StandardCharsets.UTF_8);
        Path file = Files.write(dir.resolve("greeting.ini"), content);
        INIFileFormat format = format();
        try (InputStream in = Files.newInputStream(file))
            {
            assertEquals(TEXT, format.readStream(in, new INIMalformedLineTest.TestConfigLocation().child(format, file)).getEntry("greeting/text").getValueAsString());
            }
        assertEquals(TEXT, format.readStream(new ByteArrayInputStream(content), new INIMalformedLineTest.TestConfigLocation()).getEntry("greeting/text").getValueAsString());
        }

    /** malformed UTF-8 is refused, not silently replaced (the file path did so before 0.9.0; the stream path now too) */
    @Test
    void refusesMalformedUtf8()
        {
        byte[] content = {'[', 'a', ']', '\n', 'k', '=', (byte) 0xC3, (byte) 0x28, '\n'};
        INIFileFormat format = format();
        assertThrows(ConfigParseException.class,
                () -> format.readStream(new ByteArrayInputStream(content), new INIMalformedLineTest.TestConfigLocation()));
        }

    @Test
    void writesUtf8() throws Exception
        {
        Path file = dir.resolve("out.ini");
        Files.write(file, new byte[0]);
        INIFileFormat format = format();
        INIConfigLayer layer = new INIConfigLayer(FactorySettings.of(Map.of()),new INIMalformedLineTest.TestConfigLocation().child(format, file), format);
        layer.writeEntry(new GenericConfigEntryLeaf("greeting/text", TEXT, ConfigEntryType.STRING, null));
        format.writeFile(layer);
        String written = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        assertTrue(written.contains("text="+TEXT), written);
        }

    @Test
    void reportsWhichCharsetThisRunUses()
        {
        // documents the run; the non-UTF-8 execution is what makes the two tests above meaningful
        System.out.println("INICharsetTest: default charset "+Charset.defaultCharset());
        assertNotNull(Charset.defaultCharset());
        }

    private static INIFileFormat format()
        {
        INIFileFormat format = new INIFileFormat();
        format.testComponent(FactorySettings.of(Map.of()), ConfigLoggers.none());
        return format;
        }
}
//___EOF___
