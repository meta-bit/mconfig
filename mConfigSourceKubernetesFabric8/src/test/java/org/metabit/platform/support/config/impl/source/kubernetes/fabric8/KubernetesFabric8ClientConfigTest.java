package org.metabit.platform.support.config.impl.source.kubernetes.fabric8;

import io.fabric8.kubernetes.client.Config;
import org.metabit.platform.support.config.source.kubernetes.fabric8.KubernetesFabric8Features;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.Configuration;
import org.metabit.platform.support.config.ConfigFeatureInterface;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.ConfigToolContexts;
import java.util.HashMap;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * the Fabric8 client is configured from this module's bootstrap configuration (MLIB-183), not from Fabric8
 * auto-configuration (MLIB-138).
 * Hermetic: the configuration is inspected, no request is sent.
 */
class KubernetesFabric8ClientConfigTest
{
    @TempDir
    Path dir;

    private KubernetesFabric8ConfigStorage storageWith(String endpoint, boolean allowInsecure) throws IOException
        {
        Map<String, String> boot = bootstrapEntries();
        boot.put(KubernetesFabric8Bootstrap.API_ENDPOINT, endpoint);
        boot.put(KubernetesFabric8Bootstrap.ALLOW_INSECURE, String.valueOf(allowInsecure));
        return storageWith(new HashMap<>(), bootstrap("kubernetes", boot));
        }

    /**
     * the bootstrap configuration as the module's schema completes it (MLIB-183): every key the storage needs. The
     * mock has no schema, so the defaults are written out here.
     */
    private Map<String, String> bootstrapEntries() throws IOException
        {
        Files.write(dir.resolve("token"), "sa-token-value\n".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("namespace"), "team-a\n".getBytes(StandardCharsets.UTF_8));
        Map<String, String> boot = new HashMap<>();
        boot.put(KubernetesFabric8Bootstrap.API_ENDPOINT, "https://kubernetes.default.svc");
        boot.put(KubernetesFabric8Bootstrap.ALLOW_INSECURE, "false");
        boot.put(KubernetesFabric8Bootstrap.TOKEN_PATH, dir.resolve("token").toString());
        boot.put(KubernetesFabric8Bootstrap.NAMESPACE_PATH, dir.resolve("namespace").toString());
        boot.put(KubernetesFabric8Bootstrap.CA_CERT_PATH, dir.resolve("no-ca.crt").toString());
        boot.put(KubernetesFabric8Bootstrap.CONFIG_DIRS, dir.resolve("no-config").toString());
        boot.put(KubernetesFabric8Bootstrap.SECRETS_DIRS, dir.resolve("no-secrets").toString());
        return boot;
        }

    private static KubernetesFabric8ConfigStorage storageWith(Map<ConfigFeatureInterface, Object> settings, BootstrapConfigContext bootstrapCtx)
        {
        ConfigFactoryContext ctx = ConfigToolContexts.standalone(FactorySettings.of(settings), ConfigLoggers.none());
        KubernetesFabric8ConfigStorage storage = new KubernetesFabric8ConfigStorage();
        storage.init(ctx);
        storage.postInit(bootstrapCtx);
        return storage;
        }

    /** a bootstrap context whose configuration of that name holds exactly the given entries. */
    private static BootstrapConfigContext bootstrap(String name, Map<String, String> entries)
        {
        Configuration config = mock(Configuration.class, invocation->
            {
            Object[] args = invocation.getArguments();
            if (args.length == 1 && args[0] instanceof String && entries.containsKey(args[0]))
                {
                String value = entries.get(args[0]);
                switch (invocation.getMethod().getName())
                    {
                    case "getString": return value;
                    case "getBoolean": return Boolean.valueOf(value);
                    case "getLong": return Long.valueOf(value);
                    default: break;
                    }
                }
            throw new ConfigException(ConfigException.ConfigExceptionReason.NO_MATCHING_ENTRY);
            });
        BootstrapConfigContext ctx = mock(BootstrapConfigContext.class);
        when(ctx.getRestrictedConfig(eq(name), any())).thenReturn(config);
        when(ctx.getLogger()).thenReturn(ConfigLoggers.none());
        return ctx;
        }

    @Test
    void endpointNamespaceAndTokenComeFromTheBootstrapConfiguration() throws IOException
        {
        KubernetesFabric8ConfigStorage storage = storageWith("https://k8s.example.test:6443", false);
        Config config = storage.getClient().getConfiguration();
        assertTrue(config.getMasterUrl().startsWith("https://k8s.example.test:6443"), config.getMasterUrl());
        assertEquals("team-a", config.getNamespace(), "the ServiceAccount's namespace when none is configured");
        assertNotNull(config.getOauthTokenProvider());
        assertEquals("sa-token-value", config.getOauthTokenProvider().getToken());
        assertFalse(config.isTrustCerts(), "certificates are checked unless explicitly allowed");
        storage.close();
        }

    @Test
    void noTokenOverPlainHttp() throws IOException
        {
        KubernetesFabric8ConfigStorage storage = storageWith("http://127.0.0.1:8080", false);
        Config config = storage.getClient().getConfiguration();
        assertNull(config.getOauthTokenProvider(), "the token must not be sent over http");
        assertNull(config.getOauthToken());
        storage.close();
        }

    @Test
    void insecureTransportOnlyWithOptIn() throws IOException
        {
        KubernetesFabric8ConfigStorage storage = storageWith("http://127.0.0.1:8080", true);
        Config config = storage.getClient().getConfiguration();
        assertNotNull(config.getOauthTokenProvider());
        assertFalse(config.isTrustCerts(), "allowInsecureTransport must not switch certificate checks off");
        storage.close();
        }

    @Test
    void trustAllCertificatesFromCode() throws IOException
        {
        Map<ConfigFeatureInterface, Object> settings = new HashMap<>();
        settings.put(KubernetesFabric8Features.TRUST_ALL_CERTIFICATES, true);
        KubernetesFabric8ConfigStorage storage = storageWith(settings, bootstrap("kubernetes", bootstrapEntries()));
        assertTrue(storage.getClient().getConfiguration().isTrustCerts());
        storage.close();
        }

    @Test
    void trustAllCertificatesNotTakenFromBootstrapConfiguration() throws IOException
        {
        Map<String, String> boot = bootstrapEntries();
        boot.put(KubernetesFabric8Features.TRUST_ALL_CERTIFICATES.name(), "true");
        boot.put("trustAllCertificates", "true");
        KubernetesFabric8ConfigStorage storage = storageWith(new HashMap<>(), bootstrap("kubernetes", boot));
        assertFalse(storage.getClient().getConfiguration().isTrustCerts(), "a code-only setting must not come from the bootstrap configuration");
        storage.close();
        }

    @Test
    void namespaceFromTheBootstrapConfigurationWinsOverTheServiceAccount() throws IOException
        {
        Map<String, String> boot = bootstrapEntries();
        boot.put(KubernetesFabric8Bootstrap.NAMESPACE, "team-bootstrap");
        KubernetesFabric8ConfigStorage storage = storageWith(new HashMap<>(), bootstrap("kubernetes", boot));
        assertEquals("team-bootstrap", storage.getClient().getConfiguration().getNamespace());
        storage.close();
        }

    @Test
    void renamedBootstrapConfigurationIsRead() throws IOException
        {
        Map<ConfigFeatureInterface, Object> settings = new HashMap<>();
        settings.put(KubernetesFabric8Features.BOOTSTRAP_CONFIG_NAME, "k8s-cluster-a");
        Map<String, String> boot = bootstrapEntries();
        boot.put(KubernetesFabric8Bootstrap.API_ENDPOINT, "https://elsewhere.example.test:6443");
        KubernetesFabric8ConfigStorage storage = storageWith(settings, bootstrap("k8s-cluster-a", boot));
        Config config = storage.getClient().getConfiguration();
        assertTrue(config.getMasterUrl().startsWith("https://elsewhere.example.test:6443"), config.getMasterUrl());
        storage.close();
        }

    @Test
    void missingValuesLeaveTheStorageInactive() throws IOException
        {
        // as when the module's schema could not be loaded: no defaults
        KubernetesFabric8ConfigStorage storage = storageWith(new HashMap<>(), bootstrap("kubernetes",
                new HashMap<>(Map.of(KubernetesFabric8Bootstrap.API_ENDPOINT, "https://k8s.example.test:6443"))));
        assertNull(storage.getClient(), "no client without the ServiceAccount paths");
        storage.close();
        }

    @Test
    void refusedInTestModeUnlessBypassed()
        {
        Map<ConfigFeatureInterface, Object> settings = new HashMap<>();
        settings.put(ConfigFeature.TEST_MODE, true);
        assertFalse(KubernetesFabric8ConfigStorage.runsHere(FactorySettings.of(settings), ConfigLoggers.none()));
        settings.put(KubernetesFabric8Features.BYPASS_TEST, true);
        assertTrue(KubernetesFabric8ConfigStorage.runsHere(FactorySettings.of(settings), ConfigLoggers.none()));
        }
}
//___EOF___
