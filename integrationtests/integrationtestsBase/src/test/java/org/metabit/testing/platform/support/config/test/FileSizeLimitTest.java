package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.source.filesystem.FilesSource;
import org.metabit.platform.support.config.source.filesystem.FilesystemFeatures;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-181: configuration files are read through a bounded stream, regular files only. Realistic input: .properties
 * files in a USER directory (the fallback) and a SESSION directory (the file under test).
 */
class FileSizeLimitTest
{
    private static final String CONTENT = "color=green\n"; // 12 bytes

    private static ConfigFactoryBuilder builder(Path userDir, Path sessionDir, int maxSize) throws ConfigCheckedException
        {
        return ConfigFactoryBuilder.create("metabit", "FILE_SIZE_LIMIT_TEST")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toAbsolutePath().toString()))
                .setFeature(FilesystemFeatures.MAX_SIZE, maxSize)
                .addSource(FilesSource.directory(sessionDir).scope(ConfigScope.SESSION).build());
        }

    private static Path dirs(Path tmp) throws Exception
        {
        Files.createDirectories(tmp.resolve("user"));
        Files.createDirectories(tmp.resolve("session"));
        Files.write(tmp.resolve("user/limit.properties"), "color=blue\n".getBytes(StandardCharsets.UTF_8));
        return tmp;
        }

    private static boolean hasEvent(Configuration cfg, String detailCode)
        {
        for (ConfigEvent e : cfg.getEvents())
            {
            if (detailCode.equals(e.getDetailCode()))
                { return true; }
            }
        return false;
        }

    @Test
    void fileAtTheLimitIsRead(@TempDir Path tmp) throws Exception
        {
        dirs(tmp);
        Files.write(tmp.resolve("session/limit.properties"), CONTENT.getBytes(StandardCharsets.UTF_8));
        try (ConfigFactory factory = builder(tmp.resolve("user"), tmp.resolve("session"), CONTENT.length()).build())
            {
            assertEquals("green", factory.getConfig("limit").getString("color"));
            }
        }

    @Test
    void fileOneByteOverTheLimitIsRefusedAsAWhole(@TempDir Path tmp) throws Exception
        {
        dirs(tmp);
        Files.write(tmp.resolve("session/limit.properties"), CONTENT.getBytes(StandardCharsets.UTF_8));
        try (ConfigFactory factory = builder(tmp.resolve("user"), tmp.resolve("session"), CONTENT.length()-1).build())
            {
            Configuration cfg = factory.getConfig("limit");
            assertEquals("blue", cfg.getString("color"), "no partial layer: the lower scope supplies the value");
            assertTrue(hasEvent(cfg, "FS_DISCOVERY_FILE_TOO_LARGE"));
            }
        }

    @Test
    void largeFileUnderTheDefaultLimitIsRead(@TempDir Path tmp) throws Exception
        {
        dirs(tmp);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 20000; i++)
            { sb.append("key").append(i).append("=value ").append(i).append('\n'); }
        sb.append(CONTENT);
        Files.write(tmp.resolve("session/limit.properties"), sb.toString().getBytes(StandardCharsets.UTF_8));
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "FILE_SIZE_LIMIT_TEST")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(tmp.resolve("user").toAbsolutePath().toString()))
                .addSource(FilesSource.directory(tmp.resolve("session")).scope(ConfigScope.SESSION).build()).build())
            {
            assertEquals("green", factory.getConfig("limit").getString("color"));
            }
        }

    @Test
    void fifoNamedLikeAConfigFileDoesNotBlock(@TempDir Path tmp) throws Exception
        {
        dirs(tmp);
        Path fifo = tmp.resolve("session/limit.properties");
        Assumptions.assumeTrue(makeFifo(fifo), "mkfifo not available");
        assertTimeoutPreemptively(Duration.ofSeconds(20), ()->
            {
            try (ConfigFactory factory = builder(tmp.resolve("user"), tmp.resolve("session"), 1000).build())
                {
                Configuration cfg = factory.getConfig("limit");
                assertEquals("blue", cfg.getString("color"));
                assertTrue(hasEvent(cfg, "FS_DISCOVERY_NOT_REGULAR_FILE"));
                }
            });
        }

    @Test
    void linkToDevZeroIsRefused(@TempDir Path tmp) throws Exception
        {
        Assumptions.assumeTrue(Files.exists(Paths.get("/dev/zero")), "no /dev/zero");
        dirs(tmp);
        Files.createSymbolicLink(tmp.resolve("session/limit.properties"), Paths.get("/dev/zero"));
        assertTimeoutPreemptively(Duration.ofSeconds(20), ()->
            {
            try (ConfigFactory factory = builder(tmp.resolve("user"), tmp.resolve("session"), 1000).build())
                {
                Configuration cfg = factory.getConfig("limit");
                assertEquals("blue", cfg.getString("color"));
                assertTrue(hasEvent(cfg, "FS_DISCOVERY_NOT_REGULAR_FILE"));
                }
            });
        }

    @Test
    void fifoAsADotDFragmentIsReported(@TempDir Path tmp) throws Exception
        {
        dirs(tmp);
        Files.createDirectories(tmp.resolve("session/limit.d"));
        Path fifo = tmp.resolve("session/limit.d/10-extra.properties");
        Assumptions.assumeTrue(makeFifo(fifo), "mkfifo not available");
        assertTimeoutPreemptively(Duration.ofSeconds(20), ()->
            {
            try (ConfigFactory factory = builder(tmp.resolve("user"), tmp.resolve("session"), 1000).build())
                {
                Configuration cfg = factory.getConfig("limit");
                assertEquals("blue", cfg.getString("color"));
                assertTrue(hasEvent(cfg, "FS_DISCOVERY_NOT_REGULAR_FILE"));
                }
            });
        }

    private static boolean makeFifo(Path path)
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
