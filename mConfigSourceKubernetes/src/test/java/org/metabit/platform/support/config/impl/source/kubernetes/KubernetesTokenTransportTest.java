package org.metabit.platform.support.config.impl.source.kubernetes;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.metabit.platform.support.config.source.kubernetes.KubernetesFeatures;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.Configuration;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFactoryDiagnostics;
import org.metabit.platform.support.config.ConfigFeatureInterface;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.ConfigToolContexts;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface;

import java.io.*;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The ServiceAccount token is sent to the API endpoint only over https, unless explicitly allowed.
 * Uses a local fake API server (no cluster, no container).
 */
class KubernetesTokenTransportTest
{
    private static final String SA_TOKEN = "test-service-account-token";

    private ServerSocket       server;
    private final List<String> authorizationHeaders = new CopyOnWriteArrayList<>();
    private Path               tokenFile;
    private KubernetesConfigStorage storage;

    @BeforeEach
    void setUp() throws IOException
        {
        tokenFile = Files.createTempFile("k8s-sa-token", "");
        Files.write(tokenFile, SA_TOKEN.getBytes(StandardCharsets.UTF_8));

        server = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        Thread t = new Thread(()->
            {
            while (!server.isClosed())
                {
                try (Socket socket = server.accept())
                    {
                    handle(socket);
                    }
                catch (IOException e)
                    {
                    // closed, or client gone
                    }
                }
            }, "fake-k8s-api");
        t.setDaemon(true);
        t.start();
        }

    @AfterEach
    void tearDown() throws IOException
        {
        if (storage != null) storage.close();
        server.close();
        Files.deleteIfExists(tokenFile);
        }

    @Test
    void tokenNotSentOverPlainHttp()
        {
        readConfigMap(false);
        assertEquals(1, authorizationHeaders.size(), "one request expected");
        assertEquals("", authorizationHeaders.get(0), "no Authorization header over http");
        }

    @Test
    void tokenSentOverHttpWhenExplicitlyAllowed()
        {
        readConfigMap(true);
        assertEquals(1, authorizationHeaders.size(), "one request expected");
        assertEquals("Bearer "+SA_TOKEN, authorizationHeaders.get(0));
        }

    @Test
    void transportCheck()
        {
        assertTrue(KubernetesConfigStorage.isSecureTransport("https://kubernetes.default.svc"));
        assertFalse(KubernetesConfigStorage.isSecureTransport("http://127.0.0.1:8080"));
        assertFalse(KubernetesConfigStorage.isSecureTransport("https-proxy.local"));
        assertFalse(KubernetesConfigStorage.isSecureTransport(null));
        }

    @Test
    void invalidResourceNamesNeverReachTheApiServer()
        {
        // query, encoded traversal, uppercase, underscore: none is a valid Kubernetes name, none may shape the request path
        for (String handle : new String[] {"kube-system?watch=1/configmap/x", "default/configmap/%2e%2e", "default/configmap/App", "configmap/app_config", "configmap/a..b"})
            {
            readConfigMap(true, handle);
            storage.close();
            storage = null;
            }
        assertEquals(0, authorizationHeaders.size(), "no request expected for invalid names");
        }

    @Test
    void namingRules()
        {
        assertTrue(KubernetesConfigStorage.isValidNamespace("kube-system"));
        assertTrue(KubernetesConfigStorage.isValidNamespace("default"));
        assertFalse(KubernetesConfigStorage.isValidNamespace("my.namespace"));  // label: no dots
        assertFalse(KubernetesConfigStorage.isValidNamespace("-leading"));
        assertFalse(KubernetesConfigStorage.isValidNamespace("a".repeat(64)));
        assertFalse(KubernetesConfigStorage.isValidNamespace(""));
        assertFalse(KubernetesConfigStorage.isValidNamespace(null));

        assertTrue(KubernetesConfigStorage.isValidResourceName("app-config"));
        assertTrue(KubernetesConfigStorage.isValidResourceName("app.config.v2"));
        assertFalse(KubernetesConfigStorage.isValidResourceName(".."));
        assertFalse(KubernetesConfigStorage.isValidResourceName("a..b"));
        assertFalse(KubernetesConfigStorage.isValidResourceName("name?x=1"));
        assertFalse(KubernetesConfigStorage.isValidResourceName("Name"));
        assertFalse(KubernetesConfigStorage.isValidResourceName("a".repeat(254)));
        }

    @Test
    void insecureTransportDoesNotDisableCertificateChecks()
        {
        readConfigMap(true);
        assertEquals("Bearer "+SA_TOKEN, authorizationHeaders.get(0), "token over http with the opt-in");
        assertFalse(storage.trustsAllCertificates(), "ALLOW_INSECURE_TRANSPORT must not switch certificate checks off");
        }

    @Test
    void trustAllCertificatesFromCode()
        {
        Map<ConfigFeatureInterface, Object> settings = new HashMap<>();
        settings.put(KubernetesFeatures.TRUST_ALL_CERTIFICATES, true);
        readConfigMap(settings, bootstrap(baseEntries(false)), "configmap/app-config");
        assertTrue(storage.trustsAllCertificates());
        }

    @Test
    void trustAllCertificatesNotTakenFromBootstrapConfiguration()
        {
        Map<String, String> entries = baseEntries(true);
        entries.put(KubernetesFeatures.TRUST_ALL_CERTIFICATES.name(), "true");
        entries.put("trustAllCertificates", "true");
        readConfigMap(new HashMap<>(), bootstrap(entries), "configmap/app-config");
        assertFalse(storage.trustsAllCertificates(), "a code-only feature must not come from the bootstrap configuration");
        }

    @Test
    void missingBootstrapValuesKeepTheStorageInactive()
        {
        // as if the module's schema had not loaded: no defaults. The storage stays inactive; no request with the token
        readConfigMap(new HashMap<>(), bootstrap(Map.of("apiEndpoint", "http://127.0.0.1:"+server.getLocalPort())), "configmap/app-config");
        assertEquals(0, authorizationHeaders.size(), "no request expected");
        }

    @Test
    void componentFileCannotSetTrustAll() throws IOException
        {
        assertEquals(ConfigFeature.SettingLevel.CODE_ONLY, KubernetesFeatures.TRUST_ALL_CERTIFICATES.getSettingLevel());
        // build() registers module features from the descriptors; this test calls the self-configuration directly
        new KubernetesModule().describe().getFeatures().forEach(org.metabit.platform.support.config.ConfigFeatureRegistry::register);
        Path root = Files.createTempDirectory("k8s-selfconfig");
        Path dir = Files.createDirectories(root.resolve(".config/testco/testapp"));
        Path file = Files.write(dir.resolve("mconfig.properties"), (KubernetesFeatures.TRUST_ALL_CERTIFICATES.name()+"=true\n").getBytes(StandardCharsets.UTF_8));
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        try (URLClassLoader loader = new URLClassLoader(new URL[] {root.toUri().toURL()}, previous))
            {
            Thread.currentThread().setContextClassLoader(loader);
            try (ConfigFactory factory = ConfigFactoryBuilder.create("testco", "testapp")
                    .setTestMode(true)
                    .setFeature(ConfigFeature.USE_CONTEXT_CLASS_LOADER, true)
                    .build())
                {
                FactorySettings settings = ConfigFactoryDiagnostics.settingsOf(factory);
                assertFalse(settings.getBoolean(KubernetesFeatures.TRUST_ALL_CERTIFICATES), "TRUST_ALL_CERTIFICATES is code only");
                assertFalse(settings.isExplicitlySet(KubernetesFeatures.TRUST_ALL_CERTIFICATES));
                }
            }
        finally
            {
            Thread.currentThread().setContextClassLoader(previous);
            Files.deleteIfExists(file);
            Files.deleteIfExists(dir);
            Files.deleteIfExists(dir.getParent());
            Files.deleteIfExists(dir.getParent().getParent());
            Files.deleteIfExists(root);
            }
        }

    /** the bootstrap entries the schema would supply, pointed at the fake server; hermetic: no CA or namespace file. */
    private Map<String, String> baseEntries(boolean allowInsecure)
        {
        Map<String, String> entries = new HashMap<>();
        entries.put("apiEndpoint", "http://127.0.0.1:"+server.getLocalPort());
        entries.put("allowInsecureTransport", String.valueOf(allowInsecure));
        entries.put("serviceAccount/tokenPath", tokenFile.toString());
        entries.put("serviceAccount/namespacePath", tokenFile.resolveSibling("no-such-namespace").toString());
        entries.put("serviceAccount/caCertPath", tokenFile.resolveSibling("no-such-ca.crt").toString());
        return entries;
        }

    /** a bootstrap context whose "kubernetes" configuration holds exactly the given entries. */
    private static BootstrapConfigContext bootstrap(Map<String, String> entries)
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
        when(ctx.getRestrictedConfig(eq("kubernetes"), any())).thenReturn(config);
        when(ctx.getLogger()).thenReturn(ConfigLoggers.console());
        return ctx;
        }

    private void readConfigMap(boolean allowInsecure)
        {
        readConfigMap(allowInsecure, "configmap/app-config");
        }

    private void readConfigMap(boolean allowInsecure, String handle)
        {
        readConfigMap(new HashMap<>(), bootstrap(baseEntries(allowInsecure)), handle);
        }

    private void readConfigMap(Map<ConfigFeatureInterface, Object> settings, BootstrapConfigContext bootstrapCtx, String handle)
        {
        ConfigFactoryContext ctx = ConfigToolContexts.standalone(FactorySettings.of(settings), ConfigLoggers.console());

        storage = new KubernetesConfigStorage();
        storage.init(ctx);
        storage.postInit(bootstrapCtx);

        ConfigStorageLocation location = mock(ConfigStorageLocation.class);
        when(location.getStorage()).thenReturn(storage);
        when(location.getHandle()).thenReturn(handle);
        storage.updateConfigurationLayers("app", location, mock(LayeredConfigurationInterface.class));
        }

    private void handle(Socket socket) throws IOException
        {
        InputStream in = new BufferedInputStream(socket.getInputStream());
        readLine(in); // request line
        String authorization = "";
        String header;
        while (!(header = readLine(in)).isEmpty())
            {
            if (header.toLowerCase().startsWith("authorization:"))
                {
                authorization = header.substring(14).trim();
                }
            }
        authorizationHeaders.add(authorization);
        byte[] response = "{}".getBytes(StandardCharsets.UTF_8); // empty object: nothing to process
        OutputStream out = socket.getOutputStream();
        out.write(("HTTP/1.1 404 Not Found\r\nContent-Type: application/json\r\nContent-Length: "+response.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(response);
        out.flush();
        }

    private static String readLine(InputStream in) throws IOException
        {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0 && c != '\n')
            {
            if (c != '\r') sb.append((char) c);
            }
        return sb.toString();
        }
}
//___EOF___
