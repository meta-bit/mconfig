package org.metabit.platform.support.config.impl.source.kubernetes.fabric8;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.source.kubernetes.fabric8.KubernetesFabric8Features;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-158: facts from Kubernetes through Fabric8, the same as the native module: the namespace always (as
 * {@code tenant}); with {@code readOwnPod}, role, node and host from the own pod, read from a fake API server.
 */
class KubernetesFabric8FactsTest
{
    private static String pod(String name, String ownerKind, boolean withNameLabel)
        {
        return "{\"kind\":\"Pod\",\"apiVersion\":\"v1\",\"metadata\":{\"name\":\"" + name + "\",\"namespace\":\"team-a\","
               + "\"labels\":{" + (withNameLabel ? "\"app.kubernetes.io/name\":\"billing\"," : "") + "\"app\":\"billing-legacy\"},"
               + "\"ownerReferences\":[{\"apiVersion\":\"apps/v1\",\"kind\":\"" + ownerKind + "\",\"name\":\"web\",\"uid\":\"u1\",\"controller\":true}]},"
               + "\"spec\":{\"nodeName\":\"node-3\",\"containers\":[{\"name\":\"app\",\"env\":[{\"name\":\"DB_PASSWORD\",\"value\":\"hunter2\"}]}]},"
               + "\"status\":{\"phase\":\"Running\"}}";
        }

    private ServerSocket server;
    private final List<String>         requestLines = new CopyOnWriteArrayList<>();
    private final Map<String, String>  bodies       = new ConcurrentHashMap<>();
    private final Map<String, Integer> statuses     = new ConcurrentHashMap<>();
    private Path tokenFile;

    @BeforeEach
    void setUp() throws Exception
        {
        tokenFile = Files.createTempFile("k8s-sa-token", "");
        Files.write(tokenFile, "token\n".getBytes(StandardCharsets.UTF_8));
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
    void namespaceIsPublishedAsTenantWithoutReadingThePod() throws Exception
        {
        bodies.put("/api/v1/namespaces/team-a/pods/web-0", pod("web-0", "StatefulSet", true));
        try (ConfigFactory factory = builder("podName=web-0\n").build()) // a name, but readOwnPod is off
            {
            ConfigFact tenant = factory.getFacts().get(ConfigFactKey.TENANT).get();
            assertEquals("team-a", tenant.getDisplayValue());
            assertEquals("source-kubernetes-fabric8", tenant.getPublisherID());
            assertFalse(factory.getFacts().get(ConfigFactKey.ROLE).isPresent());
            }
        assertTrue(requestLines.stream().noneMatch(l -> l.contains("/pods/")), "no pod read without readOwnPod: " + requestLines);
        }

    @Test
    void statefulSetPodGivesAStableHostRoleAndNode() throws Exception
        {
        bodies.put("/api/v1/namespaces/team-a/pods/web-0", pod("web-0", "StatefulSet", true));
        try (ConfigFactory factory = builder("readOwnPod=true\npodName=web-0\n").build())
            {
            ConfigFact host = factory.getFacts().get(ConfigFactKey.HOST).get();
            assertEquals("web-0", host.getDisplayValue(), requestLines.toString());
            assertEquals(ConfigFact.Stability.STABLE, host.getStability());
            assertEquals("billing", factory.getFacts().get(ConfigFactKey.ROLE).get().getDisplayValue());
            assertEquals("node-3", factory.getFacts().get(ConfigFactKey.NODE).get().getDisplayValue());
            }
        }

    @Test
    void deploymentPodGivesAnEphemeralHostAndFallsBackToTheAppLabel() throws Exception
        {
        bodies.put("/api/v1/namespaces/team-a/pods/web-7f9c-x2kq", pod("web-7f9c-x2kq", "ReplicaSet", false));
        try (ConfigFactory factory = builder("readOwnPod=true\npodName=web-7f9c-x2kq\n").build())
            {
            assertEquals(ConfigFact.Stability.EPHEMERAL, factory.getFacts().get(ConfigFactKey.HOST).get().getStability());
            assertEquals("billing-legacy", factory.getFacts().get(ConfigFactKey.ROLE).get().getDisplayValue());
            }
        }

    @Test
    void refusedPodReadPublishesNoPodFactsAndSaysWhy() throws Exception
        {
        statuses.put("/api/v1/namespaces/team-a/pods/web-0", 403);
        Path log = Files.createTempFile("k8s-facts", ".log");
        try (ConfigFactory factory = builder("readOwnPod=true\npodName=web-0\n")
                .setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:" + log)
                .build())
            {
            assertTrue(factory.getFacts().get(ConfigFactKey.TENANT).isPresent());
            assertFalse(factory.getFacts().get(ConfigFactKey.ROLE).isPresent());
            }
        String text = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        assertTrue(text.contains("HTTP 403") && text.contains("RBAC get on pods"), text);
        assertFalse(text.contains("hunter2"), text);
        Files.deleteIfExists(log);
        }

    // ---- helpers ----------------------------------------------------------------------------------------------------

    private ConfigFactoryBuilder builder(String extraBootstrap) throws Exception
        {
        Path dir = Files.createTempDirectory("k8s-facts-bootstrap");
        Files.write(dir.resolve("kubernetes.properties"), ("apiEndpoint=http://127.0.0.1:" + server.getLocalPort() + "\n"
                + "allowInsecureTransport=true\n"
                + "namespace=team-a\n"
                + "serviceAccount/tokenPath=" + tokenFile.toString().replace("\\", "/") + "\n" + extraBootstrap).getBytes(StandardCharsets.UTF_8));
        return ConfigFactoryBuilder.create("k8stest", "facts")
                .setTestMode(true)
                .setFeature(KubernetesFabric8Features.BYPASS_TEST, true)
                .setTestConfigPaths(ConfigScope.USER, List.of(dir.toString()));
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
        int q = path.indexOf('?');
        String bare = (q >= 0) ? path.substring(0, q) : path;
        String body = bodies.get(bare);
        int status = statuses.getOrDefault(bare, (body != null) ? 200 : 404);
        if (body == null || status != 200)
            { body = "{\"kind\":\"Status\",\"apiVersion\":\"v1\",\"status\":\"Failure\",\"code\":" + status + "}"; }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        OutputStream out = socket.getOutputStream();
        out.write(("HTTP/1.1 " + status + " X\r\nContent-Type: application/json\r\nContent-Length: " + bytes.length
                + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.flush();
        }
}
//___EOF___
