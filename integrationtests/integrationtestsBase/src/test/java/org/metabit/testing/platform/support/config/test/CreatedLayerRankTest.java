package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * MLIB-191 F1: a layer created by {@code put()} must rank the same in the running process as after a restart.
 * Realistic input: two HOST test directories; the higher one holds the key in a read-only .properties file, the lower
 * one is empty and writable. In test mode with test directories, {@code put()} first creates the layer in a test
 * directory of the scope; it uses the same {@code tryToCreateConfigLayer()} and {@code add()} as the normal path.
 */
class CreatedLayerRankTest
{
    private Path lowDir;
    private Path highDir;

    @BeforeEach
    void setUp() throws IOException
        {
        lowDir = Files.createTempDirectory("mconfig-rank-low");
        highDir = Files.createTempDirectory("mconfig-rank-high");
        }

    @AfterEach
    void tearDown() throws IOException
        {
        for (Path dir : new Path[]{lowDir, highDir})
            {
            if (dir == null || !Files.exists(dir)) continue;
            try (Stream<Path> paths = Files.walk(dir))
                {
                paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(f->
                    {
                    f.setWritable(true);
                    f.delete();
                    });
                }
            }
        }

    /** the first test directory listed ranks highest; the precondition in the test checks this. */
    private ConfigFactory factory() throws ConfigCheckedException
        {
        return ConfigFactoryBuilder.create("metabit", "CREATED_LAYER_RANK_TEST")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.HOST, List.of(highDir.toAbsolutePath().toString(), lowDir.toAbsolutePath().toString()))
                .build();
        }

    @Test
    void createdLayerRanksTheSameAfterARestart() throws Exception
        {
        Path highFile = highDir.resolve("rank.properties");
        Files.write(highFile, List.of("color=blue"), StandardCharsets.UTF_8);

        // precondition: the order of the two directories is the one assumed above
        Files.write(lowDir.resolve("rank.properties"), List.of("probe=low"), StandardCharsets.UTF_8);
        Files.write(highFile, List.of("color=blue", "probe=high"), StandardCharsets.UTF_8);
        try (ConfigFactory probe = factory())
            { assertEquals("high", probe.getConfig("rank").getString("probe"), "test setup: the first test directory ranks higher"); }
        Files.delete(lowDir.resolve("rank.properties"));
        Files.write(highFile, List.of("color=blue"), StandardCharsets.UTF_8);
        assertTrue(highFile.toFile().setWritable(false), "test setup: make the higher file read-only");
        assumeFalse(Files.isWritable(highFile), "running with rights that bypass permissions (e.g. root)");

        String valueInProcess;
        Path created = lowDir.resolve("rank.properties");
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("rank");
            assertEquals("blue", cfg.getString("color"));
            ConfigWriteResult result = cfg.put("color", "green", ConfigScope.HOST);
            assertTrue(Files.exists(created), "the new layer is created in the lower, writable directory; "+result);
            valueInProcess = cfg.getString("color");
            }

        try (ConfigFactory restarted = factory())
            {
            Configuration cfg = restarted.getConfig("rank");
            assertEquals(valueInProcess, cfg.getString("color"),
                    "the value read in the running process after put() must be the one read after a restart; trace: "
                    +cfg.getEntryTrace("color", EnumSet.of(ConfigScope.HOST)));
            }
        }

    /**
     * Without a preferred creation location, a new file goes into the highest-ranked writable location of the scope
     * (before 0.9.1: the lowest, so new HOST files landed in /etc/&lt;app&gt;). Realistic input: two empty, writable
     * HOST test directories.
     */
    @Test
    void newFileGoesToTheHighestRankedWritableLocation() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("rank");
            ConfigLocation target = cfg.findWriteTarget("color", ConfigScope.HOST);
            ConfigWriteResult result = cfg.put("color", "green", ConfigScope.HOST);
            assertTrue(result.isCreated());
            assertTrue(Files.exists(highDir.resolve("rank.properties")), "created in the higher directory");
            assertFalse(Files.exists(lowDir.resolve("rank.properties")), "not in the lower one");
            assertEquals(target, ((org.metabit.platform.support.config.interfaces.ConfigStorageLocation) result.getLocation()).getParent(),
                    "findWriteTarget() named the same place");
            }
        }

    /**
     * Explicit test directories are intentional overrides: they rank above the bundled test resources of their scope.
     * Realistic input: this module's src/test/resources/config/USER/testconfig.properties holds testdata=user scope.
     */
    @Test
    void explicitTestDirectoryRanksAboveBundledTestResources() throws Exception
        {
        Files.write(highDir.resolve("testconfig.properties"), List.of("testdata=from the test directory"), StandardCharsets.UTF_8);
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "CREATED_LAYER_RANK_TEST")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(highDir.toAbsolutePath().toString()))
                .build())
            {
            Configuration cfg = factory.getConfig("testconfig");
            List<ConfigEntry> trace = cfg.getEntryTrace("testdata", EnumSet.of(ConfigScope.USER));
            assertEquals(2, trace.size(), "test setup: the bundled test resource holds the key too; trace: "+trace);
            assertEquals("from the test directory", cfg.getString("testdata"), "trace: "+trace);
            }
        }

    /**
     * A file changed while the program runs is read anew; its layer must keep its rank, and replace the old one.
     * Realistic input: both HOST test directories hold the key; the lower file changes at run time.
     */
    @Test
    void changedFileKeepsItsRank() throws Exception
        {
        Files.write(highDir.resolve("rank.properties"), List.of("color=blue"), StandardCharsets.UTF_8);
        Path lowFile = lowDir.resolve("rank.properties");
        Files.write(lowFile, List.of("color=red", "shape=round"), StandardCharsets.UTF_8);

        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "CREATED_LAYER_RANK_TEST")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.HOST, List.of(highDir.toAbsolutePath().toString(), lowDir.toAbsolutePath().toString()))
                .setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 100)
                .build())
            {
            Configuration cfg = factory.getConfig("rank");
            assertEquals("blue", cfg.getString("color"), "test setup: the first test directory ranks higher");
            assertEquals(2, cfg.getEntryTrace("color", EnumSet.of(ConfigScope.HOST)).size());

            CountDownLatch changed = new CountDownLatch(1);
            cfg.subscribeToUpdates(location->changed.countDown());
            Thread.sleep(1000); // let the watcher settle, as in TestFileChangeNotification
            Files.write(lowFile, List.of("color=purple", "shape=square"), StandardCharsets.UTF_8);
            assertTrue(changed.await(10, TimeUnit.SECONDS), "no change notification");
            Thread.sleep(300); // the layer is re-read on the same notification

            assertEquals("square", cfg.getString("shape"), "the changed file was read anew");
            List<ConfigEntry> trace = cfg.getEntryTrace("color", EnumSet.of(ConfigScope.HOST));
            assertEquals("blue", cfg.getString("color"), "the changed lower file must not override the higher one; trace: "+trace);
            assertEquals(2, trace.size(), "the re-read layer replaces the old one; trace: "+trace);
            }
        }
}
//___EOF___
