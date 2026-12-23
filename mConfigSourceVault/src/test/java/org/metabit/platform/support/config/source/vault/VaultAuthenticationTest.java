package org.metabit.platform.support.config.source.vault;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.ConfigToolContexts;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface;
import org.metabit.platform.support.config.interfaces.SecretType;
import org.metabit.platform.support.config.interfaces.SecretValue;
import org.metabit.platform.support.config.spi.BasicSecretValue;

import java.io.*;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Kubernetes login and activation rules of the Vault storage, against a local fake Vault (no container).
 * The bootstrap settings come from src/test/resources/.config/vaulttest/&lt;scenario&gt;/vault.properties.
 * They set neither engine nor kvVersion: those defaults come from the module's bundled schema, declared in its
 * descriptor (MLIB-183). Surefire runs these tests on the module path, where a scanned schema was not found.
 */
class VaultAuthenticationTest
{
    private static final String COMPANY  = "vaulttest";
    private static final String SA_TOKEN = "eyJhbGciOiJSUzI1NiJ9.test-service-account-jwt";
    private static final Path   TOKEN_FILE = Paths.get("target", "vault-test", "sa-token"); // matches auth/kubernetes/tokenPath in the test resources

    private static final String SECRET_JSON = "{\"data\":{\"data\":{\"db/password\":\"s3cr3t\"},\"metadata\":{\"version\":1}}}";

    private ServerSocket         server;
    private Thread               serverThread;
    private final List<String>   requests = new CopyOnWriteArrayList<>();
    private final List<String>   sentTokens = new CopyOnWriteArrayList<>(); // X-Vault-Token of the secret reads
    private final List<String>   pathReads  = new CopyOnWriteArrayList<>(); // "<request path> <X-Vault-Token>"
    private String               address;
    // status codes for the next secret reads, in order; afterwards 200
    private final Deque<Integer> readStatus = new ConcurrentLinkedDeque<>();
    private final AtomicInteger  logins = new AtomicInteger();
    // answer of auth/token/lookup-self: false = the token has expired (403), true = valid (200)
    private volatile boolean     tokenValid = false;
    // request path to {status, body}, answered before anything else (MLIB-160: KV v1, other engines, errors)
    private final java.util.Map<String, String[]> cannedResponses = new java.util.concurrent.ConcurrentHashMap<>();

    @BeforeEach
    void startFakeVault() throws IOException
        {
        Files.createDirectories(TOKEN_FILE.getParent());
        Files.write(TOKEN_FILE, SA_TOKEN.getBytes(StandardCharsets.UTF_8));

        // minimal HTTP/1.1 responder; java.base only (the test runs on the module path)
        server = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        serverThread = new Thread(()->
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
            }, "fake-vault");
        serverThread.setDaemon(true);
        serverThread.start();
        address = "http://127.0.0.1:"+server.getLocalPort();
        }

    private void handle(Socket socket) throws IOException
        {
        InputStream in = new BufferedInputStream(socket.getInputStream());
        String requestLine = readLine(in);
        int contentLength = 0;
        String vaultToken = null;
        String header;
        while (!(header = readLine(in)).isEmpty())
            {
            if (header.toLowerCase().startsWith("content-length:"))
                {
                contentLength = Integer.parseInt(header.substring(15).trim());
                }
            else if (header.toLowerCase().startsWith("x-vault-token:"))
                {
                vaultToken = header.substring(14).trim();
                }
            }
        if (requestLine.contains("/v1/secret/data/"))
            {
            sentTokens.add(String.valueOf(vaultToken));
            pathReads.add(requestLine.split(" ")[1]+" "+vaultToken);
            }
        byte[] body = new byte[contentLength];
        int read = 0;
        while (read < contentLength)
            {
            int n = in.read(body, read, contentLength-read);
            if (n < 0) break;
            read += n;
            }
        String[] parts = requestLine.split(" ");
        requests.add(parts[0]+" "+parts[1]+" "+new String(body, 0, read, StandardCharsets.UTF_8));

        int status = 200;
        byte[] response;
        String[] canned = cannedResponses.get(parts[1]);
        if (canned != null)
            {
            status = Integer.parseInt(canned[0]);
            response = canned[1].getBytes(StandardCharsets.UTF_8);
            }
        else if (parts[1].endsWith("/login"))
            {
            String clientToken = "client-token-from-login-"+logins.incrementAndGet();
            response = ("{\"renewable\":false,\"auth\":{\"client_token\":\""+clientToken+"\",\"policies\":[],\"lease_duration\":3600,\"renewable\":true}}").getBytes(StandardCharsets.UTF_8);
            }
        else if (parts[1].equals("/v1/auth/token/lookup-self"))
            {
            status = tokenValid ? 200 : 403;
            // shaped like a real Vault answer; the driver parses all of these fields
            String valid = "{\"data\":{\"accessor\":\"acc\",\"creation_time\":1700000000,\"creation_ttl\":3600,\"display_name\":\"kubernetes-test\","
                    +"\"entity_id\":\"\",\"explicit_max_ttl\":0,\"id\":\"client-token\",\"meta\":null,\"num_uses\":0,\"orphan\":true,"
                    +"\"path\":\"auth/kubernetes/login\",\"policies\":[\"default\"],\"renewable\":true,\"ttl\":3600}}";
            response = (tokenValid ? valid : "{\"errors\":[\"permission denied\"]}").getBytes(StandardCharsets.UTF_8);
            }
        else if (parts[1].startsWith("/v1/secret/data/"))
            {
            Integer next = readStatus.poll();
            status = (next == null) ? 200 : next;
            response = (status == 200 ? SECRET_JSON : "{\"errors\":[\"permission denied\"]}").getBytes(StandardCharsets.UTF_8);
            }
        else
            {
            status = 404;
            response = "{\"errors\":[]}".getBytes(StandardCharsets.UTF_8);
            }
        OutputStream out = socket.getOutputStream();
        out.write(("HTTP/1.1 "+status+" X\r\nContent-Type: application/json\r\nContent-Length: "+response.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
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

    @AfterEach
    void stopFakeVault() throws IOException
        {
        server.close();
        Files.deleteIfExists(TOKEN_FILE);
        }

    @Test
    void inactiveWithoutAddress()
        {
        VaultConfigStorage storage = initStorage("noaddress", null);
        assertFalse(storage.isInitialized(), "no address configured: the storage must stay inactive "
                +"(a vault.properties under .config/metabit/mConfig/ must not be read; bootstrap configs are per company/app)");
        assertTrue(requests.isEmpty());
        }

    @Test
    void noKubernetesLoginOverPlainHttpByDefault()
        {
        VaultConfigStorage storage = initStorage("k8s", address);
        assertTrue(storage.isInitialized());
        assertTrue(requests.stream().noneMatch(r->r.contains("/login")), "the ServiceAccount token must not be sent over http: "+requests);
        }

    @Test
    void kubernetesLoginWhenInsecureTransportAllowed()
        {
        VaultConfigStorage storage = initStorage("k8sinsecure", address);
        assertTrue(storage.isInitialized());
        assertEquals(1, requests.size(), requests.toString());
        String login = requests.get(0);
        assertTrue(login.startsWith("POST /v1/auth/kubernetes/login "), login);
        assertTrue(login.contains("\"role\":\"k8sinsecure\""), "role defaults to the application name: "+login);
        assertTrue(login.contains(SA_TOKEN), "the token is read from auth/kubernetes/tokenPath: "+login);
        assertEquals("client-token-from-login-1", storage.getClientToken());
        }

    @Test
    void customMountAndRole()
        {
        initStorage("k8scustom", address);
        assertEquals(1, requests.size(), requests.toString());
        String login = requests.get(0);
        assertTrue(login.startsWith("POST /v1/auth/custom-k8s/login "), login);
        assertTrue(login.contains("\"role\":\"myrole\""), login);
        }

    @Test
    void readsKvVersion2WithoutDoubleDataSegment()
        {
        VaultConfigStorage storage = initStorage("k8sinsecure", address);
        Map<String, String> values = read(storage, "myapp");
        assertEquals("s3cr3t", values.get("db/password"), requests.toString());
        assertTrue(requests.stream().anyMatch(r->r.startsWith("GET /v1/secret/data/myapp ")), requests.toString());
        }

    @Test
    void reLoginOnceAfterForbiddenRead()
        {
        VaultConfigStorage storage = initStorage("k8sinsecure", address);
        assertEquals(1, logins.get());
        readStatus.add(403);
        Map<String, String> values = read(storage, "myapp");
        assertEquals("s3cr3t", values.get("db/password"), "the retry after the fresh login delivers the value: "+requests);
        assertEquals(2, logins.get(), "exactly one fresh login: "+requests);
        assertEquals("client-token-from-login-2", storage.getClientToken());
        }

    @Test
    void forbiddenAfterReLoginIsReportedNotRetriedEndlessly()
        {
        VaultConfigStorage storage = initStorage("k8sinsecure", address);
        readStatus.add(403);
        readStatus.add(403);
        readStatus.add(403);
        assertTrue(read(storage, "myapp").isEmpty());
        assertEquals(2, logins.get(), "one fresh login, one retry: "+requests);
        assertEquals(1, readStatus.size(), "two reads (original and retry) only: "+requests);
        }

    @Test
    void forbiddenWithValidTokenIsPolicyDenialWithoutLogin()
        {
        VaultConfigStorage storage = initStorage("k8sinsecure", address);
        assertEquals(1, logins.get());
        tokenValid = true;
        readStatus.add(403);
        readStatus.add(403);
        assertTrue(read(storage, "myapp").isEmpty(), requests.toString());
        assertTrue(read(storage, "myapp").isEmpty(), requests.toString());
        assertEquals(1, logins.get(), "a policy denial must not trigger new logins: "+requests);
        assertTrue(requests.stream().anyMatch(r->r.startsWith("GET /v1/auth/token/lookup-self ")), requests.toString());
        }

    @Test
    void explicitTokenWinsOverKubernetesLogin()
        {
        // the ServiceAccount token file exists and Kubernetes login over http is allowed, but a token is configured
        VaultConfigStorage storage = initStorage("tokenandk8s", address);
        assertTrue(storage.isInitialized());
        assertEquals(0, logins.get(), "an explicitly configured token is used as given: "+requests);
        assertEquals("static-test-token", storage.getClientToken());
        readStatus.add(403);
        assertTrue(read(storage, "myapp").isEmpty());
        assertEquals(0, logins.get(), "a refused read must not switch to the pod's Kubernetes role: "+requests);
        }

    @Test
    void staticTokenIsNotReLoggedIn()
        {
        VaultConfigStorage storage = initStorage("statictoken", address);
        assertTrue(storage.isInitialized());
        readStatus.add(403);
        assertTrue(read(storage, "myapp").isEmpty());
        assertEquals(0, logins.get(), "a static token cannot log in again: "+requests);
        }

    @Test
    void builderAddedSourceIsInitialisedAndRead()
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create(COMPANY, "k8sinsecure");
        builder.setTestMode(true);
        builder.setFeature(VaultFeatures.BYPASS_TEST, true); // intentionally against the fake Vault
        builder.addSource(VaultSource.at(address).path("myapp").build());
        try (ConfigFactory factory = builder.build())
            {
            Configuration config = factory.getConfig("myapp");
            SecretValue secret = config.getSecret("db/password");
            assertNotNull(secret, "the builder's own Vault storage must be initialized and read: "+requests);
            assertEquals("s3cr3t", new String(secret.getChars()));
            assertEquals(1, logins.get(), requests.toString());
            }
        }

    @Test
    void builderAddedSourceIsNotUsedInTestModeWithoutBypass()
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create(COMPANY, "k8sinsecure");
        builder.setTestMode(true);
        builder.addSource(VaultSource.at(address).path("myapp").build());
        try (ConfigFactory factory = builder.build())
            {
            factory.getConfig("myapp");
            assertEquals(0, logins.get(), "test mode without BYPASS_TEST must not reach Vault: "+requests);
            assertTrue(requests.isEmpty(), requests.toString());
            }
        }

    @Test
    void tokenFromTheSourceIsSentAndErasedAtClose()
        {
        SecretValue token = new BasicSecretValue("spec-token".getBytes(StandardCharsets.UTF_8), SecretType.PLAIN_TEXT);
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create(COMPANY, "k8sinsecure");
        builder.setTestMode(true);
        builder.setFeature(VaultFeatures.BYPASS_TEST, true);
        builder.addSource(VaultSource.at(address).token(token).path("myapp").build());
        try (ConfigFactory factory = builder.build())
            {
            SecretValue secret = factory.getConfig("myapp").getSecret("db/password");
            assertNotNull(secret, requests.toString());
            assertEquals(Set.of("spec-token"), new HashSet<>(sentTokens), "the source's token is used as given");
            assertEquals(0, logins.get(), "an explicit token: no Kubernetes login: "+requests);
            }
        for (byte b : token.getValue())
            {
            assertEquals(0, b, "the factory erases the source's token at close");
            }
        }

    @Test
    void aSourceWhoseTokenWasErasedIsRefused()
        {
        SourceSpec source = VaultSource.at(address).token("spec-token".toCharArray()).path("myapp").build();
        ConfigFactoryBuilder first = ConfigFactoryBuilder.create(COMPANY, "k8sinsecure");
        first.setTestMode(true);
        first.setFeature(VaultFeatures.BYPASS_TEST, true);
        first.addSource(source);
        first.build().close(); // erases the token
        ConfigFactoryBuilder second = ConfigFactoryBuilder.create(COMPANY, "k8sinsecure");
        second.setTestMode(true);
        second.setFeature(VaultFeatures.BYPASS_TEST, true);
        second.addSource(source);
        sentTokens.clear();
        ConfigException e = assertThrows(ConfigException.class, second::build, "not an all-zero token sent to Vault");
        assertTrue(String.valueOf(e.getMessage()).contains("erased"), e.getMessage());
        assertTrue(sentTokens.isEmpty(), sentTokens.toString());
        }

    @Test
    void instanceIdsShowNoCredentialsOfTheAddress()
        {
        assertEquals("https://vault.example.com:8200", VaultStorageProvider.describeAddress("https://user:pw@vault.example.com:8200/x?token=t"));
        assertEquals("http://127.0.0.1", VaultStorageProvider.describeAddress("http://127.0.0.1"));
        assertEquals("(address given in code)", VaultStorageProvider.describeAddress("not an address"));
        }

    @Test
    void sourceWithoutTokenTakesTheBootstrapToken()
        {
        // key by key: address from the source, token from vaulttest/statictoken/vault.properties
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create(COMPANY, "statictoken");
        builder.setTestMode(true);
        builder.setFeature(VaultFeatures.BYPASS_TEST, true);
        builder.addSource(VaultSource.at(address).path("myapp").build());
        try (ConfigFactory factory = builder.build())
            {
            assertNotNull(factory.getConfig("myapp").getSecret("db/password"), requests.toString());
            assertEquals(Set.of("static-test-token"), new HashSet<>(sentTokens));
            }
        }

    @Test
    void sourceTokenWinsOverTheBootstrapToken()
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create(COMPANY, "statictoken"); // its vault.properties has a token
        builder.setTestMode(true);
        builder.setFeature(VaultFeatures.BYPASS_TEST, true);
        builder.addSource(VaultSource.at(address).token("from-code".toCharArray()).path("myapp").build());
        try (ConfigFactory factory = builder.build())
            {
            assertNotNull(factory.getConfig("myapp").getSecret("db/password"), requests.toString());
            assertEquals(Set.of("from-code"), new HashSet<>(sentTokens));
            }
        }

    @Test
    void twoPathsOnOneServerShareOneInstance()
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create(COMPANY, "k8sinsecure");
        builder.setTestMode(true);
        builder.setFeature(VaultFeatures.BYPASS_TEST, true);
        builder.addSource(VaultSource.at(address).path("myapp").build());
        builder.addSource(VaultSource.at(address).path("other").scope(ConfigScope.ORGANIZATION).build());
        try (ConfigFactory factory = builder.build())
            {
            factory.getConfig("myapp");
            assertEquals(1, logins.get(), "equal parameters: one instance, one login: "+requests);
            assertTrue(requests.stream().anyMatch(r->r.startsWith("GET /v1/secret/data/myapp ")), "both paths are read: "+requests);
            assertTrue(requests.stream().anyMatch(r->r.startsWith("GET /v1/secret/data/other ")), "both paths are read: "+requests);
            }
        }

    @Test
    void sameAddressOtherTokenIsAnotherInstance()
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create(COMPANY, "k8sinsecure");
        builder.setTestMode(true);
        builder.setFeature(VaultFeatures.BYPASS_TEST, true);
        builder.addSource(VaultSource.at(address).token("token-a".toCharArray()).path("myapp").build());
        builder.addSource(VaultSource.at(address).token("token-b".toCharArray()).path("other").scope(ConfigScope.ORGANIZATION).build());
        try (ConfigFactory factory = builder.build())
            {
            factory.getConfig("myapp");
            // each instance reads its own location only, with its own token
            assertEquals(Set.of("/v1/secret/data/myapp token-a", "/v1/secret/data/other token-b"), new HashSet<>(pathReads), requests.toString());
            }
        }

    @Test
    void unknownOrInvalidParametersFailTheBuildWithoutShowingValues()
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create(COMPANY, "k8sinsecure");
        builder.setTestMode(true);
        builder.setFeature(VaultFeatures.BYPASS_TEST, true);
        // a token as a plain String is refused: credentials only as SecretValue
        builder.addSource(SourceSpec.of(ConfigScope.CLOUD, StorageInstanceSpec.builder(VaultConfigStorage.STORAGE_ID)
                .parameter(VaultConfigStorage.P_TOKEN, "plain-token-value").build(), "myapp"));
        ConfigException e = assertThrows(ConfigException.class, builder::build);
        assertFalse(String.valueOf(e.getMessage()).contains("plain-token-value"), e.getMessage());
        assertTrue(requests.isEmpty(), requests.toString());
        }

    @Test
    void sourceSpecShowsNoToken()
        {
        SourceSpec spec = VaultSource.at(address).token("very-secret".toCharArray()).path("myapp").build();
        assertFalse(spec.toString().contains("very-secret"), spec.toString());
        assertTrue(spec.toString().contains("[REDACTED]"), spec.toString());
        assertThrows(IllegalStateException.class, ()->VaultSource.at(address).build(), "a path is required");
        assertThrows(IllegalArgumentException.class, ()->VaultSource.at(" "));
        }

    @Test
    void refusedReadIsReportedAsSourceUnavailable()
        {
        readStatus.add(403);
        readStatus.add(403);
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create(COMPANY, "k8sinsecure");
        builder.setTestMode(true);
        builder.setFeature(VaultFeatures.BYPASS_TEST, true);
        builder.addSource(VaultSource.at(address).path("myapp").build());
        try (ConfigFactory factory = builder.build())
            {
            factory.getConfig("myapp");
            ConfigEvent event = factory.getEvents().stream()
                    .filter(e->e.getKind() == ConfigEvent.Kind.SOURCE_UNAVAILABLE)
                    .findFirst().orElse(null);
            assertNotNull(event, "a refused read must not fall back silently");
            assertEquals("VAULT_ACCESS_DENIED", event.getDetailCode());
            assertEquals(ConfigEvent.Severity.WARNING, event.getSeverity());
            assertNotNull(event.getLocation(), "the event names the location");
            }
        }

    @Test
    void invalidBootstrapValueIsReportedByCoreAndTheSchemaDefaultApplies()
        {
        // auth/allowInsecureTransport=maybe in vaulttest/invalidflag/vault.properties. The storage reads it through the
        // factory's real restricted bootstrap configuration; core rejects it against the bundled schema (BOOLEAN), reports
        // it once, and the schema default (false) applies: no ServiceAccount token over http.
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create(COMPANY, "invalidflag");
        builder.setTestMode(true);
        builder.setFeature(VaultFeatures.BYPASS_TEST, true);
        builder.addSource(VaultSource.at(address).path("myapp").build());
        try (ConfigFactory factory = builder.build())
            {
            factory.getConfig("myapp");
            assertEquals(0, logins.get(), "the invalid value must not count as true: "+requests);
            List<ConfigEvent> rejected = new ArrayList<>();
            for (ConfigEvent event : factory.getEvents())
                {
                if (event.getKind() == ConfigEvent.Kind.VALUE_REJECTED)
                    { rejected.add(event); }
                }
            assertEquals(1, rejected.size(), "reported once, by core: "+rejected);
            ConfigEvent event = rejected.get(0);
            assertEquals("vault", event.getConfigName());
            assertEquals("auth/allowInsecureTransport", event.getKeyPath());
            assertEquals(ConfigEvent.Severity.WARNING, event.getSeverity());
            assertEquals("DEFAULT", event.getAttributes().get("usedInstead"), event.getMessage());
            assertNotNull(event.getLocation(), "the event names the file holding the value");
            }
        }

    // --- the module's bootstrap schema (MLIB-183) ---

    private ConfigFactoryBuilder tokenOnly(String app)
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create(COMPANY, app);
        builder.setTestMode(true);
        builder.setFeature(VaultFeatures.BYPASS_TEST, true);
        return builder;
        }

    @Test
    void bundledSchemaGivesTheDefaults()
        {
        ConfigFactoryBuilder builder = tokenOnly("tokenonly"); // vault.properties holds only the token
        builder.addSource(VaultSource.at(address).path("myapp").build());
        try (ConfigFactory factory = builder.build())
            {
            assertNotNull(factory.getConfig("myapp").getSecret("db/password"), requests.toString());
            // engine "secret" and KV version 2 from the schema: the KV v2 data path
            assertEquals(List.of("/v1/secret/data/myapp static-test-token"), pathReads, requests.toString());
            Configuration vault = factory.getConfig("vault");
            assertEquals(60000L, vault.getLong("pollIntervalMs"));
            assertEquals("kubernetes", vault.getString("auth/kubernetes/mount"));
            // the login's own token path, no fallback to the Kubernetes modules' settings (MLIB-183)
            assertEquals("/var/run/secrets/kubernetes.io/serviceaccount/token", vault.getString("auth/kubernetes/tokenPath"));
            }
        }

    @Test
    void bootstrapTokenStaysSecretInLaterReads()
        {
        try (ConfigFactory factory = tokenOnly("tokenonly").build())
            {
            Configuration vault = factory.getConfig("vault");
            // SECRET in the module's schema: marked and redacted, also when the application reads it later
            ConfigEntry entry = ((LayeredConfigurationInterface) vault).getConfigEntryFromFullKey("token", EnumSet.allOf(ConfigScope.class));
            assertNotNull(entry);
            assertTrue(entry.isSecret(), "the bundled schema marks the token SECRET");
            assertFalse(entry.toString().contains("static-test-token"), entry.toString());
            SecretValue token = vault.getSecret("token");
            assertEquals("static-test-token", new String(token.getChars()));
            token.erase();
            }
        }

    @Test
    void renamedBootstrapConfigurationGetsTheSchema()
        {
        ConfigFactoryBuilder builder = tokenOnly("renamed"); // vaultboot.properties: token and pollIntervalMs only
        builder.setFeature(VaultFeatures.BOOTSTRAP_CONFIG_NAME, "vaultboot");
        builder.addSource(VaultSource.at(address).path("myapp").build());
        try (ConfigFactory factory = builder.build())
            {
            assertNotNull(factory.getConfig("myapp").getSecret("db/password"), requests.toString());
            assertEquals(List.of("/v1/secret/data/myapp static-test-token"), pathReads, requests.toString());
            assertEquals("secret", factory.getConfig("vaultboot").getString("engine"));
            }
        }

    @Test
    void applicationSchemaReplacesTheModuleSchemaWithAWarning()
        {
        cannedResponses.put("/v1/kv/myapp", new String[]{"200", "{\"data\":{\"db/password\":\"from-v1\"}}"});
        ConfigFactoryBuilder builder = tokenOnly("tokenonly");
        builder.setFeature(ConfigFeature.EVENTS_DETAIL_LEVEL, "NORMAL"); // a deliberate replacement is a warning, not a failure
        builder.addSchemaJson("{\"NAME\":\"vault\",\"ENTRIES\":["
                +"{\"KEY\":\"engine\",\"TYPE\":\"STRING\",\"DEFAULT\":\"kv\"},"
                +"{\"KEY\":\"kvVersion\",\"TYPE\":\"NUMBER\",\"DEFAULT\":\"1\"},"
                +"{\"KEY\":\"pollIntervalMs\",\"TYPE\":\"NUMBER\",\"DEFAULT\":\"0\"},"
                +"{\"KEY\":\"token\",\"TYPE\":\"STRING\",\"SECRET\":true}]}");
        builder.addSource(VaultSource.at(address).path("myapp").build());
        try (ConfigFactory factory = builder.build())
            {
            SecretValue value = factory.getConfig("myapp").getSecret("db/password");
            assertEquals("from-v1", new String(value.getChars()), requests.toString());
            ConfigEvent replaced = factory.getEvents().stream()
                    .filter(e->"BOOTSTRAP_SCHEMA_REPLACED".equals(e.getDetailCode()))
                    .findFirst().orElse(null);
            assertNotNull(replaced, "replacing a module's schema is allowed, but not silent");
            assertTrue(replaced.getMessage().contains("source-vault"), replaced.getMessage());
            }
        }

    // --- reads (MLIB-160) ---

    @Test
    void kvVersion1ReadsWithoutTheDataSegment()
        {
        cannedResponses.put("/v1/secret/myapp", new String[]{"200", "{\"request_id\":\"r1\",\"lease_duration\":2764800,\"renewable\":false,"
                +"\"data\":{\"db/password\":\"kv1-pass\",\"db/user\":\"app\"},\"warnings\":null}"});
        ConfigFactoryBuilder builder = tokenOnly("statictoken");
        builder.addSource(VaultSource.at(address).kvVersion(1).path("myapp").build());
        try (ConfigFactory factory = builder.build())
            {
            Configuration config = factory.getConfig("myapp");
            assertEquals("kv1-pass", new String(config.getSecret("db/password").getChars()), requests.toString());
            assertEquals("app", new String(config.getSecret("db/user").getChars()));
            }
        }

    @Test
    void engineWithSlashesIsUsedAsMountPath()
        {
        cannedResponses.put("/v1/kv/team/data/myapp", new String[]{"200", SECRET_JSON});
        ConfigFactoryBuilder builder = tokenOnly("statictoken");
        builder.addSource(VaultSource.at(address).engine("kv/team").path("myapp").build());
        try (ConfigFactory factory = builder.build())
            {
            assertEquals("s3cr3t", new String(factory.getConfig("myapp").getSecret("db/password").getChars()), requests.toString());
            }
        }

    @Test
    void missingSecretIsNoFailure()
        {
        cannedResponses.put("/v1/secret/data/myapp", new String[]{"404", "{\"errors\":[]}"});
        ConfigFactoryBuilder builder = tokenOnly("statictoken");
        builder.addSource(VaultSource.at(address).path("myapp").build());
        try (ConfigFactory factory = builder.build())
            {
            assertThrows(ConfigException.class, ()->factory.getConfig("myapp").getSecret("db/password"));
            assertTrue(factory.getEvents().stream().noneMatch(e->e.getKind() == ConfigEvent.Kind.SOURCE_UNAVAILABLE),
                    "a secret that does not exist is not a failure: "+factory.getEvents());
            }
        }

    @Test
    void serverErrorIsReportedWithoutTheResponseBody()
        {
        cannedResponses.put("/v1/secret/data/myapp", new String[]{"500", "{\"errors\":[\"internal detail db-password=hunter2\"]}"});
        ConfigFactoryBuilder builder = tokenOnly("statictoken");
        builder.addSource(VaultSource.at(address).path("myapp").build());
        try (ConfigFactory factory = builder.build())
            {
            factory.getConfig("myapp");
            ConfigEvent event = factory.getEvents().stream()
                    .filter(e->e.getKind() == ConfigEvent.Kind.SOURCE_UNAVAILABLE)
                    .findFirst().orElse(null);
            assertNotNull(event, "a server error must not fall back silently");
            assertFalse(event.getMessage().contains("hunter2"), event.getMessage());
            }
        }

    private Map<String, String> read(VaultConfigStorage storage, String vaultPath)
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create(COMPANY, "readprobe");
        builder.setTestMode(true);
        try (ConfigFactory factory = builder.build())
            {
            Map<String, String> result = new HashMap<>();
            LayeredConfigurationInterface layered = (LayeredConfigurationInterface) factory.getConfig("readprobe");
            storage.updateConfigurationLayers("readprobe", ConfigStorageLocations.of(ConfigScope.CLOUD, storage, null, vaultPath), layered);
            ConfigEntry entry = layered.getConfigEntryFromFullKey("db/password", EnumSet.of(ConfigScope.CLOUD));
            if (entry != null)
                {
                try
                    {
                    result.put("db/password", entry.getValueAsString());
                    }
                catch (ConfigCheckedException e)
                    {
                    fail(e);
                    }
                }
            return result;
            }
        }

    @Test
    void driverEnvironmentAllowlist()
        {
        for (String name : new String[]{"VAULT_TOKEN", "VAULT_SSL_CERT", "VAULT_OPEN_TIMEOUT", "VAULT_READ_TIMEOUT"})
            {
            assertTrue(VaultConfigStorage.AllowlistEnvironmentLoader.isAllowed(name, false), name);
            }
        assertFalse(VaultConfigStorage.AllowlistEnvironmentLoader.isAllowed("VAULT_SSL_VERIFY", false), "may disable TLS verification");
        assertTrue(VaultConfigStorage.AllowlistEnvironmentLoader.isAllowed("VAULT_SSL_VERIFY", true));
        assertFalse(VaultConfigStorage.AllowlistEnvironmentLoader.isAllowed("VAULT_ADDR", false), "the address comes from mConfig");
        assertFalse(VaultConfigStorage.AllowlistEnvironmentLoader.isAllowed("VAULT_NAMESPACE", true));
        }

    private VaultConfigStorage initStorage(String application, String addressOverride)
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create(COMPANY, application);
        builder.setTestMode(true);
        ConfigFactory factory = builder.build();

        FactorySettings settings = FactorySettings.of(Map.of(ConfigFeature.APPLICATION_NAME, application));
        ConfigFactoryContext ctx = ConfigToolContexts.standalone(settings, ConfigLoggers.console());

        VaultConfigStorage storage = (addressOverride != null)
                ? new VaultConfigStorage("vault-test", Map.of(VaultConfigStorage.P_ADDRESS, addressOverride))
                : new VaultConfigStorage();
        storage.init(ctx);
        storage.postInit(new BootstrapConfigContext()
            {
            @Override
            public Configuration getRestrictedConfig(String configName, EnumSet<ConfigScope> scopes)
                {
                return factory.getConfig(configName);
                }

            @Override
            public ConfigLoggingInterface getLogger()
                {
                return ctx.getLogger();
                }
            });
        factory.close();
        return storage;
        }
}
//___EOF___
