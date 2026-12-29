package org.metabit.platform.support.config.source.aws;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigFactsPublisher;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-158: facts from the EC2 instance metadata service, opt-in ({@code publishFacts}). A fake IMDSv2 server (token
 * PUT, then GETs with the token) stands in for EC2; the SDK finds it through {@code aws.ec2MetadataServiceEndpoint}.
 */
class AwsInstanceFactsTest
{
    private static final String[] PROPS = {"aws.ec2MetadataServiceEndpoint", "aws.region", "aws.accessKeyId", "aws.secretAccessKey"};
    private final Map<String, String> saved = new HashMap<>();
    private ServerSocket server;
    private final List<String> requests = new CopyOnWriteArrayList<>();

    @BeforeEach
    void setUp() throws Exception
        {
        for (String p : PROPS)
            { saved.put(p, System.getProperty(p)); }
        System.setProperty("aws.region", "eu-central-1"); // the Secrets Manager client needs no region lookup
        System.setProperty("aws.accessKeyId", "test");
        System.setProperty("aws.secretAccessKey", "test");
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
            }, "fake-imds");
        t.setDaemon(true);
        t.start();
        System.setProperty("aws.ec2MetadataServiceEndpoint", "http://127.0.0.1:" + server.getLocalPort());
        }

    @AfterEach
    void tearDown() throws Exception
        {
        server.close();
        for (String p : PROPS)
            {
            if (saved.get(p) == null) System.clearProperty(p); else System.setProperty(p, saved.get(p));
            }
        }

    @Test
    void factsFromTheMetadataServiceWhenSwitchedOn() throws Exception
        {
        try (ConfigFactory factory = builder("publishFacts=true\n").build())
            {
            ConfigFact instance = factory.getFacts().get(ConfigFactKey.INSTANCE).get();
            assertEquals("i-0abc123def4567890", instance.getDisplayValue());
            assertEquals(ConfigFact.Stability.EPHEMERAL, instance.getStability());
            assertEquals(ConfigFact.Level.CLOUD, instance.getLevel());
            assertEquals("source-aws", instance.getPublisherID());
            ConfigFact zone = factory.getFacts().get(ConfigFactKey.ZONE).get();
            assertEquals("eu-central-1a", zone.getDisplayValue());
            assertEquals(ConfigFact.Stability.STABLE, zone.getStability());
            assertEquals("eu-central-1", factory.getFacts().get(ConfigFactKey.REGION).get().getDisplayValue());
            }
        assertTrue(requests.stream().anyMatch(r -> r.startsWith("PUT /latest/api/token")), "IMDSv2 token first: " + requests);
        }

    @Test
    void nothingIsAskedUnlessSwitchedOn() throws Exception
        {
        try (ConfigFactory factory = builder("").build())
            {
            assertFalse(factory.getFacts().get(ConfigFactKey.ZONE).isPresent());
            }
        assertTrue(requests.isEmpty(), "no metadata request by default: " + requests);
        }

    @Test
    void unreachableServiceCostsAtMostAboutTheTimeoutAndPublishesNothing() throws Exception
        {
        ServerSocket closed = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        int port = closed.getLocalPort();
        closed.close(); // nothing listens there now
        System.setProperty("aws.ec2MetadataServiceEndpoint", "http://127.0.0.1:" + port);
        long start = System.nanoTime();
        try (ConfigFactory factory = builder("publishFacts=true\nmetadataTimeoutMs=300\n").build())
            {
            assertFalse(factory.getFacts().get(ConfigFactKey.INSTANCE).isPresent());
            }
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertTrue(ms < 10_000, "the start must not hang: " + ms + " ms");
        }

    @Test
    void readingStopsAtTheFirstFailureAndKeepsWhatCameBefore()
        {
        List<String> published = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        AwsInstanceFacts.publish(path ->
            {
            if (path.equals(AwsInstanceFacts.ZONE)) throw new IOException("hop limit");
            return "i-1";
            }, recorder(published), logger(warnings));
        assertEquals(Collections.singletonList("instance=i-1 EPHEMERAL"), published);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("no facts from EC2"), warnings.get(0));
        }

    // ---- helpers ----------------------------------------------------------------------------------------------------

    private ConfigFactoryBuilder builder(String extraBootstrap) throws Exception
        {
        Path dir = Files.createTempDirectory("aws-facts-bootstrap");
        Files.write(dir.resolve("aws.properties"), ("region=eu-central-1\n" + extraBootstrap).getBytes(StandardCharsets.UTF_8));
        return ConfigFactoryBuilder.create("awstest", "facts")
                .setTestMode(true)
                .setFeature(AwsFeatures.BYPASS_TEST, true)
                .setTestConfigPaths(ConfigScope.USER, List.of(dir.toString()));
        }

    private static ConfigFactsPublisher recorder(List<String> published)
        {
        return new ConfigFactsPublisher()
            {
            @Override public void publish(ConfigFactKeyInterface key, String value, ConfigFact.Level level, ConfigFact.Stability stability)
                { published.add(key.getKey() + "=" + value + " " + stability); }
            @Override public boolean isFinal(ConfigFactKeyInterface key) { return false; }
            };
        }

    private static ConfigLoggingInterface logger(List<String> warnings)
        {
        return (ConfigLoggingInterface) Proxy.newProxyInstance(AwsInstanceFactsTest.class.getClassLoader(), new Class<?>[]{ConfigLoggingInterface.class},
                (p, method, args) ->
                    {
                    if (method.getName().equals("warn") && args != null && args.length > 0)
                        { warnings.add(String.valueOf(args[0])); }
                    return method.getReturnType() == boolean.class ? false : null;
                    });
        }

    private void handle(Socket socket) throws IOException
        {
        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
        String requestLine = in.readLine();
        if (requestLine == null) return;
        requests.add(requestLine);
        String line;
        boolean hasToken = false;
        while ((line = in.readLine()) != null && !line.isEmpty())
            {
            if (line.toLowerCase(Locale.ROOT).startsWith("x-aws-ec2-metadata-token:")) hasToken = true;
            }
        String path = requestLine.split(" ")[1];
        String body;
        int status = 200;
        if (requestLine.startsWith("PUT /latest/api/token"))
            { body = "fake-token"; }
        else if (!hasToken)
            { status = 401; body = ""; }
        else if (path.equals(AwsInstanceFacts.INSTANCE_ID))
            { body = "i-0abc123def4567890"; }
        else if (path.equals(AwsInstanceFacts.ZONE))
            { body = "eu-central-1a"; }
        else if (path.equals(AwsInstanceFacts.REGION))
            { body = "eu-central-1"; }
        else
            { status = 404; body = ""; }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String ttl = requestLine.startsWith("PUT ") ? "x-aws-ec2-metadata-token-ttl-seconds: 21600\r\n" : ""; // as IMDSv2 answers
        OutputStream out = socket.getOutputStream();
        out.write(("HTTP/1.1 " + status + " X\r\nContent-Type: text/plain\r\n" + ttl + "Content-Length: " + bytes.length
                + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.flush();
        }
}
//___EOF___
