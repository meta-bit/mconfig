package org.metabit.platform.support.config.impl.format.yaml.snakeyaml;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.ConfigEntryType;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * YAML content is UTF-8 (or UTF-16/32 by byte order mark) whatever the platform charset (MLIB-138, CodeQL).
 * The surefire execution {@code non-utf8-default-charset} runs this class with {@code -Dfile.encoding=ISO-8859-1}.
 */
class SnakeYAMLCharsetTest
{
    private static final String TEXT = "Grüße, 5 € – ok";

    @TempDir
    Path dir;

    @Test
    void readsUtf8FromFileAndStream() throws Exception
        {
        byte[] content = ("greeting: \""+TEXT+"\"\n").getBytes(StandardCharsets.UTF_8);
        Path file = Files.write(dir.resolve("greeting.yaml"), content);
        YAMLwithSnakeYAMLFormat format = format();
        assertEquals(TEXT, read(format, file).getEntry("greeting").getValueAsString());
        assertEquals(TEXT, format.readStream(new ByteArrayInputStream(content), location(null)).getEntry("greeting").getValueAsString());
        }

    @Test
    void readsUtf8WithByteOrderMark() throws Exception
        {
        byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] text = ("greeting: \""+TEXT+"\"\n").getBytes(StandardCharsets.UTF_8);
        byte[] content = new byte[bom.length+text.length];
        System.arraycopy(bom, 0, content, 0, bom.length);
        System.arraycopy(text, 0, content, bom.length, text.length);
        assertEquals(TEXT, format().readStream(new ByteArrayInputStream(content), location(null)).getEntry("greeting").getValueAsString());
        }

    @Test
    void writesUtf8() throws Exception
        {
        Path file = Files.write(dir.resolve("out.yaml"), "greeting: x\n".getBytes(StandardCharsets.UTF_8));
        YAMLwithSnakeYAMLFormat format = format();
        ConfigLayerInterface layer = read(format, file);
        layer.writeEntry(new GenericConfigEntryLeaf("greeting", TEXT, ConfigEntryType.STRING, null));
        format.writeFile(layer);
        String written = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        assertTrue(written.contains(TEXT), written);
        }

    @Test
    void reportsWhichCharsetThisRunUses()
        {
        System.out.println("SnakeYAMLCharsetTest: default charset "+Charset.defaultCharset());
        assertNotNull(Charset.defaultCharset());
        }

    private static YAMLwithSnakeYAMLFormat format()
        {
        YAMLwithSnakeYAMLFormat format = new YAMLwithSnakeYAMLFormat();
        format.testComponent(FactorySettings.of(Map.of()), ConfigLoggers.none());
        return format;
        }

    /** as the files storage does: it opens the file, the location carries the file's path */
    private ConfigLayerInterface read(YAMLwithSnakeYAMLFormat format, Path file) throws Exception
        {
        try (java.io.InputStream in = Files.newInputStream(file))
            { return format.readStream(in, location(file)); }
        }

    private ConfigStorageLocation location(Path file)
        {
        ConfigStorageInstance storage = Mockito.mock(ConfigStorageInstance.class);
        return ConfigStorageLocations.of(ConfigScope.SESSION, storage, format(), file);
        }
}
//___EOF___
