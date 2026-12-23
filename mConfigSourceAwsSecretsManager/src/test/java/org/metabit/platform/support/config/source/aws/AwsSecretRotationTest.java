package org.metabit.platform.support.config.source.aws;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;

import java.io.*;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * a secret rotated in AWS Secrets Manager reaches a running configuration (MLIB-129). Before 0.9.1 the storage said
 * "changed" every {@code pollIntervalMs}, but nothing was read again, so the old value stayed until a restart.
 * <p>
 * The local fake from {@link AwsSecretReadTest} speaks the service's JSON protocol; a secret's value is changed behind
 * the running factory, as a rotation does.
 */
class AwsSecretRotationTest
{
    private static final Pattern SECRET_ID = Pattern.compile("\"SecretId\"\\s*:\\s*\"([^\"]*)\"");
    private static final String[] PROPS = {"aws.endpointUrl", "aws.accessKeyId", "aws.secretAccessKey", "aws.region"};
    private static final long WAIT_MS = 10_000;

    private ServerSocket server;
    private final Map<String, String> values = new ConcurrentHashMap<>(); // secret ID to the password it holds
    private volatile boolean failing;
    private final Map<String, String> saved = new HashMap<>();

    @BeforeEach
    void setUp() throws IOException
        {
        server = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        Thread t = new Thread(() ->
            {
            while (!server.isClosed())
                {
                try (Socket socket = server.accept()) { handle(socket); }
                catch (IOException e) { /* closed */ }
                }
            }, "fake-secretsmanager");
        t.setDaemon(true);
        t.start();
        for (String p : PROPS) saved.put(p, System.getProperty(p));
        System.setProperty("aws.endpointUrl", "http://127.0.0.1:"+server.getLocalPort());
        System.setProperty("aws.accessKeyId", "AKIDEXAMPLE");
        System.setProperty("aws.secretAccessKey", "wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY");
        System.setProperty("aws.region", "eu-central-1");
        }

    @AfterEach
    void tearDown() throws IOException
        {
        server.close();
        for (String p : PROPS) { if (saved.get(p) == null) System.clearProperty(p); else System.setProperty(p, saved.get(p)); }
        }

    private void handle(Socket socket) throws IOException
        {
        BufferedInputStream in = new BufferedInputStream(socket.getInputStream());
        int contentLength = 0;
        String line;
        while (!(line = readLine(in)).isEmpty())
            {
            if (line.toLowerCase(Locale.ROOT).startsWith("content-length:"))
                contentLength = Integer.parseInt(line.substring(15).trim());
            }
        String request = new String(in.readNBytes(contentLength), StandardCharsets.UTF_8);
        Matcher m = SECRET_ID.matcher(request);
        String id = m.find() ? m.group(1) : "";        String status;
        String body;
        if (failing)
            {
            status = "500 Internal Server Error";
            body = "{\"__type\":\"InternalServiceError\",\"message\":\"try again\"}";
            }
        else
            {
            status = "200 OK";
            String key = id.endsWith("api") ? "token" : "password";
            body = "{\"ARN\":\"arn:aws:secretsmanager:eu-central-1:123456789012:secret:"+id+"-AbCdEf\",\"Name\":\""+id+"\","
                    +"\"SecretString\":\"{\\\""+key+"\\\":\\\""+values.get(id)+"\\\"}\",\"VersionId\":\"v-"+values.get(id)+"\"}";
            }
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        OutputStream out = socket.getOutputStream();
        out.write(("HTTP/1.1 "+status+"\r\nContent-Type: application/x-amz-json-1.1\r\nContent-Length: "+b.length
                +"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(b);
        out.flush();
        }

    private static String readLine(InputStream in) throws IOException
        {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != -1 && c != '\n') { if (c != '\r') sb.append((char) c); }
        return sb.toString();
        }

    private static ConfigFactory factory(String... secretIds) throws Exception
        {
        Path dir = Files.createTempDirectory("awsRotation_");
        Files.writeString(dir.resolve("aws.properties"), "pollIntervalMs=200\n");
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("awstest", "rotation")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(dir.toString()))
                .setFeature(AwsFeatures.BYPASS_TEST, true)
                .setFeature(ConfigFeature.EVENTS_DETAIL_LEVEL, "NORMAL")
                .setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 100);
        for (String id : secretIds) // one named instance: several secrets on one client
            { builder.addSource(AwsSource.inRegion("eu-central-1").name("shared").secret(id).build()); }
        return builder.build();
        }

    private static String secret(Configuration cfg, String key)
        {
        try { return new String(cfg.getSecret(key).getChars()); }
        catch (RuntimeException e) { return "EXCEPTION "+e.getClass().getSimpleName(); }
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

    @Test
    void aRotatedSecretArrivesAndSubscribersAreToldOnce() throws Exception
        {
        values.put("app/db", "first");
        try (ConfigFactory factory = factory("app/db"))
            {
            Configuration cfg = factory.getConfig("db");
            List<String> told = Collections.synchronizedList(new ArrayList<>());
            cfg.subscribeToUpdates("password", loc -> told.add(secret(cfg, "password")));
            assertEquals("first", secret(cfg, "password"));

            values.put("app/db", "second");

            assertEquals("second", waitFor("second", () -> secret(cfg, "password")), "the rotated value arrives");
            Thread.sleep(1000); // several more re-reads, each finding the same value
            assertEquals(List.of("second"), told, "told once, with the new value readable; re-reads without a change tell nobody");
            }
        }

    @Test
    void aFailingRereadKeepsTheValuesReadBefore() throws Exception
        {
        values.put("app/db", "first");
        try (ConfigFactory factory = factory("app/db"))
            {
            Configuration cfg = factory.getConfig("db");
            assertEquals("first", secret(cfg, "password"));

            failing = true;
            Thread.sleep(1000); // several re-reads, all failing
            assertEquals("first", secret(cfg, "password"), "an outage does not take the value away");
            boolean reported = false;
            for (ConfigEvent e : factory.getEvents())
                {
                if ((e.getKind() == ConfigEvent.Kind.SOURCE_UNAVAILABLE) && String.valueOf(e.getMessage()).contains("stay in use"))
                    { reported = true; }
                }
            assertTrue(reported, "the failed re-read is reported, saying the values read before stay in use");

            values.put("app/db", "second");
            failing = false;
            assertEquals("second", waitFor("second", () -> secret(cfg, "password")), "after the outage, the current value");
            }
        }

    @Test
    void everySecretOfAnInstanceIsReadAgain() throws Exception
        {
        values.put("app/db", "db-1");
        values.put("app/api", "api-1");
        try (ConfigFactory factory = factory("app/db", "app/api"))
            {
            Configuration cfg = factory.getConfig("app");
            assertEquals("db-1", secret(cfg, "password"));
            assertEquals("api-1", secret(cfg, "token"));

            values.put("app/db", "db-2");
            values.put("app/api", "api-2");

            assertEquals("db-2", waitFor("db-2", () -> secret(cfg, "password")));
            assertEquals("api-2", waitFor("api-2", () -> secret(cfg, "token")), "the second secret of the instance is read again too");
            }
        }
}
//___EOF___
