package org.metabit.platform.support.config.impl.source.kubernetes.fabric8;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.ConfigEntry;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.Configuration;
import org.metabit.platform.support.config.source.kubernetes.fabric8.KubernetesFabric8Features;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

/**
 * the Fabric8 module's mounted volumes (MLIB-170 step 4): read by the mounts storage itself, from the directories
 * the bootstrap configuration names ({@code configDirs}, {@code secretsDirs}; schema defaults /etc/config and
 * /etc/secrets, MLIB-183), after postInit; and only where Kubernetes storages run at all.
 */
class MountedVolumesFabric8Test
{
    private static Path mountWithValue(Path tmp) throws Exception
        {
        Path mount = Files.createDirectory(tmp.resolve("mount"));
        Files.write(mount.resolve("mountboot.properties"), Collections.singletonList("greeting=fromMount"), StandardCharsets.UTF_8);
        return mount;
        }

    /** a bootstrap configuration "kubernetes" in an APPLICATION test directory naming the mount */
    private static Path bootstrapNaming(Path tmp, Path mount) throws Exception
        {
        Path boot = Files.createDirectory(tmp.resolve("boot"));
        Files.write(boot.resolve("kubernetes.properties"),
                Collections.singletonList("configDirs="+mount.toString().replace('\\', '/')), StandardCharsets.UTF_8);
        return boot;
        }

    @Test
    void mountNamedByTheBootstrapConfigurationIsRead(@TempDir Path tmp) throws Exception
        {
        Path mount = mountWithValue(tmp);
        Path boot = bootstrapNaming(tmp, mount);
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "mountBootApp")
                .setTestMode(true)
                .setFeature(KubernetesFabric8Features.BYPASS_TEST, true)
                .setFeature(ConfigFeature.TESTMODE_DIRECTORIES, Collections.singletonList("APPLICATION:"+boot))
                .build())
            {
            Configuration cfg = factory.getConfig("mountboot");
            ConfigEntry entry = cfg.getConfigEntryFromFullKey("greeting", null);
            assertNotNull(entry, "the mount from the bootstrap configuration is read");
            assertEquals("fromMount", entry.getValueAsString());
            assertEquals(ConfigScope.SESSION, entry.getScope(), "mounts come from the pod spec: SESSION (MLIB-180)");
            assertTrue(entry.getLocation().toLocationString().contains(KubernetesFabric8ConfigStorage.MOUNTS_STORAGE_ID), entry.getLocation().toLocationString());
            // the file sets only configDirs: the rest comes from the module's bundled schema (MLIB-183)
            Configuration k8s = factory.getConfig("kubernetes");
            assertEquals("https://kubernetes.default.svc", k8s.getString("apiEndpoint"));
            assertEquals("/etc/secrets", k8s.getString("secretsDirs"));
            assertEquals("/var/run/secrets/kubernetes.io/serviceaccount/token", k8s.getString("serviceAccount/tokenPath"));
            assertFalse(k8s.getBoolean("allowInsecureTransport"));
            }
        }

    @Test
    void severalMountDirectoriesAsCommaList(@TempDir Path tmp) throws Exception
        {
        // comma lists as in the native module (MLIB-160 alignment)
        Path first = Files.createDirectory(tmp.resolve("first"));
        Path second = mountWithValue(tmp);
        Path boot = Files.createDirectory(tmp.resolve("boot"));
        Files.write(boot.resolve("kubernetes.properties"), Collections.singletonList(
                "configDirs="+first.toString().replace('\\', '/')+", "+second.toString().replace('\\', '/')), StandardCharsets.UTF_8);
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "mountBootApp")
                .setTestMode(true)
                .setFeature(KubernetesFabric8Features.BYPASS_TEST, true)
                .setFeature(ConfigFeature.TESTMODE_DIRECTORIES, Collections.singletonList("APPLICATION:"+boot))
                .build())
            {
            ConfigEntry entry = factory.getConfig("mountboot").getConfigEntryFromFullKey("greeting", null);
            assertNotNull(entry, "the second directory of the list is read");
            assertEquals("fromMount", entry.getValueAsString());
            }
        }

    /** before 0.9.0 the API storage added the mounts, so they were read only where it ran; still so */
    @Test
    void noMountsInTestModeWithoutBypass(@TempDir Path tmp) throws Exception
        {
        Path mount = mountWithValue(tmp);
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "mountBootApp")
                .setTestMode(true)
                .setFeature(ConfigFeature.TESTMODE_DIRECTORIES, Collections.singletonList("APPLICATION:"+bootstrapNaming(tmp, mount)))
                .build())
            {
            assertNull(factory.getConfig("mountboot").getConfigEntryFromFullKey("greeting", null),
                    "no mounted volumes outside a pod or without BYPASS_TEST in test mode");
            }
        }
}
//___EOF___
