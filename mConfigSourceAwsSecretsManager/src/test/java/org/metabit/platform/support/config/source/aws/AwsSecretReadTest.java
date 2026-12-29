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
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * secrets read from AWS Secrets Manager as its API returns them, through a factory (MLIB-160). Before, no test read a
 * secret: they stopped at "storage initialised". A local fake speaks the service's JSON protocol
 * ({@code X-Amz-Target: secretsmanager.GetSecretValue}); the SDK is pointed at it with its standard endpoint override
 * ({@code aws.endpointUrl}), with dummy credentials. No container, no network.
 */
class AwsSecretReadTest
{
    private static final Pattern SECRET_ID = Pattern.compile("\"SecretId\"\\s*:\\s*\"([^\"]*)\"");
    private static final String[] PROPS = {"aws.endpointUrl", "aws.accessKeyId", "aws.secretAccessKey", "aws.region"};

    private ServerSocket server;
    /** secret ID to {status, body} */
    private final Map<String, String[]> responses = new ConcurrentHashMap<>();
    private final Map<String, String> saved = new HashMap<>();

    @BeforeEach
    void setUp() throws IOException
        {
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
            }, "fake-secretsmanager");
        t.setDaemon(true);
        t.start();
        for (String p : PROPS)
            { saved.put(p, System.getProperty(p)); }
        System.setProperty("aws.endpointUrl", "http://127.0.0.1:" + server.getLocalPort());
        System.setProperty("aws.accessKeyId", "AKIDEXAMPLE");
        System.setProperty("aws.secretAccessKey", "wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY");
        System.setProperty("aws.region", "eu-central-1"); // the default instance, too: no EC2 metadata lookup
        }

    @AfterEach
    void tearDown() throws IOException
        {
        server.close();
        for (String p : PROPS)
            {
            if (saved.get(p) == null) System.clearProperty(p); else System.setProperty(p, saved.get(p));
            }
        }

    @Test
    void jsonSecretBecomesSecretKeys()
        {
        found("app/db", "{\"ARN\":\"arn:aws:secretsmanager:eu-central-1:123456789012:secret:app/db-AbCdEf\",\"Name\":\"app/db\","
                + "\"SecretString\":\"{\\\"username\\\":\\\"app\\\",\\\"password\\\":\\\"p\\u00e4ss;word\\\",\\\"port\\\":5432,\\\"tls\\\":true}\","
                + "\"VersionId\":\"EXAMPLE1-90ab-cdef-fedc-ba987EXAMPLE\",\"VersionStages\":[\"AWSCURRENT\"],\"CreatedDate\":1.523477145713E9}");
        try (ConfigFactory factory = factory("app/db"))
            {
            Configuration cfg = factory.getConfig("db");
            assertEquals("päss;word", new String(cfg.getSecret("password").getChars()));
            assertEquals("app", new String(cfg.getSecret("username").getChars()));
            // every key of a secret is secret: typed getters are refused (SecretConfigEntryLeaf), getSecret() works
            assertEquals("5432", new String(cfg.getSecret("port").getChars()));
            ConfigEntry entry = cfg.getConfigEntryFromFullKey("password", null);
            assertTrue(entry.isSecret(), "secret by source");
            assertFalse(entry.toString().contains("päss;word"), entry.toString());
            // a valid URI naming the secret and the key (up to 0.9.1: URI.create threw on the location string's "[CLOUD]")
            java.net.URI uri = entry.getURI();
            assertEquals("aws-secrets", uri.getScheme());
            assertEquals("/app/db/password", uri.getPath(), uri.toString());
            }
        }

    @Test
    void plainTextSecretIsTakenWhole()
        {
        found("api-token", "{\"Name\":\"api-token\",\"SecretString\":\"hunter2 {not json}\"}");
        try (ConfigFactory factory = factory("api-token"))
            {
            assertEquals("hunter2 {not json}", new String(factory.getConfig("t").getSecret("value").getChars()));
            }
        }

    @Test
    void binarySecretKeepsItsBytes()
        {
        found("keystore", "{\"Name\":\"keystore\",\"SecretBinary\":\"" + Base64.getEncoder().encodeToString(new byte[]{0x30, (byte) 0x82, 0, (byte) 0xff}) + "\"}");
        try (ConfigFactory factory = factory("keystore"))
            {
            assertArrayEquals(new byte[]{0x30, (byte) 0x82, 0, (byte) 0xff}, factory.getConfig("k").getSecret("value").getValue());
            }
        }

    @Test
    void missingSecretIsNoFailure()
        {
        error("gone", "ResourceNotFoundException", "Secrets Manager can't find the specified secret.");
        try (ConfigFactory factory = factory("gone"))
            {
            Configuration cfg = factory.getConfig("g");
            assertThrows(ConfigException.class, () -> cfg.getString("password"));
            assertTrue(unavailable(factory).isEmpty(), unavailable(factory).toString());
            }
        }

    @Test
    void refusedReadIsReported()
        {
        error("locked", "AccessDeniedException", "User: arn:aws:iam::123456789012:user/app is not authorized to perform: secretsmanager:GetSecretValue");
        try (ConfigFactory factory = factory("locked"))
            {
            Configuration cfg = factory.getConfig("l");
            assertThrows(ConfigException.class, () -> cfg.getString("password"));
            List<ConfigEvent> events = unavailable(factory);
            assertFalse(events.isEmpty(), "SOURCE_UNAVAILABLE expected");
            assertEquals("AWS_SECRETS_READ_FAILED", events.get(0).getDetailCode());
            }
        }

    /** documented: a secret that is not a flat JSON object is taken whole, as "value". */
    @Test
    void nestedJsonIsTakenWholeNotFlattened()
        {
        found("nested", "{\"Name\":\"nested\",\"SecretString\":\"{\\\"db\\\":{\\\"host\\\":\\\"h\\\"},\\\"cache\\\":{\\\"host\\\":\\\"c\\\"}}\"}");
        try (ConfigFactory factory = factory("nested"))
            {
            Configuration cfg = factory.getConfig("n");
            assertThrows(ConfigException.class, () -> cfg.getSecret("host"), "no flattened key that one sub-object overwrote");
            assertEquals("{\"db\":{\"host\":\"h\"},\"cache\":{\"host\":\"c\"}}", new String(cfg.getSecret("value").getChars()));
            }
        }

    /** a truncated JSON secret must not become a layer with only the keys before the error. */
    @Test
    void brokenJsonIsTakenWholeNotPartially()
        {
        found("broken", "{\"Name\":\"broken\",\"SecretString\":\"{\\\"user\\\":\\\"app\\\",\\\"password\\\":\"}");
        try (ConfigFactory factory = factory("broken"))
            {
            Configuration cfg = factory.getConfig("b");
            assertThrows(ConfigException.class, () -> cfg.getSecret("user"), "no partial layer");
            assertEquals("{\"user\":\"app\",\"password\":", new String(cfg.getSecret("value").getChars()));
            }
        }

    /**
     * a JSON secret nested deeper than the parser accepts (10 KB are enough) is taken whole, as for other secrets
     * that are not flat JSON, instead of a StackOverflowError escaping to the application. Runs on a thread with the
     * default stack size.
     */
    @Test
    void deeplyNestedJsonIsTakenWhole() throws InterruptedException
        {
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 5000; i++) { deep.append('['); }
        for (int i = 0; i < 5000; i++) { deep.append(']'); }
        String value = deep.toString();
        found("deep", "{\"Name\":\"deep\",\"SecretString\":\""+value+"\"}");
        java.util.concurrent.atomic.AtomicReference<Object> result = new java.util.concurrent.atomic.AtomicReference<>();
        Thread t = new Thread(null, () ->
            {
            try (ConfigFactory factory = factory("deep"))
                { result.set(new String(factory.getConfig("d").getSecret("value").getChars())); }
            catch (Throwable e)
                { result.set(e); }
            }, "aws-depth", 0);
        t.start();
        t.join();
        assertEquals(value, result.get() instanceof Throwable ? String.valueOf(result.get()) : result.get());
        }

    @Test
    void bundledSchemaGivesThePollDefault()
        {
        found("app/db", "{\"Name\":\"app/db\",\"SecretString\":\"{\\\"password\\\":\\\"pw\\\"}\"}");
        // no aws.properties for this application: the default comes from the module's schema (MLIB-183)
        try (ConfigFactory factory = ConfigFactoryBuilder.create("awstest", "nobootstrapfile")
                .setTestMode(true)
                .setFeature(AwsFeatures.BYPASS_TEST, true)
                .addSource(AwsSource.inRegion("eu-central-1").secret("app/db").build())
                .build())
            {
            assertEquals("pw", new String(factory.getConfig("db").getSecret("password").getChars()));
            assertEquals(300000L, factory.getConfig("aws").getLong("pollIntervalMs"));
            }
        }

    private void found(String id, String body) { responses.put(id, new String[]{"200", body}); }

    private void error(String id, String type, String message)
        {
        responses.put(id, new String[]{"400", "{\"__type\":\"" + type + "\",\"message\":\"" + message + "\"}"});
        }

    private static List<ConfigEvent> unavailable(ConfigFactory factory)
        {
        List<ConfigEvent> list = new ArrayList<>();
        for (ConfigEvent e : factory.getEvents())
            {
            if (e.getKind() == ConfigEvent.Kind.SOURCE_UNAVAILABLE) list.add(e);
            }
        return list;
        }

    private static ConfigFactory factory(String secretId)
        {
        return ConfigFactoryBuilder.create("awstest", "builder")
                .setTestMode(true)
                .setFeature(AwsFeatures.BYPASS_TEST, true)
                .setFeature(ConfigFeature.EVENTS_DETAIL_LEVEL, "NORMAL")
                .addSource(AwsSource.inRegion("eu-central-1").secret(secretId).build())
                .build();
        }

    private void handle(Socket socket) throws IOException
        {
        InputStream raw = socket.getInputStream();
        String line;
        int length = 0;
        while (!(line = readLine(raw)).isEmpty())
            {
            if (line.toLowerCase(Locale.ROOT).startsWith("content-length:"))
                { length = Integer.parseInt(line.substring(15).trim()); }
            }
        byte[] body = raw.readNBytes(length);
        Matcher m = SECRET_ID.matcher(new String(body, StandardCharsets.UTF_8));
        String[] response = m.find() ? responses.get(m.group(1)) : null;
        if (response == null)
            { response = new String[]{"400", "{\"__type\":\"ResourceNotFoundException\",\"message\":\"not found\"}"}; }
        byte[] out = response[1].getBytes(StandardCharsets.UTF_8);
        OutputStream os = socket.getOutputStream();
        os.write(("HTTP/1.1 " + response[0] + (response[0].equals("200") ? " OK" : " Bad Request")
                + "\r\nContent-Type: application/x-amz-json-1.1\r\nx-amzn-RequestId: 00000000-0000-0000-0000-000000000000\r\n"
                + "Content-Length: " + out.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        os.write(out);
        os.flush();
        }

    private static String readLine(InputStream in) throws IOException
        {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != -1 && c != '\n')
            { if (c != '\r') sb.append((char) c); }
        return sb.toString();
        }
}
//___EOF___
