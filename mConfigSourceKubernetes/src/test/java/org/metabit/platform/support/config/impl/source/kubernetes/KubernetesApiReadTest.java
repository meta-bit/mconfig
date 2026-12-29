package org.metabit.platform.support.config.impl.source.kubernetes;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.source.kubernetes.KubernetesFeatures;

import java.io.*;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ConfigMaps and Secrets as the Kubernetes API serves them, over HTTP, read through a factory (MLIB-160).
 * The bodies carry what a real API server sends: metadata with managedFields and annotations, Go's JSON escapes
 * ({@code <}, {@code &}), {@code binaryData}, Secret {@code data} in Base64. Before 0.9.0 the read path was
 * tested only by calling the parser with hand-made input; {@code binaryData} was dropped on the way.
 */
class KubernetesApiReadTest
{
    private static final String CONFIGMAP_JSON = "{\"kind\":\"ConfigMap\",\"apiVersion\":\"v1\","
            + "\"metadata\":{\"name\":\"app-cm\",\"namespace\":\"team-a\",\"uid\":\"6f1c2a4e-1d2b-4c3d-9e8f-0a1b2c3d4e5f\","
            + "\"resourceVersion\":\"48213\",\"creationTimestamp\":\"2026-12-01T10:00:00Z\","
            + "\"annotations\":{\"kubectl.kubernetes.io/last-applied-configuration\":\"{\\\"apiVersion\\\":\\\"v1\\\"}\\n\"},"
            + "\"managedFields\":[{\"manager\":\"kubectl-client-side-apply\",\"operation\":\"Update\",\"apiVersion\":\"v1\","
            + "\"time\":\"2026-12-01T10:00:00Z\",\"fieldsType\":\"FieldsV1\",\"fieldsV1\":{\"f:data\":{\".\":{},\"f:greeting\":{}}}}]},"
            + "\"data\":{\"greeting\":\"a \\u003cb\\u003e \\u0026 c\",\"multi\":\"line one\\nline two\\n\",\"plain.key\":\"value\"},"
            + "\"binaryData\":{\"logo.bin\":\"AAEC/w==\"}}";
    private static final String SECRET_JSON = "{\"kind\":\"Secret\",\"apiVersion\":\"v1\","
            + "\"metadata\":{\"name\":\"app-secret\",\"namespace\":\"team-a\",\"resourceVersion\":\"48214\"},"
            + "\"data\":{\"db.password\":\"" + Base64.getEncoder().encodeToString("s3cr3t-π".getBytes(StandardCharsets.UTF_8)) + "\"},"
            + "\"type\":\"Opaque\"}";

    private ServerSocket server;
    private final List<String> requestLines = new CopyOnWriteArrayList<>();
    private final Map<String, String> bodies = new ConcurrentHashMap<>();
    private Path tokenFile;

    @BeforeEach
    void setUp() throws Exception
        {
        tokenFile = Files.createTempFile("k8s-sa-token", "");
        Files.write(tokenFile, "token\n".getBytes(StandardCharsets.UTF_8));
        bodies.put("/api/v1/namespaces/team-a/configmaps/app-cm", CONFIGMAP_JSON);
        bodies.put("/api/v1/namespaces/team-a/secrets/app-secret", SECRET_JSON);
        server = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        Thread t = new Thread(() ->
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
        {
        server.close();
        Files.deleteIfExists(tokenFile);
        }

    @Test
    void configMapAsServedByTheApi() throws Exception
        {
        try (ConfigFactory factory = factory("team-a/configmap/app-cm"))
            {
            Configuration cfg = factory.getConfig("app");
            assertEquals("a <b> & c", cfg.getString("greeting"), "Go's JSON escapes decoded");
            assertEquals("line one\nline two\n", cfg.getString("multi"));
            assertEquals("value", cfg.getString("plain.key"));
            assertArrayEquals(new byte[]{0, 1, 2, (byte) 0xff}, cfg.getBytes("logo.bin"), "binaryData is read too");
            }
        assertTrue(requestLines.stream().anyMatch(l -> l.startsWith("GET /api/v1/namespaces/team-a/configmaps/app-cm ")), requestLines.toString());
        }

    @Test
    void secretAsServedByTheApi() throws Exception
        {
        try (ConfigFactory factory = factory("team-a/secret/app-secret"))
            {
            Configuration cfg = factory.getConfig("app");
            assertEquals("s3cr3t-π", new String(cfg.getSecret("db.password").getChars()));
            assertTrue(cfg.getConfigEntryFromFullKey("db.password", null).isSecret(), "secret by source");
            }
        }

    /**
     * a response nested deeper than the JSON parser accepts is a failed read: reported, and no layer with the keys
     * parsed before the deep part (until 0.9.1 such a response overflowed the stack, and a broken one gave a partial
     * layer). Runs on a thread with the default stack size.
     */
    @Test
    void deeplyNestedResponseIsAFailedReadWithoutPartialValues() throws Exception
        {
        StringBuilder deep = new StringBuilder("{\"kind\":\"ConfigMap\",\"apiVersion\":\"v1\",\"data\":{\"early\":\"value\"},"
                + "\"metadata\":{\"name\":\"deep-cm\",\"annotations\":{\"x\":");
        for (int i = 0; i < 5000; i++) { deep.append('['); }
        for (int i = 0; i < 5000; i++) { deep.append(']'); }
        deep.append("}}}");
        bodies.put("/api/v1/namespaces/team-a/configmaps/deep-cm", deep.toString());
        java.util.concurrent.atomic.AtomicReference<Object> result = new java.util.concurrent.atomic.AtomicReference<>();
        Thread t = new Thread(null, () ->
            {
            try (ConfigFactory factory = builder(bootstrapFile("kubernetes"))
                    .setFeature(ConfigFeature.EVENTS_DETAIL_LEVEL, "NORMAL")
                    .addSource(SourceSpec.of(ConfigScope.CLUSTER, StorageInstanceSpec.builder(KubernetesConfigStorage.STORAGE_ID).build(), "team-a/configmap/deep-cm"))
                    .build())
                {
                Configuration cfg = factory.getConfig("app");
                boolean early = cfg.getConfigEntryFromFullKey("early", null) != null;
                boolean reported = factory.getEvents().stream().anyMatch(e -> "KUBERNETES_READ_FAILED".equals(e.getDetailCode()));
                result.set("early="+early+", reported="+reported);
                }
            catch (Throwable e)
                { result.set(e); }
            }, "k8s-depth", 0);
        t.start();
        t.join();
        assertEquals("early=false, reported=true", String.valueOf(result.get()));
        }

    @Test
    void watchUsesTheResourcePathForEveryHandleSpelling() throws Exception
        {
        try (ConfigFactory factory = factory("team-a/secrets/app-secret"))
            {
            assertEquals("s3cr3t-π", new String(factory.getConfig("app").getSecret("db.password").getChars()));
            }
        // the watch request may come from another thread: wait briefly for it
        long end = System.currentTimeMillis() + 2000;
        while (requestLines.stream().noneMatch(l -> l.contains("watch")) && System.currentTimeMillis() < end)
            { Thread.onSpinWait(); }
        assertTrue(requestLines.stream().anyMatch(l -> l.contains("/namespaces/team-a/secrets?") && l.contains("watch")), requestLines.toString());
        assertTrue(requestLines.stream().noneMatch(l -> l.contains("/secretss")), requestLines.toString());
        }

    @Test
    void renamedBootstrapConfiguration() throws Exception
        {
        Path dir = bootstrapFile("k8sboot");
        try (ConfigFactory factory = builder(dir)
                .setFeature(KubernetesFeatures.BOOTSTRAP_CONFIG_NAME, "k8sboot")
                .addSource(SourceSpec.of(ConfigScope.CLUSTER, StorageInstanceSpec.builder(KubernetesConfigStorage.STORAGE_ID).build(), "team-a/configmap/app-cm"))
                .build())
            {
            assertEquals("value", factory.getConfig("app").getString("plain.key"), requestLines.toString());
            // the module's schema applies under the new name
            assertEquals("/etc/config", factory.getConfig("k8sboot").getString("configDirs"));
            }
        }

    @Test
    void endpointFromEnvironmentVariables() throws Exception
        {
        // as a pod spec would set them: <APP>_<CONFIG>_<KEY>, '/' as '_', upper case (mconfigsourceenvvar)
        Map<String, String> env = Map.of(
                "APIREAD_KUBERNETES_APIENDPOINT", "http://127.0.0.1:" + server.getLocalPort(),
                "APIREAD_KUBERNETES_ALLOWINSECURETRANSPORT", "true",
                "APIREAD_KUBERNETES_SERVICEACCOUNT_TOKENPATH", tokenFile.toString());
        try (ConfigFactory factory = ConfigFactoryBuilder.create("k8stest", "apiread")
                .setTestMode(true)
                .setTestEnvironment(env)
                .setFeature(KubernetesFeatures.BYPASS_TEST, true)
                .addSource(SourceSpec.of(ConfigScope.CLUSTER, StorageInstanceSpec.builder(KubernetesConfigStorage.STORAGE_ID).build(), "team-a/configmap/app-cm"))
                .build())
            {
            assertEquals("value", factory.getConfig("app").getString("plain.key"), requestLines.toString());
            }
        }

    /**
     * the bootstrap configuration sets only endpoint, http opt-in and token file; everything else (namespace and CA
     * file paths, mount directories) comes from the module's schema (MLIB-183).
     */
    private ConfigFactory factory(String handle) throws Exception
        {
        return builder(bootstrapFile("kubernetes"))
                .addSource(SourceSpec.of(ConfigScope.CLUSTER, StorageInstanceSpec.builder(KubernetesConfigStorage.STORAGE_ID).build(), handle))
                .build();
        }

    private Path bootstrapFile(String name) throws IOException
        {
        Path dir = Files.createTempDirectory("k8s-bootstrap");
        Files.write(dir.resolve(name + ".properties"), ("apiEndpoint=http://127.0.0.1:" + server.getLocalPort() + "\n"
                + "allowInsecureTransport=true\n"
                + "serviceAccount/tokenPath=" + tokenFile.toString().replace("\\", "/") + "\n").getBytes(StandardCharsets.UTF_8));
        return dir;
        }

    private ConfigFactoryBuilder builder(Path bootstrapDir) throws ConfigCheckedException
        {
        return ConfigFactoryBuilder.create("k8stest", "apiread")
                .setTestMode(true)
                .setFeature(KubernetesFeatures.BYPASS_TEST, true)
                .setTestConfigPaths(ConfigScope.USER, List.of(bootstrapDir.toString()));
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
