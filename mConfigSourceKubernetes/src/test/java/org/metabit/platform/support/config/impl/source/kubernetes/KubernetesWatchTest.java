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
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * a ConfigMap changed in the cluster reaches a running configuration through the watch (MLIB-129). Before 0.9.1 the
 * watch only set a flag (one for the whole storage), nothing was read again; a watch that ended was not renewed; the
 * first message of a watch counted as a change; "ADDED" anywhere in an event line counted as one.
 * <p>
 * A fake API server answers reads with a resourceVersion and keeps watch connections open; the test writes event
 * lines into them as the API server does, or closes them as it does after its watch timeout.
 */
class KubernetesWatchTest
{
    private static final String CM_PATH = "/api/v1/namespaces/team-a/configmaps/app-cm";
    private static final long WAIT_MS = 10_000;

    private ServerSocket server;
    private Path tokenFile;
    private volatile String value = "one";
    private volatile int resourceVersion = 100;
    private volatile int readStatus = 200;
    private final AtomicInteger reads = new AtomicInteger();
    private final List<String> watchRequests = new CopyOnWriteArrayList<>();
    private final BlockingQueue<Socket> openWatches = new LinkedBlockingQueue<>();

    @BeforeEach
    void setUp() throws Exception
        {
        tokenFile = Files.createTempFile("k8s-sa-token", "");
        Files.write(tokenFile, "token\n".getBytes(StandardCharsets.UTF_8));
        server = new ServerSocket(0, 20, InetAddress.getLoopbackAddress());
        Thread t = new Thread(() ->
            {
            while (!server.isClosed())
                {
                try
                    {
                    Socket socket = server.accept();
                    new Thread(() -> handle(socket), "fake-k8s-conn").start(); // watches stay open: one thread each
                    }
                catch (IOException e) { /* closed */ }
                }
            }, "fake-k8s-api");
        t.setDaemon(true);
        t.start();
        }

    @AfterEach
    void tearDown() throws Exception
        {
        server.close();
        for (Socket s : openWatches) { try { s.close(); } catch (IOException ignored) { } }
        Files.deleteIfExists(tokenFile);
        }

    private void handle(Socket socket)
        {
        try
            {
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            String requestLine = in.readLine();
            if (requestLine == null) { socket.close(); return; }
            String line;
            while ((line = in.readLine()) != null && !line.isEmpty()) { /* headers */ }
            String target = requestLine.split(" ")[1];
            OutputStream out = socket.getOutputStream();
            if (target.contains("watch=true"))
                {
                watchRequests.add(target);
                out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
                openWatches.add(socket); // stays open; the test writes events into it or closes it
                return;
                }
            String body;
            int status;
            if (target.equals(CM_PATH))
                {
                reads.incrementAndGet();
                status = readStatus;
                body = (status == 200)
                        ? "{\"kind\":\"ConfigMap\",\"apiVersion\":\"v1\",\"metadata\":{\"name\":\"app-cm\",\"namespace\":\"team-a\","
                          +"\"resourceVersion\":\""+resourceVersion+"\"},\"data\":{\"greeting\":\""+value+"\"}}"
                        : "{\"kind\":\"Status\",\"status\":\"Failure\",\"code\":"+status+"}";
                }
            else
                {
                status = 404;
                body = "{\"kind\":\"Status\",\"status\":\"Failure\",\"reason\":\"NotFound\",\"code\":404}";
                }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            out.write(("HTTP/1.1 "+status+" X\r\nContent-Type: application/json\r\nContent-Length: "+bytes.length
                    +"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(bytes);
            out.flush();
            socket.close();
            }
        catch (IOException e) { /* client gone */ }
        }

    /** write an event line into the open watch, as the API server does */
    private void sendEvent(Socket watch, String type, String greeting) throws IOException
        {
        String event = "{\"type\":\""+type+"\",\"object\":{\"kind\":\"ConfigMap\",\"metadata\":{\"name\":\"app-cm\","
                +"\"resourceVersion\":\""+resourceVersion+"\"},\"data\":{\"greeting\":\""+greeting+"\"}}}\n";
        watch.getOutputStream().write(event.getBytes(StandardCharsets.UTF_8));
        watch.getOutputStream().flush();
        }

    private ConfigFactory factory() throws Exception
        {
        Path dir = Files.createTempDirectory("k8s-bootstrap");
        Files.write(dir.resolve("kubernetes.properties"), ("apiEndpoint=http://127.0.0.1:"+server.getLocalPort()+"\n"
                +"allowInsecureTransport=true\n"
                +"serviceAccount/tokenPath="+tokenFile.toString().replace("\\", "/")+"\n").getBytes(StandardCharsets.UTF_8));
        return ConfigFactoryBuilder.create("k8stest", "watch")
                .setTestMode(true)
                .setFeature(KubernetesFeatures.BYPASS_TEST, true)
                .setFeature(ConfigFeature.EVENTS_DETAIL_LEVEL, "NORMAL")
                .setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 100)
                .setTestConfigPaths(ConfigScope.USER, List.of(dir.toString()))
                .addSource(SourceSpec.of(ConfigScope.CLUSTER, StorageInstanceSpec.builder(KubernetesConfigStorage.STORAGE_ID).build(), "team-a/configmap/app-cm"))
                .build();
        }

    private static String waitFor(String expected, Supplier<String> read) throws InterruptedException
        {
        String seen = read.get();
        long deadline = System.currentTimeMillis()+WAIT_MS;
        while (!expected.equals(seen) && System.currentTimeMillis() < deadline)
            {
            Thread.sleep(50);
            seen = read.get();
            }
        return seen;
        }

    private static String read(Configuration cfg)
        {
        try { return cfg.getString("greeting"); }
        catch (RuntimeException e) { return "EXCEPTION "+e.getClass().getSimpleName(); }
        }

    @Test
    void aChangeReportedByTheWatchArrives() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("app");
            List<String> told = Collections.synchronizedList(new ArrayList<>());
            cfg.subscribeToUpdates("greeting", loc -> told.add(read(cfg)));
            assertEquals("one", read(cfg));
            Socket watch = openWatches.poll(WAIT_MS, TimeUnit.MILLISECONDS);
            assertNotNull(watch, "a watch is started");
            assertTrue(watchRequests.get(0).contains("resourceVersion=100"), "from the version read: "+watchRequests);
            Thread.sleep(500);
            assertEquals(1, reads.get(), "starting the watch is not a change");

            value = "two";
            resourceVersion = 101;
            sendEvent(watch, "MODIFIED", "two");

            assertEquals("two", waitFor("two", () -> read(cfg)));
            Thread.sleep(500);
            assertEquals(List.of("two"), told, "told once, with the new value readable");
            }
        }

    @Test
    void onlyTheEventTypeCounts() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("app");
            assertEquals("one", read(cfg));
            Socket watch = openWatches.poll(WAIT_MS, TimeUnit.MILLISECONDS);
            assertNotNull(watch);

            sendEvent(watch, "BOOKMARK", "\\\"ADDED\\\" MODIFIED"); // the words in a value, not the event type
            Thread.sleep(800);
            assertEquals(1, reads.get(), "a bookmark is no change, whatever its object holds");
            }
        }

    @Test
    void aWatchThatEndsIsRenewedAndWhatChangedMeanwhileArrives() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("app");
            assertEquals("one", read(cfg));
            Socket watch = openWatches.poll(WAIT_MS, TimeUnit.MILLISECONDS);
            assertNotNull(watch);

            value = "changed while nobody watched";
            resourceVersion = 102;
            watch.close(); // the API server ends watches after its timeout

            assertEquals("changed while nobody watched", waitFor("changed while nobody watched", () -> read(cfg)),
                    "the ended watch makes the resource be read anew");
            assertNotNull(openWatches.poll(WAIT_MS, TimeUnit.MILLISECONDS), "and a new watch is started");
            assertTrue(watchRequests.get(watchRequests.size()-1).contains("resourceVersion=102"), watchRequests.toString());
            }
        }

    /** a ConfigMap missing at start is watched too; when it is created, it is read. */
    @Test
    void aConfigMapCreatedLaterArrives() throws Exception
        {
        readStatus = 404;
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("app");
            assertFalse(cfg.getEntryTrace("greeting").iterator().hasNext(), "not there yet");
            Socket watch = openWatches.poll(WAIT_MS, TimeUnit.MILLISECONDS);
            assertNotNull(watch, "a missing resource is watched as well");

            value = "created";
            readStatus = 200;
            sendEvent(watch, "ADDED", "created");

            assertEquals("created", waitFor("created", () -> read(cfg)), "the created ConfigMap arrives");
            }
        }

    @Test
    void aFailingReadKeepsTheValuesReadBefore() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("app");
            assertEquals("one", read(cfg));
            Socket watch = openWatches.poll(WAIT_MS, TimeUnit.MILLISECONDS);
            assertNotNull(watch);

            readStatus = 503;
            sendEvent(watch, "MODIFIED", "two");
            long deadline = System.currentTimeMillis()+WAIT_MS;
            while (reads.get() < 2 && System.currentTimeMillis() < deadline) { Thread.sleep(50); }
            Thread.sleep(300);
            assertEquals("one", read(cfg), "the API server failing does not take the value away");
            assertTrue(factory.getEvents().stream().anyMatch(e -> (e.getKind() == ConfigEvent.Kind.SOURCE_UNAVAILABLE)
                    && String.valueOf(e.getMessage()).contains("stay in use")), "reported, saying the values stay in use");

            value = "two";
            readStatus = 200; // read again after the retry delay
            assertEquals("two", waitFor("two", () -> read(cfg)));
            }
        }
}
//___EOF___
