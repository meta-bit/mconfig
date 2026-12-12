package org.metabit.platform.support.config.impl.source.kubernetes;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.source.kubernetes.KubernetesFeatures;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Mounted ConfigMap volumes are read through the storage kubernetes-mounts (DEPLOYMENT, MLIB-169), Secret volumes
 * through kubernetes-secret-mounts (SECRET_STORE_LOCAL), both at SESSION scope, as the pod spec is their origin
 * (MLIB-180). Within SESSION: secret mount > environment variable > ConfigMap mount > files.
 */
class MountedVolumesRankTest
{
    private static ConfigFactoryBuilder builder(Path tmp, Path configMaps, Path secrets, Map<String, String> env) throws ConfigCheckedException, java.io.IOException
        {
        return ConfigFactoryBuilder.create("ACME", "mountRankApp")
                .setTestMode(true)
                .setTestEnvironment(env)
                .setFeature(KubernetesFeatures.BYPASS_TEST, true)
                .setTestConfigPaths(ConfigScope.USER, Collections.singletonList(bootstrapDir(tmp, configMaps, secrets).toString()));
        }

    /** the module's bootstrap configuration (MLIB-183), in a directory of its own: the mount directories. */
    static Path bootstrapDir(Path tmp, Path configDirs, Path secretsDirs) throws java.io.IOException
        {
        Path dir = Files.createDirectories(tmp.resolve("k8s-bootstrap"));
        Files.write(dir.resolve("kubernetes.properties"), java.util.Arrays.asList(
                "configDirs=" + configDirs.toString().replace('\\', '/'),
                "secretsDirs=" + secretsDirs.toString().replace('\\', '/')), StandardCharsets.UTF_8);
        return dir;
        }

    @Test
    void mountedVolumeRanksAsDeploymentAboveFilesInTheSameScope(@TempDir Path tmp) throws Exception
        {
        Path mount = Files.createDirectory(tmp.resolve("mount"));
        Path local = Files.createDirectory(tmp.resolve("local"));
        Files.write(mount.resolve("mountrank.properties"), Collections.singletonList("greeting=fromMount"), StandardCharsets.UTF_8);
        Files.write(local.resolve("mountrank.properties"), Collections.singletonList("greeting=fromFile"), StandardCharsets.UTF_8);

        try (ConfigFactory factory = builder(tmp, mount, tmp.resolve("no-secrets"), Collections.emptyMap())
                .setFeature(ConfigFeature.TESTMODE_DIRECTORIES, Collections.singletonList("SESSION:"+local))
                .build())
            {
            ConfigEntry entry = factory.getConfig("mountrank").getConfigEntryFromFullKey("greeting", null);
            assertNotNull(entry);
            assertEquals(ConfigScope.SESSION, entry.getScope(), "mounts come from the pod spec: SESSION (MLIB-180)");
            assertEquals("fromMount", entry.getValueAsString());
            // locations name the storage instance (MLIB-170): kubernetes-mounts, not the class
            assertTrue(entry.getLocation().toLocationString().contains(KubernetesConfigStorage.MOUNTS_STORAGE_ID), entry.getLocation().toLocationString());
            }
        }

    /** decision 4: a single env entry overrides the ConfigMap's baseline; a Secret volume beats both. */
    @Test
    void withinSessionSecretMountBeatsEnvironmentBeatsConfigMapMount(@TempDir Path tmp) throws Exception
        {
        Path configMaps = Files.createDirectory(tmp.resolve("config"));
        Path secrets = Files.createDirectory(tmp.resolve("secrets"));
        Files.write(configMaps.resolve("mountrank.properties"), java.util.Arrays.asList("greeting=fromConfigMap", "password=fromConfigMap"), StandardCharsets.UTF_8);
        Files.createDirectory(secrets.resolve("mountrank"));
        Files.write(secrets.resolve("mountrank/password"), "fromSecret\n".getBytes(StandardCharsets.UTF_8));
        Map<String, String> env = Map.of("MOUNTRANKAPP_MOUNTRANK_GREETING", "fromEnv", "MOUNTRANKAPP_MOUNTRANK_PASSWORD", "fromEnv");

        try (ConfigFactory factory = builder(tmp, configMaps, secrets, env).build())
            {
            Configuration cfg = factory.getConfig("mountrank");
            assertEquals("fromEnv", cfg.getString("greeting"), "envvar ranks above kubernetes-mounts within SESSION");
            ConfigEntry password = cfg.getConfigEntryFromFullKey("password", null);
            assertEquals(ConfigScope.SESSION, password.getScope());
            assertTrue(password.isSecret(), "secret by source, no schema needed");
            assertTrue(password.getLocation().toLocationString().contains(KubernetesConfigStorage.SECRET_MOUNTS_STORAGE_ID), password.getLocation().toLocationString());
            assertEquals("fromSecret", cfg.getString("password"), "text view without the trailing newline");
            assertArrayEquals("fromSecret\n".getBytes(StandardCharsets.UTF_8), cfg.getSecret("password").getValue(), "bytes unchanged");
            }
        }

    /** the mounts storages run where the API storage would (MLIB-170): not in test mode without BYPASS_TEST */
    @Test
    void noMountsInTestModeWithoutBypass(@TempDir Path tmp) throws Exception
        {
        Path mount = Files.createDirectory(tmp.resolve("mount"));
        Files.write(mount.resolve("mountrank.properties"), Collections.singletonList("greeting=fromMount"), StandardCharsets.UTF_8);
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "mountRankApp")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, Collections.singletonList(bootstrapDir(tmp, mount, tmp.resolve("no-secrets")).toString()))
                .build())
            {
            assertNull(factory.getConfig("mountrank").getConfigEntryFromFullKey("greeting", null));
            }
        }
}
//___EOF___
