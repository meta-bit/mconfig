package org.metabit.testing.platform.support.config.test.kubernetes;

import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.api.model.ConfigMapBuilder;
import io.fabric8.kubernetes.api.model.SecretBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.server.mock.EnableKubernetesMockClient;
import io.fabric8.kubernetes.client.server.mock.KubernetesMockServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.impl.source.kubernetes.fabric8.KubernetesFabric8ConfigStorage;
import org.metabit.platform.support.config.source.kubernetes.fabric8.KubernetesFabric8Features;

import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Base64;
import java.util.List;
import java.util.ServiceLoader;

import static org.junit.jupiter.api.Assertions.*;

@EnableKubernetesMockClient(crud = true)
public class KubernetesIntegrationTest
{
    private static KubernetesClient client;
    private static KubernetesMockServer mockServer;

    private static Path tempDir;
    private static Path configBase;
    private static Path secretsBase;

    @BeforeAll
    static void setup()
            throws IOException
        {
        tempDir = Files.createTempDirectory("k8s-test-");
        // For testing standard path discovery, we can point directly to the directory containing files
        configBase = Files.createDirectories(tempDir.resolve("config"));
        secretsBase = Files.createDirectories(tempDir.resolve("secrets"));

        Files.write(configBase.resolve("app.properties"), "key1=value1\nkey2=value2".getBytes(StandardCharsets.UTF_8));
        // Secret volume layout since 0.9.0 (MLIB-180): <secrets>/<config>/<key>, one file per key
        Files.createDirectories(secretsBase.resolve("db"));
        Files.write(secretsBase.resolve("db/password"), "secret-pass\n".getBytes(StandardCharsets.UTF_8));

        System.out.println("[DEBUG_LOG] Temp dir: "+tempDir.toAbsolutePath());
        System.out.println("[DEBUG_LOG] Config base: "+configBase.toAbsolutePath());

        // Prepare mock Kubernetes data
        client.configMaps().inNamespace("default").resource(new ConfigMapBuilder()
                .withNewMetadata().withName("app-cm").endMetadata()
                .addToData("api.key", "api-value")
                .build()).create();

        System.out.println("[DEBUG_LOG] Created ConfigMap in mock client.");
        ConfigMap verifyCm = client.configMaps().inNamespace("default").withName("app-cm").get();
        System.out.println("[DEBUG_LOG] Verify CM exists in mock client: " + (verifyCm != null));
        if (verifyCm != null) System.out.println("[DEBUG_LOG] CM data: " + verifyCm.getData());

        client.secrets().inNamespace("default").resource(new SecretBuilder()
                .withNewMetadata().withName("app-secret").endMetadata()
                .addToData("db.password", Base64.getEncoder().encodeToString("secret-api-pass".getBytes(StandardCharsets.UTF_8)))
                .build()).create();
        }

    @AfterAll
    static void tearDown()
            throws IOException
        {
        // Simple recursive delete
        if (tempDir != null && Files.exists(tempDir))
            {
            Files.walk(tempDir)
                    .sorted((a, b)->b.compareTo(a))
                    .forEach(p->
                        {
                        try
                            {
                            Files.delete(p);
                            }
                        catch (IOException e)
                            {
                            // ignore
                            }
                        });
            }
        }

    @Test
    void testStandardPathDiscovery()
            throws IOException
        {
        System.out.println("[DEBUG_LOG] STARTING testStandardPathDiscovery");
        
        System.out.println("[DEBUG_LOG] Checking ServiceLoader for ConfigModuleInterface:");
        ServiceLoader<ConfigModuleInterface> loader = ServiceLoader.load(ConfigModuleInterface.class);
        for (ConfigModuleInterface module : loader)
            {
            System.out.println("[DEBUG_LOG] Found module: " + module.describe().getModuleID() + " (" + module.getClass().getName() + ")");
            }

        // the mount directories come from the bootstrap configuration "kubernetes" (MLIB-183; before 0.9.0 runtime
        // settings MCONFIG_RUNTIME_KUBERNETES_CONFIG_DIR / _SECRETS_DIR)
        Path bootDir = Files.createDirectories(tempDir.resolve("mount-bootstrap"));
        Files.write(bootDir.resolve("kubernetes.properties"), List.of(
                "configDirs="+configBase.toAbsolutePath().toString().replace('\\', '/'),
                "secretsDirs="+secretsBase.toAbsolutePath().toString().replace('\\', '/')), StandardCharsets.UTF_8);

        try
            {
            ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "testApp")
                    .setTestMode(true)
                    .setTestConfigPaths(ConfigScope.USER, List.of(bootDir.toString()))
                    .setFeature(ConfigFeature.EXCEPTION_ON_MISSING_ENTRY, false)
                    .setFeature(KubernetesFabric8Features.BYPASS_TEST, true)
                    .build();
            System.out.println("[DEBUG_LOG] Factory built.");

            List<ConfigStorageLocation> searchList = new java.util.ArrayList<>();
            for (org.metabit.platform.support.config.ConfigLocation location : factory.getSearchList())
                {
                searchList.add((ConfigStorageLocation) location);
                }

            // Verify that the custom paths were added to the search list
            System.out.println("[DEBUG_LOG] Search list size: "+searchList.size());
            for (ConfigStorageLocation loc : searchList)
                {
                System.out.println("[DEBUG_LOG] Search list entry: scope="+loc.getScope()+", storage="+loc.getStorage().getProviderID()+", handle="+loc.getHandle());
                }

            String expectedPath = configBase.toAbsolutePath().normalize().toString();
            boolean foundConfig = false;
            for (ConfigStorageLocation loc : searchList)
                {
                if (loc.getHandle() != null)
                    {
                    String actualPath = Paths.get(loc.getHandle().toString()).toAbsolutePath().normalize().toString();
                    if (actualPath.equals(expectedPath))
                        {
                        foundConfig = true;
                        break;
                        }
                    }
                }

            assertTrue(foundConfig, "Config directory not found in search list");

            Configuration config = factory.getConfig("app");
            assertEquals("value1", config.getString("key1"));
            assertEquals("value2", config.getString("key2"));

            Configuration secrets = factory.getConfig("db");
            assertEquals("secret-pass", secrets.getString("password"));
            assertTrue(secrets.getConfigEntryFromFullKey("password", null).isSecret(), "secret by source");
            }
        catch (ConfigCheckedException e)
            {
            fail(e);
            }
        }

    /**
     * the module's bootstrap configuration (MLIB-183) naming the mock server as API endpoint; the other keys keep their
     * schema defaults, except the mount directories, which point to nothing here.
     */
    private static Path bootstrapPointingAtTheMockServer() throws IOException
        {
        Path dir = Files.createDirectories(tempDir.resolve("k8s-bootstrap"));
        Files.write(dir.resolve("kubernetes.properties"), List.of(
                "apiEndpoint="+client.getConfiguration().getMasterUrl(),
                "configDirs="+tempDir.resolve("no-config").toString().replace('\\', '/'),
                "secretsDirs="+tempDir.resolve("no-secrets").toString().replace('\\', '/')), StandardCharsets.UTF_8);
        return dir;
        }

    @Test
    void testKubernetesApiSource() throws IOException, ConfigCheckedException
        {
        System.out.println("[DEBUG_LOG] STARTING testKubernetesApiSource");
        // The storage configures its client from its bootstrap configuration only (no Fabric8 auto-configuration),
        // so the mock server is named there as the API endpoint. It serves https with a self-signed certificate and
        // there is no CA certificate file, hence the code-only opt-in to accept any certificate.
        // The source names the storage's one instance by spec (it shares the default instance); the factory runs
        // its life cycle: init(), postInit() (client set-up), close().
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "testApp")
                .setTestMode(true)
                .setFeature(KubernetesFabric8Features.BYPASS_TEST, true)
                .setTestConfigPaths(ConfigScope.USER, List.of(bootstrapPointingAtTheMockServer().toString()))
                .setFeature(KubernetesFabric8Features.TRUST_ALL_CERTIFICATES, true)
                .addSource(SourceSpec.of(ConfigScope.CLUSTER, StorageInstanceSpec.builder(KubernetesFabric8ConfigStorage.STORAGE_ID).build(),
                        "default/configmap/app-cm"))
                .build())
            {
            Configuration config = factory.getConfig("api-source");
            assertEquals("api-value", config.getString("api.key"));
            }
        }

    /**
     * a Secret as the API returns it: {@code data} Base64-encoded (MLIB-160). The entry must carry the decoded value,
     * secret by source.
     */
    @Test
    void secretFromTheApiArrivesDecodedAndSecret() throws IOException, ConfigCheckedException
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "testApp")
                .setTestMode(true)
                .setFeature(KubernetesFabric8Features.BYPASS_TEST, true)
                .setTestConfigPaths(ConfigScope.USER, List.of(bootstrapPointingAtTheMockServer().toString()))
                .setFeature(KubernetesFabric8Features.TRUST_ALL_CERTIFICATES, true)
                .addSource(SourceSpec.of(ConfigScope.CLUSTER, StorageInstanceSpec.builder(KubernetesFabric8ConfigStorage.STORAGE_ID).build(),
                        "default/secret/app-secret"))
                .build())
            {
            Configuration config = factory.getConfig("api-secret");
            assertEquals("secret-api-pass", new String(config.getSecret("db.password").getChars()));
            assertTrue(config.getConfigEntryFromFullKey("db.password", null).isSecret(), "secret by source");
            }
        }
}
//___EOF___
