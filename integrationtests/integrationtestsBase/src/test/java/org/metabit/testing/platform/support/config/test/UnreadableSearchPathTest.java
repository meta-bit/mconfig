package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.Configuration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * a search path the caller may not enter (MLIB-194): with the default event level, it is reported once, it stays in
 * the search list, and its configuration is picked up once the permissions allow it, without a restart.
 * Linux/macOS only; skipped where permissions are not enforced (root).
 */
class UnreadableSearchPathTest
{
    private static final Set<PosixFilePermission> NONE = PosixFilePermissions.fromString("---------");
    private static final Set<PosixFilePermission> TRAVERSE_ONLY = PosixFilePermissions.fromString("--x------"); // the test runs as owner
    private static final Set<PosixFilePermission> FULL = PosixFilePermissions.fromString("rwx------");

    @TempDir
    Path tempDir;
    private Path restricted;
    private Path lower;

    @BeforeEach
    void setUp() throws IOException
        {
        restricted = tempDir.resolve("restricted");
        lower = tempDir.resolve("lower");
        Files.createDirectories(restricted);
        Files.createDirectories(lower);
        Files.write(restricted.resolve("svc.properties"), "mode=restricted\n".getBytes(StandardCharsets.UTF_8));
        Files.write(lower.resolve("svc.properties"), "mode=lower\n".getBytes(StandardCharsets.UTF_8));
        }

    @AfterEach
    void tearDown() throws IOException
        {
        if (restricted != null && Files.exists(restricted))
            { Files.setPosixFilePermissions(restricted, FULL); } // so @TempDir can clean up
        }

    private ConfigFactoryBuilder builder()
        {
        // default EVENTS_DETAIL_LEVEL (FAILURES_ONLY) on purpose: the report must not depend on raising it
        return ConfigFactoryBuilder.create("metabit", "unreadabletest")
                .setTestMode(true)
                .setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 100)
                .setFeature(ConfigFeature.TESTMODE_DIRECTORIES, Arrays.asList(
                        "USER:"+restricted.toAbsolutePath(),
                        "HOST:"+lower.toAbsolutePath()));
        }

    private static List<String> deniedLocations(ConfigFactory factory)
        {
        return factory.getEvents().stream()
                .filter(e->e.getKind() == ConfigEvent.Kind.SKIPPED_PERMISSION_DENIED)
                .map(e->e.getLocation() == null ? "" : e.getLocation().toLocationString())
                .collect(Collectors.toList());
        }

    private void restrict(Set<PosixFilePermission> permissions) throws IOException
        {
        Files.setPosixFilePermissions(restricted, permissions);
        Assumptions.assumeFalse(Files.isReadable(restricted), "running with rights that bypass permissions");
        }

    @Test
    void unreadableDirectoryIsReportedOnceAndStaysInTheSearchList() throws IOException
        {
        restrict(NONE);
        try (ConfigFactory factory = builder().build())
            {
            Configuration cfg = factory.getConfig("svc");
            assertEquals("lower", cfg.getString("mode"), "the lower scope supplies the value");

            factory.listAvailableConfigurations(); // discovery finds the same directory again
            List<String> denied = deniedLocations(factory);
            assertEquals(1, denied.size(), "reported once, at the default event level: "+denied);
            assertTrue(denied.get(0).contains("restricted"), denied.get(0));

            List<String> searchList = factory.getSearchList().stream().map(ConfigLocation::toLocationString).collect(Collectors.toList());
            assertTrue(searchList.stream().anyMatch(s->s.contains("restricted")), "unreadable directory kept in the search list: "+searchList);
            }
        }

    @Test
    void permissionFixIsPickedUpWithoutRestart() throws Exception
        {
        restrict(NONE);
        try (ConfigFactory factory = builder().build())
            {
            Configuration cfg = factory.getConfig("svc");
            assertEquals("lower", cfg.getString("mode"));
            // several watcher ticks (100 ms) while closed: the watcher must keep waiting, not fail or give up
            Thread.sleep(600);
            assertEquals("lower", cfg.getString("mode"));

            Files.setPosixFilePermissions(restricted, FULL);
            String seen = null;
            for (int i = 0; i < 50 && !"restricted".equals(seen); i++)
                {
                Thread.sleep(100);
                seen = cfg.getString("mode");
                }
            assertEquals("restricted", seen, "the directory became readable; its file must be read");
            }
        }

    @Test
    void directoryWithoutListPermissionIsReadByNameAndNotReported() throws IOException
        {
        restrict(TRAVERSE_ONLY); // 0711: may enter, may not list
        try (ConfigFactory factory = builder().build())
            {
            assertEquals("restricted", factory.getConfig("svc").getString("mode"));
            assertTrue(deniedLocations(factory).isEmpty(), "files readable by name; nothing is missing: "+deniedLocations(factory));
            }
        }
}
//___EOF___
