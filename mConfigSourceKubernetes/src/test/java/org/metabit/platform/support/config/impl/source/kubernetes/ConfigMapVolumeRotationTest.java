package org.metabit.platform.support.config.impl.source.kubernetes;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.source.kubernetes.KubernetesFeatures;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * a ConfigMap volume updated by the kubelet reaches the running configuration (MLIB-129, MLIB-180 decision 6). The
 * kubelet writes the new content into a new timestamped directory and points {@code ..data} at it in one step; the
 * file the application reads is a link through {@code ..data}, so the file itself never changes.
 */
class ConfigMapVolumeRotationTest
{
    private static void write(Path file, String content) throws Exception
        {
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        }

    @Test
    void anUpdatedConfigMapVolumeIsSeen(@TempDir Path tmp) throws Exception
        {
        Path mount = Files.createDirectories(tmp.resolve("config"));
        Path first = mount.resolve("..2026_12_19_09_00_00.111111111");
        write(first.resolve("app.properties"), "greeting=first\n");
        Files.createSymbolicLink(mount.resolve("..data"), Paths.get(first.getFileName().toString()));
        Files.createSymbolicLink(mount.resolve("app.properties"), Paths.get("..data", "app.properties"));

        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "configMapVolumeApp")
                .setTestMode(true)
                .setFeature(KubernetesFeatures.BYPASS_TEST, true)
                .setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 100)
                .setTestConfigPaths(ConfigScope.USER, Collections.singletonList(
                        MountedVolumesRankTest.bootstrapDir(tmp, mount, tmp.resolve("no-secrets")).toString()))
                .build())
            {
            Configuration cfg = factory.getConfig("app");
            assertEquals("first", cfg.getString("greeting"));
            Thread.sleep(500);

            Path second = mount.resolve("..2026_12_19_10_00_00.222222222");
            write(second.resolve("app.properties"), "greeting=second\n");
            Path tmpLink = mount.resolve("..data_tmp");
            Files.createSymbolicLink(tmpLink, Paths.get(second.getFileName().toString()));
            Files.move(tmpLink, mount.resolve("..data"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);

            String seen = cfg.getString("greeting");
            long deadline = System.currentTimeMillis()+10_000;
            while (!"second".equals(seen) && System.currentTimeMillis() < deadline)
                {
                Thread.sleep(50);
                seen = cfg.getString("greeting");
                }
            assertEquals("second", seen, "the updated ConfigMap arrives");
            }
        }
}
//___EOF___
