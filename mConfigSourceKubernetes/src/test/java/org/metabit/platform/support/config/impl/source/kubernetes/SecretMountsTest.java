package org.metabit.platform.support.config.impl.source.kubernetes;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.source.kubernetes.KubernetesFeatures;
import org.metabit.platform.support.config.source.mounted.MountedSecretsFeatures;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-180: Kubernetes Secret volumes, {@code <secretsDir>/<config>/<key>}, read by kubernetes-secret-mounts.
 * Realistic input: the kubelet's layout with {@code ..data} and timestamped directories, links inside the mount.
 */
class SecretMountsTest
{
    private static ConfigFactoryBuilder builder(Path tmp, Path secrets) throws ConfigCheckedException, java.io.IOException
        {
        return ConfigFactoryBuilder.create("ACME", "secretMountApp")
                .setTestMode(true)
                .setFeature(KubernetesFeatures.BYPASS_TEST, true)
                .setTestConfigPaths(ConfigScope.USER, Collections.singletonList(
                        MountedVolumesRankTest.bootstrapDir(tmp, tmp.resolve("no-config"), secrets).toString()));
        }

    private static void write(Path file, String content) throws Exception
        {
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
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

    /** as the kubelet lays out a Secret volume: files in a timestamped directory, reached through ..data links. */
    private static Path kubeletVolume(Path configDir, Map<String, String> files) throws Exception
        {
        Path stamped = configDir.resolve("..2026_12_03_10_00_00.123456789");
        for (Map.Entry<String, String> f : files.entrySet())
            { write(stamped.resolve(f.getKey()), f.getValue()); }
        Files.createSymbolicLink(configDir.resolve("..data"), Paths.get(stamped.getFileName().toString()));
        Set<String> top = new TreeSet<>();
        for (String name : files.keySet())
            { top.add(name.contains("/") ? name.substring(0, name.indexOf('/')) : name); }
        for (String name : top)
            { Files.createSymbolicLink(configDir.resolve(name), Paths.get("..data", name)); }
        return configDir;
        }

    @Test
    void kubeletLayoutGivesFlatAndNestedKeysAsSecrets(@TempDir Path tmp) throws Exception
        {
        Path secrets = tmp.resolve("secrets");
        Map<String, String> files = new LinkedHashMap<>();
        files.put("db.password", "flat-pw\n");
        files.put("db/password", "nested-pw\r\n");
        files.put(".dockerconfigjson", "{\"auths\":{}}");
        files.put("empty", "");
        kubeletVolume(secrets.resolve("network"), files);

        try (ConfigFactory factory = builder(tmp, secrets).build())
            {
            Configuration cfg = factory.getConfig("network");
            assertEquals("flat-pw", cfg.getString("db.password"), "dots stay literal");
            assertEquals("nested-pw", cfg.getString("db/password"), "directory levels become / levels; CRLF dropped in text view");
            assertEquals("{\"auths\":{}}", cfg.getString(".dockerconfigjson"), "dot names are read");
            assertEquals("", cfg.getString("empty"), "an empty file is an empty value");
            ConfigEntry entry = cfg.getConfigEntryFromFullKey("db.password", null);
            assertTrue(entry.isSecret());
            assertEquals(ConfigScope.SESSION, entry.getScope());
            assertNull(cfg.getConfigEntryFromFullKey("..data/db.password", null), "kubelet internals are skipped");
            }
        }

    @Test
    void linkLeavingTheMountIsNotFollowed(@TempDir Path tmp) throws Exception
        {
        Path outside = tmp.resolve("outside.txt");
        write(outside, "must-not-be-read");
        Path secrets = tmp.resolve("secrets");
        write(secrets.resolve("network/ok"), "fine");
        Files.createSymbolicLink(secrets.resolve("network/stolen"), outside);

        try (ConfigFactory factory = builder(tmp, secrets).build())
            {
            Configuration cfg = factory.getConfig("network");
            assertEquals("fine", cfg.getString("ok"));
            assertNull(cfg.getConfigEntryFromFullKey("stolen", null));
            assertTrue(hasEvent(cfg, "MOUNTED_SECRETS_LINK_OUTSIDE_MOUNT"));
            }
        }

    @Test
    void valueOverTheLimitIsRefusedTheLimitItselfIsRead(@TempDir Path tmp) throws Exception
        {
        Path secrets = tmp.resolve("secrets");
        write(secrets.resolve("network/fits"), "12345678");
        write(secrets.resolve("network/toolong"), "123456789");

        try (ConfigFactory factory = builder(tmp, secrets).setFeature(MountedSecretsFeatures.MAX_VALUE_SIZE, 8).build())
            {
            Configuration cfg = factory.getConfig("network");
            assertEquals("12345678", cfg.getString("fits"));
            assertNull(cfg.getConfigEntryFromFullKey("toolong", null), "no partial value");
            assertTrue(hasEvent(cfg, "MOUNTED_SECRETS_VALUE_TOO_LARGE"));
            }
        }

    @Test
    void codeCannotRaiseTheLimitAboveOneMiB(@TempDir Path tmp) throws Exception
        {
        Path secrets = tmp.resolve("secrets");
        byte[] big = new byte[1024*1024+1];
        Arrays.fill(big, (byte) 'x');
        Files.createDirectories(secrets.resolve("network"));
        Files.write(secrets.resolve("network/big"), big);

        try (ConfigFactory factory = builder(tmp, secrets).setFeature(MountedSecretsFeatures.MAX_VALUE_SIZE, 64*1024*1024).build())
            {
            Configuration cfg = factory.getConfig("network");
            assertNull(cfg.getConfigEntryFromFullKey("big", null), "1 MiB is the ceiling, even for code");
            assertTrue(hasEvent(cfg, "MOUNTED_SECRETS_VALUE_TOO_LARGE"));
            }
        }

    @Test
    void fifoIsSkippedWithoutBlocking(@TempDir Path tmp) throws Exception
        {
        Path secrets = tmp.resolve("secrets");
        write(secrets.resolve("network/ok"), "fine");
        Path fifo = secrets.resolve("network/pipe");
        Assumptions.assumeTrue(makeFifo(fifo), "mkfifo not available");
        assertTimeoutPreemptively(Duration.ofSeconds(20), ()->
            {
            try (ConfigFactory factory = builder(tmp, secrets).build())
                {
                Configuration cfg = factory.getConfig("network");
                assertEquals("fine", cfg.getString("ok"));
                assertNull(cfg.getConfigEntryFromFullKey("pipe", null));
                assertTrue(hasEvent(cfg, "MOUNTED_SECRETS_NOT_REGULAR_FILE"));
                }
            });
        }

    @Test
    void oldFlatFormIsNoLongerRead(@TempDir Path tmp) throws Exception
        {
        Path secrets = tmp.resolve("secrets");
        write(secrets.resolve("network.properties"), "password=old-form\n");
        try (ConfigFactory factory = builder(tmp, secrets).build())
            {
            assertNull(factory.getConfig("network").getConfigEntryFromFullKey("password", null),
                    "a properties file directly in the secrets directory is not parsed (no format parsing for secrets)");
            }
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

    /**
     * a Secret rotated by the kubelet reaches the running configuration (MLIB-129, MLIB-180 decision 6): a new
     * timestamped directory, then {@code ..data} pointed at it in one step, as the kubelet does.
     */
    @Test
    void aRotatedSecretVolumeIsSeen(@TempDir Path tmp) throws Exception
        {
        Path secrets = tmp.resolve("secrets");
        Path configDir = kubeletVolume(secrets.resolve("db"), Collections.singletonMap("password", "first\n"));
        try (ConfigFactory factory = builder(tmp, secrets).setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 100).build())
            {
            Configuration cfg = factory.getConfig("db");
            List<String> told = Collections.synchronizedList(new ArrayList<>());
            cfg.subscribeToUpdates("password", loc -> told.add(cfg.getString("password")));
            assertEquals("first", cfg.getString("password"));
            Thread.sleep(500);
            assertTrue(told.isEmpty(), "nothing rotated, nothing told");

            Path stamped = configDir.resolve("..2026_12_19_10_00_00.987654321");
            write(stamped.resolve("password"), "second\n");
            Path tmpLink = configDir.resolve("..data_tmp");
            Files.createSymbolicLink(tmpLink, Paths.get(stamped.getFileName().toString()));
            Files.move(tmpLink, configDir.resolve("..data"), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);

            String seen = cfg.getString("password");
            long deadline = System.currentTimeMillis()+10_000;
            while (!"second".equals(seen) && System.currentTimeMillis() < deadline)
                {
                Thread.sleep(50);
                seen = cfg.getString("password");
                }
            assertEquals("second", seen, "the rotated value arrives");
            assertTrue(cfg.getConfigEntryFromFullKey("password", null).isSecret(), "still secret by source");
            Thread.sleep(500);
            assertEquals(List.of("second"), told, "told once, with the new value readable");
            }
        }
}
//___EOF___
