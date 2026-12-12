package org.metabit.platform.support.config.impl.source.filesystem;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.spi.ConfigToolContexts;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-181: schema files are decoded as UTF-8, whatever the platform charset. The surefire execution
 * {@code non-utf8-default-charset} runs this class again with {@code -Dfile.encoding=ISO-8859-1}.
 */
class SchemaFileCharsetTest
{
    @Test
    void nonAsciiDescriptionIsReadAsUtf8(@TempDir Path tmp) throws Exception
        {
        String json = "[{\"KEY\":\"greeting\",\"TYPE\":\"STRING\",\"DESCRIPTION\":\"Grüße, 日本, €\"}]";
        Path file = tmp.resolve("app.mconfig-schema.json");
        Files.write(file, json.getBytes(StandardCharsets.UTF_8));
        assertEquals(json, FilesystemConfigSchemaProvider.readSchemaFile(file, ConfigToolContexts.standalone(null, null)));
        }

    @Test
    void invalidUtf8IsRefusedNotReplaced(@TempDir Path tmp) throws Exception
        {
        Path file = tmp.resolve("app.mconfig-schema.json");
        Files.write(file, new byte[]{'[', (byte) 0xC3, (byte) 0x28, ']'}); // broken two-byte sequence
        assertNull(FilesystemConfigSchemaProvider.readSchemaFile(file, ConfigToolContexts.standalone(null, null)));
        }
}
//___EOF___
