package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.source.filesystem.FilesystemFeatures;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@code UPDATE_CHECK_FREQUENCY_MS = 0}: no background thread, changes are checked when a value is read, so a changed
 * file is seen by the next reads. Before 0.9.1 the file watcher had no timer in this mode either, so a changed file
 * was never seen.
 * <p>
 * Realistic input: a properties file changed while the program runs, read in a loop as a request handler would.
 */
class ChangeCheckOnReadTest
{
    @Test
    void aChangedFileIsSeenOnRead() throws Exception
        {
        Path dir = Files.createTempDirectory("changeOnRead_");
        Path file = dir.resolve("onread.properties");
        Files.write(file, "key=before\n".getBytes(StandardCharsets.UTF_8));
        try (ConfigFactory f = ConfigFactoryBuilder.create("metabit", "changeOnReadTest")
                .setFeature(FilesystemFeatures.ADDITIONAL_RUNTIME_DIRECTORIES, List.of(dir.toAbsolutePath().toString()))
                .setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 0)
                .build())
            {
            Configuration cfg = f.getConfig("onread");
            assertEquals("before", cfg.getString("key"));

            Files.write(file, "key=after\n".getBytes(StandardCharsets.UTF_8));

            String seen = cfg.getString("key");
            long deadline = System.currentTimeMillis()+10_000;
            while (!"after".equals(seen) && System.currentTimeMillis() < deadline)
                {
                Thread.sleep(50); // the watch service reports the change shortly after the write
                seen = cfg.getString("key");
                }
            assertEquals("after", seen, "the change is seen on read, without a background thread");
            }
        }
}
//___EOF___
