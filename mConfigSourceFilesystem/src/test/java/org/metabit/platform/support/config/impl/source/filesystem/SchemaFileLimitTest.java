package org.metabit.platform.support.config.impl.source.filesystem;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.source.filesystem.FilesystemFeatures;
import org.metabit.platform.support.config.spi.ConfigToolContexts;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

/** MLIB-181: schema files in the filesystem follow the rules for configuration files. */
class SchemaFileLimitTest
{
    private static final String JSON = "[{\"KEY\":\"port\",\"TYPE\":\"NUMBER\"}]"; // 32 bytes

    private static ConfigFactoryContext withLimit(int max)
        {
        return ConfigToolContexts.standalone(FactorySettings.of(Collections.singletonMap(FilesystemFeatures.MAX_SIZE, max)), null);
        }

    private static boolean hasEvent(ConfigFactoryContext ctx, String detailCode)
        {
        for (ConfigEvent e : ctx.getEvents())
            {
            if (detailCode.equals(e.getDetailCode()))
                { return true; }
            }
        return false;
        }

    @Test
    void schemaAtTheLimitIsRead(@TempDir Path tmp) throws Exception
        {
        Path file = tmp.resolve("app.mconfig-schema.json");
        Files.write(file, JSON.getBytes(StandardCharsets.UTF_8));
        assertEquals(JSON, FilesystemConfigSchemaProvider.readSchemaFile(file, withLimit(JSON.length())));
        }

    @Test
    void schemaOverTheLimitIsRefusedWithAnEvent(@TempDir Path tmp) throws Exception
        {
        Path file = tmp.resolve("app.mconfig-schema.json");
        Files.write(file, JSON.getBytes(StandardCharsets.UTF_8));
        ConfigFactoryContext ctx = withLimit(JSON.length()-1);
        assertNull(FilesystemConfigSchemaProvider.readSchemaFile(file, ctx));
        assertTrue(hasEvent(ctx, "FS_DISCOVERY_FILE_TOO_LARGE"));
        }

    @Test
    void fifoIsSkippedWithoutBlocking(@TempDir Path tmp) throws Exception
        {
        Path fifo = tmp.resolve("app.mconfig-schema.json");
        Assumptions.assumeTrue(makeFifo(fifo), "mkfifo not available");
        ConfigFactoryContext ctx = withLimit(1000);
        assertTimeoutPreemptively(Duration.ofSeconds(10), ()->assertNull(FilesystemConfigSchemaProvider.readSchemaFile(fifo, ctx)));
        assertTrue(hasEvent(ctx, "FS_DISCOVERY_NOT_REGULAR_FILE"));
        }

    @Test
    void linkToAnEndlessDeviceIsSkipped(@TempDir Path tmp) throws Exception
        {
        Path zero = Paths.get("/dev/zero");
        Assumptions.assumeTrue(Files.exists(zero), "no /dev/zero");
        Path link = tmp.resolve("app.mconfig-schema.json");
        Files.createSymbolicLink(link, zero);
        ConfigFactoryContext ctx = withLimit(1000);
        assertTimeoutPreemptively(Duration.ofSeconds(10), ()->assertNull(FilesystemConfigSchemaProvider.readSchemaFile(link, ctx)));
        assertTrue(hasEvent(ctx, "FS_DISCOVERY_NOT_REGULAR_FILE"));
        }

    /** @return true if a FIFO was made (Linux and other Unix systems with mkfifo) */
    static boolean makeFifo(Path path)
        {
        try
            {
            Process p = new ProcessBuilder("mkfifo", path.toString()).redirectErrorStream(true).start();
            return p.waitFor() == 0 && Files.exists(path);
            }
        catch (Exception e)
            {
            return false;
            }
        }
}
//___EOF___
