package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigScope;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Set;

public class ListConfigsTest
{
    @Test
    void testListConfigs() throws Exception
        {
        Path tempDir = Files.createTempDirectory("mconfig-test-list");
        try
            {
            Files.write(tempDir.resolve("config1.properties"), "key1=value1".getBytes());
            Files.write(tempDir.resolve("config2.bin"), new byte[]{1,2,3,4});
            Files.write(tempDir.resolve("not-a-config.txt"), "hello".getBytes());

            ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "test");
            builder.setTestMode(true);
            builder.setFeature(org.metabit.platform.support.config.ConfigFeature.TESTMODE_DIRECTORIES, Collections.singletonList("USER:" + tempDir.toAbsolutePath().toString()));
            // builder.setTestConfigPaths(ConfigScope.USER, Collections.singletonList(tempDir.toAbsolutePath().toString()));

            try (ConfigFactory factory = builder.build())
                {
                Set<org.metabit.platform.support.config.ConfigDiscoveryInfo> configs = factory.listAvailableConfigurations();
                boolean foundConfig1 = false;
                boolean foundConfig2 = false;
                boolean foundNotAConfig = false;

                for (org.metabit.platform.support.config.ConfigDiscoveryInfo info : configs)
                    {
                    System.out.println("[DEBUG_LOG] Discovered: " + info);
                    if ("config1".equals(info.getConfigName()))
                        {
                        foundConfig1 = true;
                        Assertions.assertEquals(ConfigScope.USER, info.getScope());
                        Assertions.assertEquals("properties", info.getFormatID());
                        }
                    else if ("config2".equals(info.getConfigName()))
                        {
                        foundConfig2 = true;
                        Assertions.assertEquals(ConfigScope.USER, info.getScope());
                        Assertions.assertEquals("binary_file", info.getFormatID());
                        }
                    else if ("not-a-config".equals(info.getConfigName()))
                        {
                        foundNotAConfig = true;
                        Assertions.assertEquals(ConfigScope.USER, info.getScope());
                        Assertions.assertEquals("text_file", info.getFormatID());
                        }
                    }

                Assertions.assertTrue(foundConfig1, "Should contain config1");
                Assertions.assertTrue(foundConfig2, "Should contain config2 (bin)");
                Assertions.assertTrue(foundNotAConfig, "Should contain not-a-config (txt)");
                }
            }
        finally
            {
            Files.deleteIfExists(tempDir.resolve("config1.properties"));
            Files.deleteIfExists(tempDir.resolve("config2.bin"));
            Files.deleteIfExists(tempDir.resolve("not-a-config.txt"));
            Files.delete(tempDir);
            }
        }

    /**
     * a search path that cannot be read for lack of access rights must be reported, not look empty.
     * Covers the directory itself without rights, and a directory below a parent without rights,
     * where the operating system cannot even tell whether it exists.
     */
    @Test
    void unreadableSearchPathIsReported() throws Exception
        {
        org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix"), "POSIX permissions required");
        Path tempDir = Files.createTempDirectory("mconfig-test-list-perm");
        Path noRights = tempDir.resolve("norights");
        Path closedParent = tempDir.resolve("closed");
        Path belowClosed = closedParent.resolve("inner");
        Path missing = tempDir.resolve("missing");
        java.util.Set<java.nio.file.attribute.PosixFilePermission> none = java.util.EnumSet.noneOf(java.nio.file.attribute.PosixFilePermission.class);
        java.util.Set<java.nio.file.attribute.PosixFilePermission> full = java.nio.file.attribute.PosixFilePermissions.fromString("rwx------");
        try
            {
            Files.createDirectories(noRights);
            Files.write(noRights.resolve("hidden.properties"), "k=v".getBytes());
            Files.createDirectories(belowClosed);
            Files.write(belowClosed.resolve("hidden2.properties"), "k=v".getBytes());
            Files.setPosixFilePermissions(noRights, none);
            Files.setPosixFilePermissions(closedParent, none);
            // root ignores permissions; the test means nothing then
            org.junit.jupiter.api.Assumptions.assumeFalse(Files.isReadable(noRights), "running with rights that bypass permissions");

            ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "test");
            builder.setTestMode(true);
            builder.setFeature(org.metabit.platform.support.config.ConfigFeature.EVENTS_DETAIL_LEVEL, "NORMAL");
            builder.setFeature(org.metabit.platform.support.config.ConfigFeature.TESTMODE_DIRECTORIES, java.util.Arrays.asList(
                    "USER:" + noRights.toAbsolutePath(),
                    "HOST:" + belowClosed.toAbsolutePath(),
                    "APPLICATION:" + missing.toAbsolutePath()));

            try (ConfigFactory factory = builder.build())
                {
                Set<org.metabit.platform.support.config.ConfigDiscoveryInfo> configs = factory.listAvailableConfigurations();
                Assertions.assertTrue(configs.stream().noneMatch(i -> i.getConfigName().startsWith("hidden")), "unreadable files listed: " + configs);

                java.util.List<String> denied = new java.util.ArrayList<>();
                for (org.metabit.platform.support.config.ConfigEvent event : factory.getEvents())
                    {
                    if (event.getKind() == org.metabit.platform.support.config.ConfigEvent.Kind.SKIPPED_PERMISSION_DENIED && event.getLocation() != null)
                        {
                        denied.add(event.getLocation().toLocationString());
                        }
                    }
                Assertions.assertTrue(denied.stream().anyMatch(s -> s.contains("norights")), "directory without rights not reported: " + denied);
                Assertions.assertTrue(denied.stream().anyMatch(s -> s.contains("inner")), "directory below a closed parent not reported: " + denied);
                Assertions.assertTrue(denied.stream().noneMatch(s -> s.contains("missing")), "a missing directory is no permission problem: " + denied);
                }
            }
        finally
            {
            Files.setPosixFilePermissions(noRights, full);
            Files.setPosixFilePermissions(closedParent, full);
            try (java.util.stream.Stream<Path> walk = Files.walk(tempDir))
                {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
                }
            }
        }
}
