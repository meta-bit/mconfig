package org.metabit.testing.platform.support.config.test.agreement;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.source.kubernetes.KubernetesFeatures;
import org.metabit.platform.support.config.source.kubernetes.fabric8.KubernetesFabric8Features;

import java.io.*;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * agreement test (MLIB-160): the JDK-client Kubernetes module and the Fabric8 module read the same ConfigMap and
 * Secret, as the API server sends them, and must give the same keys, values and secret markings.
 * <p>
 * Both modules are on this class path; each factory disables the other one with {@code DISABLED_MODULE_IDS} (they
 * share the capability {@code kubernetes}). One fake API server over plain HTTP serves both, with
 * {@code allowInsecureTransport} as the opt-in.
 */
class KubernetesModulesAgreementTest
{
    static final String NATIVE_MODULE  = "source-kubernetes";
    static final String FABRIC8_MODULE = "source-kubernetes-fabric8";
    static final String NATIVE_STORAGE  = "kubernetes";
    static final String FABRIC8_STORAGE = "kubernetes-fabric8";

    /** as a real API server sends it: managedFields, annotations, Go's JSON escapes, binaryData, an embedded file. */
    static final String CONFIGMAP_JSON = "{\"kind\":\"ConfigMap\",\"apiVersion\":\"v1\","
            + "\"metadata\":{\"name\":\"app-cm\",\"namespace\":\"team-a\",\"uid\":\"6f1c2a4e-1d2b-4c3d-9e8f-0a1b2c3d4e5f\","
            + "\"resourceVersion\":\"48213\",\"creationTimestamp\":\"2026-12-01T10:00:00Z\","
            + "\"annotations\":{\"kubectl.kubernetes.io/last-applied-configuration\":\"{\\\"apiVersion\\\":\\\"v1\\\"}\\n\"},"
            + "\"managedFields\":[{\"manager\":\"kubectl-client-side-apply\",\"operation\":\"Update\",\"apiVersion\":\"v1\","
            + "\"time\":\"2026-12-01T10:00:00Z\",\"fieldsType\":\"FieldsV1\",\"fieldsV1\":{\"f:data\":{\".\":{},\"f:greeting\":{}}}}]},"
            + "\"data\":{"
            + "\"greeting\":\"a \\u003cb\\u003e \\u0026 c\","
            + "\"multi\":\"line one\\nline two\\n\","
            + "\"plain.key\":\"value\","
            + "\"unicode\":\"Grüße – €\","
            + "\"settings.yaml\":\"server:\\n  host: example.org\\n  port: 8443\\nfeatures:\\n  - a\\n  - b\\n\","
            + "\"extra.properties\":\"# comment\\ntimeout=30\\nnested/key=deep\\n\""
            + "},"
            + "\"binaryData\":{\"logo.bin\":\"AAEC/w==\"}}";
    static final String SECRET_JSON = "{\"kind\":\"Secret\",\"apiVersion\":\"v1\","
            + "\"metadata\":{\"name\":\"app-secret\",\"namespace\":\"team-a\",\"resourceVersion\":\"48214\"},"
            + "\"data\":{"
            + "\"db.password\":\"" + b64("s3cr3t-π") + "\","
            + "\"api-token\":\"" + b64("tok;en#with=chars") + "\","
            // kubectl create secret --from-file with a file written by echo or an editor: a trailing line end
            + "\"from-file\":\"" + b64("pw-from-file\n") + "\","
            + "\"crlf\":\"" + b64("pw-crlf\r\n") + "\","
            // binary content that happens to end in 0x0A: the bytes must stay exactly as they are
            + "\"store.p12\":\"" + Base64.getEncoder().encodeToString(new byte[]{0x30, (byte) 0x82, 0x01, 0x0a}) + "\""
            + "},"
            + "\"type\":\"Opaque\"}";

    @TempDir
    Path dir;

    private ServerSocket server;
    private final List<String>        requestLines = new CopyOnWriteArrayList<>();
    private final Map<String, String> bodies       = new ConcurrentHashMap<>();

    @BeforeEach
    void setUp() throws Exception
        {
        bodies.put("/api/v1/namespaces/team-a/configmaps/app-cm", CONFIGMAP_JSON);
        bodies.put("/api/v1/namespaces/team-a/secrets/app-secret", SECRET_JSON);
        server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        Thread t = new Thread(()->
            {
            while (!server.isClosed())
                {
                try (Socket socket = server.accept())
                    { handle(socket); }
                catch (IOException e)
                    { /* closed */ }
                }
            }, "fake-k8s-api");
        t.setDaemon(true);
        t.start();
        }

    @AfterEach
    void tearDown() throws Exception
        { server.close(); }

    @Test
    void configMapReadsTheSameThroughBothModules() throws Exception
        {
        Map<String, Seen> nativeView = read(NATIVE_MODULE, FABRIC8_MODULE, NATIVE_STORAGE, "team-a/configmap/app-cm");
        Map<String, Seen> fabric8View = read(FABRIC8_MODULE, NATIVE_MODULE, FABRIC8_STORAGE, "team-a/configmap/app-cm");
        // the fixture's keys must be there at all; an empty agreement would prove nothing
        // embedded files are parsed by extension (settings.yaml, extra.properties), not kept as one string
        assertTrue(nativeView.keySet().containsAll(Arrays.asList("greeting", "multi", "plain.key", "unicode", "logo.bin",
                "server/host", "server/port", "timeout", "nested/key")), nativeView.toString());
        assertFalse(nativeView.containsKey("settings.yaml"), nativeView.toString());
        assertEquals(new Seen(utf8("a <b> & c"), false), nativeView.get("greeting"));
        assertEquals(new Seen(new byte[]{0, 1, 2, (byte) 0xff}, false), nativeView.get("logo.bin"));
        assertEquals(nativeView, fabric8View, "requests: " + requestLines);
        }

    @Test
    void secretReadsTheSameThroughBothModules() throws Exception
        {
        Map<String, Seen> nativeView = read(NATIVE_MODULE, FABRIC8_MODULE, NATIVE_STORAGE, "team-a/secret/app-secret");
        Map<String, Seen> fabric8View = read(FABRIC8_MODULE, NATIVE_MODULE, FABRIC8_STORAGE, "team-a/secret/app-secret");
        assertEquals(new Seen(utf8("s3cr3t-π"), true), nativeView.get("db.password"), nativeView.toString());
        assertEquals(new Seen(utf8("tok;en#with=chars"), true), nativeView.get("api-token"), nativeView.toString());
        assertEquals(nativeView, fabric8View, "requests: " + requestLines);

        // a Secret's content is not known to be text: not a bit of it is changed, in the bytes nor in the text view
        // (author, 2026-12-28: unknown content is treated like binary; MLIB-213)
        assertEquals(new Seen(utf8("pw-from-file\n"), true), nativeView.get("from-file"), "bytes unchanged");
        assertEquals(new Seen(new byte[]{0x30, (byte) 0x82, 0x01, 0x0a}, true), nativeView.get("store.p12"), "binary unchanged");
        assertEquals("pw-from-file\n", nativeView.get("from-file").text, "the line end stays: its meaning is not known");
        assertEquals("pw-crlf\r\n", nativeView.get("crlf").text);
        assertEquals("s3cr3t-π", nativeView.get("db.password").text);
        for (String key : nativeView.keySet())
            { assertEquals(nativeView.get(key).text, fabric8View.get(key).text, "text view of " + key); }
        }

    /**
     * reads one resource through one module; returns every listed key with its value and secret marking. Also checks
     * the listing against {@code get} within the module: every listed key can be read.
     */
    private Map<String, Seen> read(String module, String disabledModule, String storageID, String handle) throws Exception
        {
        Path bootstrapDir = Files.createDirectories(dir.resolve(module));
        Path tokenFile = bootstrapDir.resolve("token");
        Files.write(tokenFile, "sa-token\n".getBytes(StandardCharsets.UTF_8));
        Path namespaceFile = bootstrapDir.resolve("namespace");
        Files.write(namespaceFile, "team-a\n".getBytes(StandardCharsets.UTF_8));
        Files.write(bootstrapDir.resolve("kubernetes.properties"), ("apiEndpoint=http://127.0.0.1:" + server.getLocalPort() + "\n"
                + "allowInsecureTransport=true\n"
                + "serviceAccount/tokenPath=" + slashes(tokenFile) + "\n"
                + "serviceAccount/namespacePath=" + slashes(namespaceFile) + "\n"
                + "serviceAccount/caCertPath=" + slashes(bootstrapDir.resolve("no-ca.crt")) + "\n"
                + "configDirs=" + slashes(bootstrapDir.resolve("no-config")) + "\n"
                + "secretsDirs=" + slashes(bootstrapDir.resolve("no-secrets")) + "\n").getBytes(StandardCharsets.UTF_8));

        try (ConfigFactory factory = ConfigFactoryBuilder.create("agreement", "k8s")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(bootstrapDir.toString()))
                .setFeature(ConfigFeature.DISABLED_MODULE_IDS, List.of(disabledModule))
                .setFeature(ConfigFeature.EXCEPTION_ON_MISSING_ENTRY, false)
                .setFeature(NATIVE_MODULE.equals(module) ? KubernetesFeatures.BYPASS_TEST : KubernetesFabric8Features.BYPASS_TEST, true)
                .addSource(SourceSpec.of(ConfigScope.CLUSTER, StorageInstanceSpec.builder(storageID).build(), handle))
                .build())
            {
            Configuration cfg = factory.getConfig("app");
            Set<String> listed = cfg.getAllConfigurationKeysFlattened(EnumSet.of(ConfigScope.CLUSTER));
            Map<String, Seen> seen = new TreeMap<>();
            for (String key : listed)
                {
                ConfigEntry entry = cfg.getConfigEntryFromFullKey(key, EnumSet.of(ConfigScope.CLUSTER));
                assertNotNull(entry, module + ": key " + key + " is listed but cannot be read");
                Seen s = new Seen(entry.getValueAsBytes(), entry.isSecret());
                if (entry.isSecret())
                    { s.text = new String(cfg.getSecret(key).getChars()); } // the text view, as applications read it
                seen.put(key, s);
                }
            return seen;
            }
        }

    private static String slashes(Path p)
        { return p.toString().replace("\\", "/"); }

    private static String b64(String s)
        { return Base64.getEncoder().encodeToString(utf8(s)); }

    private static byte[] utf8(String s)
        { return s.getBytes(StandardCharsets.UTF_8); }

    /** what one module gave for one key. */
    static final class Seen
    {
        final byte[]  value;
        final boolean secret;
        String        text; // a secret's text view (getChars()); compared separately, not in equals()

        Seen(byte[] value, boolean secret)
            {
            this.value = value;
            this.secret = secret;
            }

        @Override
        public boolean equals(Object o)
            {
            if (!(o instanceof Seen)) return false;
            Seen other = (Seen) o;
            return secret == other.secret && Arrays.equals(value, other.value);
            }

        @Override
        public int hashCode()
            { return Arrays.hashCode(value) * 31 + (secret ? 1 : 0); }

        @Override
        public String toString()
            { return (secret ? "secret:" : "") + new String(value, StandardCharsets.UTF_8); }
    }

    private void handle(Socket socket) throws IOException
        {
        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
        String requestLine = in.readLine();
        if (requestLine == null) return;
        requestLines.add(requestLine);
        String line;
        while ((line = in.readLine()) != null && !line.isEmpty())
            { /* headers */ }
        String path = requestLine.split(" ")[1];
        String body = bodies.get(path);
        int status = (body != null) ? 200 : 404;
        if (body == null)
            { body = "{\"kind\":\"Status\",\"apiVersion\":\"v1\",\"status\":\"Failure\",\"reason\":\"NotFound\",\"code\":404}"; }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        OutputStream out = socket.getOutputStream();
        out.write(("HTTP/1.1 " + status + (status == 200 ? " OK" : " Not Found") + "\r\nContent-Type: application/json\r\nContent-Length: "
                + bytes.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.flush();
        }
}
//___EOF___
