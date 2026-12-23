package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-191: in test mode with explicit test directories, a write at their scope lands in a test directory, also when a
 * bundled test file of the source tree holds the key. Realistic input: this module's
 * src/test/resources/config/USER/testconfig.properties holds testdata=user scope.
 */
class TestModeWriteTargetTest
{
    private static final Path BUNDLED = Paths.get("src", "test", "resources", "config", "USER", "testconfig.properties");

    private Path userDir;

    @BeforeEach
    void setUp() throws IOException
        {
        userDir = Files.createTempDirectory("mconfig-tm-user");
        }

    @AfterEach
    void tearDown() throws IOException
        {
        if (userDir == null || !Files.exists(userDir)) return;
        try (Stream<Path> paths = Files.walk(userDir))
            { paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete); }
        }

    @Test
    void keyHeldByABundledTestFileIsWrittenToTheTestDirectory() throws Exception
        {
        byte[] before = Files.readAllBytes(BUNDLED);
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "TEST_MODE_WRITE_TARGET_TEST")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toAbsolutePath().toString()))
                .build())
            {
            Configuration cfg = factory.getConfig("testconfig");
            assertEquals("user scope", cfg.getString("testdata"), "test setup: the bundled test file holds the key");

            ConfigLocation target = cfg.findWriteTarget("testdata", ConfigScope.USER);
            cfg.put("testdata", "changed by the test", ConfigScope.USER);

            assertEquals("changed by the test", cfg.getString("testdata"), "the written value is the one read");
            ConfigStorageLocation written = (ConfigStorageLocation) cfg.getConfigEntryFromFullKey("testdata", EnumSet.of(ConfigScope.USER)).getLocation();
            assertTrue(((Path) written.getHandle()).toAbsolutePath().startsWith(userDir.toAbsolutePath()), "written outside the test directory: "+written);
            assertEquals(target, written.getParent(), "findWriteTarget() named the place put() wrote to");
            }
        finally
            {
            byte[] after = Files.readAllBytes(BUNDLED);
            if (!Arrays.equals(before, after))
                {
                Files.write(BUNDLED, before); // keep the source tree clean for the next run
                fail("put() changed the bundled test file "+BUNDLED);
                }
            }
        }
}
//___EOF___
