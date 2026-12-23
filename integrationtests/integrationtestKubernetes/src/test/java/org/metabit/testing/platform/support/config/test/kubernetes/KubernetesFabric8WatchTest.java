package org.metabit.testing.platform.support.config.test.kubernetes;

import io.fabric8.kubernetes.api.model.ConfigMapBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.server.mock.EnableKubernetesMockClient;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.impl.source.kubernetes.fabric8.KubernetesFabric8ConfigStorage;
import org.metabit.platform.support.config.source.kubernetes.fabric8.KubernetesFabric8Features;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * a ConfigMap changed in the cluster reaches a running configuration through the Fabric8 watch (MLIB-129). Before
 * 0.9.1 the watch only set a flag, one for the whole storage, and nothing was read again.
 * <p>
 * Fabric8's mock server in CRUD mode serves reads and watches like an API server; the ConfigMap is changed through the
 * client, as {@code kubectl apply} would.
 */
@EnableKubernetesMockClient(crud = true)
class KubernetesFabric8WatchTest
{
    private static KubernetesClient client;

    private static String read(Configuration cfg)
        {
        try { return cfg.getString("greeting"); }
        catch (RuntimeException e) { return "EXCEPTION "+e.getClass().getSimpleName(); }
        }

    @Test
    void aChangedConfigMapArrivesAndSubscribersAreToldOnce() throws Exception
        {
        client.configMaps().inNamespace("default").resource(new ConfigMapBuilder()
                .withNewMetadata().withName("watched-cm").endMetadata()
                .addToData("greeting", "one")
                .build()).create();
        Path dir = Files.createTempDirectory("k8s-f8-watch");
        Files.write(dir.resolve("kubernetes.properties"), List.of(
                "apiEndpoint="+client.getConfiguration().getMasterUrl(),
                "configDirs="+dir.resolve("no-config").toString().replace('\\', '/'),
                "secretsDirs="+dir.resolve("no-secrets").toString().replace('\\', '/')), StandardCharsets.UTF_8);
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "f8watch")
                .setTestMode(true)
                .setFeature(KubernetesFabric8Features.BYPASS_TEST, true)
                .setFeature(KubernetesFabric8Features.TRUST_ALL_CERTIFICATES, true)
                .setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 100)
                .setTestConfigPaths(ConfigScope.USER, List.of(dir.toString()))
                .addSource(SourceSpec.of(ConfigScope.CLUSTER, StorageInstanceSpec.builder(KubernetesFabric8ConfigStorage.STORAGE_ID).build(),
                        "default/configmap/watched-cm"))
                .build())
            {
            Configuration cfg = factory.getConfig("app");
            List<String> told = Collections.synchronizedList(new ArrayList<>());
            cfg.subscribeToUpdates("greeting", loc -> told.add(read(cfg)));
            assertEquals("one", read(cfg));
            Thread.sleep(1000); // the watch starts; its start is not a change
            assertTrue(told.isEmpty(), "starting the watch is not a change: "+told);

            client.configMaps().inNamespace("default").resource(new ConfigMapBuilder()
                    .withNewMetadata().withName("watched-cm").endMetadata()
                    .addToData("greeting", "two")
                    .build()).update();

            String seen = read(cfg);
            long deadline = System.currentTimeMillis()+10_000;
            while (!"two".equals(seen) && System.currentTimeMillis() < deadline)
                {
                Thread.sleep(50);
                seen = read(cfg);
                }
            assertEquals("two", seen, "the changed value arrives");
            Thread.sleep(500);
            assertEquals(List.of("two"), told, "told once, with the new value readable");
            }
        }
}
//___EOF___
