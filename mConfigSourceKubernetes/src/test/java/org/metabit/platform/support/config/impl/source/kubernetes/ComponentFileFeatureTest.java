package org.metabit.platform.support.config.impl.source.kubernetes;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.source.kubernetes.KubernetesFeatures;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.ConfigFactoryDiagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * KUBERNETES_BYPASS_TEST set in the component's mconfig.properties takes effect: the storage runs in test mode
 * (MLIB-164, MLIB-168). The file also renames the bootstrap configuration, which points the storage at an address
 * where nothing listens (MLIB-183).
 */
class ComponentFileFeatureTest
{
    @Test
    void componentFileSetsKubernetesBypassTest(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp) throws Exception
        {
        // the bootstrap configuration under its new name; the module's tests have no JAR storage, so a test directory
        java.nio.file.Files.write(tmp.resolve("k8s-component.properties"), java.util.Arrays.asList(
                "apiEndpoint=http://127.0.0.1:9",            // nothing listens there
                "serviceAccount/tokenPath=/nonexistent/mconfig-test/token",
                "configDirs=/nonexistent/mconfig-test/config",
                "secretsDirs=/nonexistent/mconfig-test/secrets"), java.nio.charset.StandardCharsets.UTF_8);
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "kubernetesComponentApp").setTestMode(true)
                .setTestConfigPaths(org.metabit.platform.support.config.ConfigScope.USER, java.util.Collections.singletonList(tmp.toString()))
                .build())
            {
            FactorySettings settings = ConfigFactoryDiagnostics.settingsOf(factory);
            assertTrue(settings.getBoolean(KubernetesFeatures.BYPASS_TEST));
            assertEquals("k8s-component", settings.getString(KubernetesFeatures.BOOTSTRAP_CONFIG_NAME));
            // the bootstrap configuration under that name: the address where nothing listens
            assertEquals("http://127.0.0.1:9", factory.getConfig("k8s-component").getString("apiEndpoint"));
            assertTrue(ConfigFactoryDiagnostics.of(factory).getStorageOrder().stream().anyMatch(r -> r.getStorageID().equals("kubernetes")),
                    "storage active in test mode because of the bypass");
            }
        }
}
//___EOF___
