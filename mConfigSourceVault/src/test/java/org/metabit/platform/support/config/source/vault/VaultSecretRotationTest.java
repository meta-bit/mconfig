package org.metabit.platform.support.config.source.vault;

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

import static org.junit.jupiter.api.Assertions.*;

/**
 * a secret changed in Vault reaches a running configuration (MLIB-129). Before 0.9.1 the storage said "changed" every
 * {@code pollIntervalMs}, but nothing was read again, so the old value stayed until a restart.
 * <p>
 * A minimal fake Vault (KV version 2, static token) answers the reads; a value is changed behind the running factory,
 * as a rotation does.
 */
class VaultSecretRotationTest
{
    private static final long WAIT_MS = 10_000;

    private ServerSocket server;
    private String address;
    private final Map<String, String> values = new ConcurrentHashMap<>(); // path to the password stored there
    private volatile int failWith; // 0: answer; else this HTTP status

    @BeforeEach
    void startFakeVault() throws IOException
        {
        server = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        Thread t = new Thread(() ->
            {
            while (!server.isClosed())
                {
                try (Socket socket = server.accept()) { handle(socket); }
                catch (IOException e) { /* closed */ }
                }
            }, "fake-vault-rotation");
        t.setDaemon(true);
        t.start();
        address = "http://127.0.0.1:"+server.getLocalPort();
        }

    @AfterEach
    void stopFakeVault() throws IOException
        { server.close(); }

    private void handle(Socket socket) throws IOException
        {
        InputStream in = new BufferedInputStream(socket.getInputStream());
        String requestLine = readLine(in);
        int contentLength = 0;
        String header;
        while (!(header = readLine(in)).isEmpty())
            {
            if (header.toLowerCase(Locale.ROOT).startsWith("content-length:"))
                { contentLength = Integer.parseInt(header.substring(15).trim()); }
            }
        in.readNBytes(contentLength);
        String path = requestLine.split(" ")[1];
        int status = 404;
        String body = "{\"errors\":[]}";
        String prefix = "/v1/secret/data/";
        if (path.startsWith(prefix) && values.containsKey(path.substring(prefix.length())))
            {
            if (failWith != 0)
                {
                status = failWith;
                body = "{\"errors\":[\"try again\"]}";
                }
            else
                {
                status = 200;
                body = "{\"data\":{\"data\":{\"password\":\""+values.get(path.substring(prefix.length()))+"\"},\"metadata\":{\"version\":1}}}";
                }
            }
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        OutputStream out = socket.getOutputStream();
        out.write(("HTTP/1.1 "+status+" X\r\nContent-Type: application/json\r\nContent-Length: "+b.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(b);
        out.flush();
        }

    private static String readLine(InputStream in) throws IOException
        {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0 && c != '\n') { if (c != '\r') sb.append((char) c); }
        return sb.toString();
        }

    private ConfigFactory factory(String... paths) throws Exception
        {
        Path dir = Files.createTempDirectory("vaultRotation_");
        Files.writeString(dir.resolve("vault.properties"), "token=static-test-token\npollIntervalMs=200\n");
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("vaulttest", "rotation")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(dir.toString()))
                .setFeature(VaultFeatures.BYPASS_TEST, true)
                .setFeature(ConfigFeature.EVENTS_DETAIL_LEVEL, "NORMAL")
                .setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 100);
        ConfigScope[] scopes = {ConfigScope.CLOUD, ConfigScope.ORGANIZATION};
        for (int i = 0; i < paths.length; i++) // same address and token: one instance
            { builder.addSource(VaultSource.at(address).path(paths[i]).scope(scopes[i]).build()); }
        return builder.build();
        }

    private static String secret(Configuration cfg, String key, EnumSet<ConfigScope> scopes)
        {
        try
            {
            for (ConfigEntry e : cfg.getEntryTrace(key, scopes))
                { return e.getValueAsString(); }
            return "NONE";
            }
        catch (Exception e) { return "EXCEPTION "+e.getClass().getSimpleName(); }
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
    void aChangedSecretArrivesAndSubscribersAreToldOnce() throws Exception
        {
        values.put("myapp", "first");
        try (ConfigFactory factory = factory("myapp"))
            {
            Configuration cfg = factory.getConfig("myapp");
            // a valid URI naming the Vault path and the key (up to 0.9.1: URI.create threw on the location string's "[CLOUD]")
            java.net.URI uri = cfg.getConfigEntryFromFullKey("password", null).getURI();
            assertEquals("vault", uri.getScheme());
            assertTrue(uri.getPath().endsWith("/myapp/password"), uri.toString());
            List<String> told = Collections.synchronizedList(new ArrayList<>());
            cfg.subscribeToUpdates("password", loc -> told.add(new String(cfg.getSecret("password").getChars())));
            assertEquals("first", new String(cfg.getSecret("password").getChars()));

            values.put("myapp", "second");

            assertEquals("second", waitFor("second", () -> new String(cfg.getSecret("password").getChars())));
            Thread.sleep(1000); // more re-reads, each finding the same value
            assertEquals(List.of("second"), told, "told once, with the new value readable");
            }
        }

    @Test
    void anOutageKeepsTheValuesAccessRefusedDoesNot() throws Exception
        {
        values.put("myapp", "first");
        try (ConfigFactory factory = factory("myapp"))
            {
            Configuration cfg = factory.getConfig("myapp");
            assertEquals("first", new String(cfg.getSecret("password").getChars()));

            failWith = 503;
            Thread.sleep(1000);
            assertEquals("first", new String(cfg.getSecret("password").getChars()), "an outage does not take the value away");
            assertTrue(factory.getEvents().stream().anyMatch(e->(e.getKind() == ConfigEvent.Kind.SOURCE_UNAVAILABLE)
                    && String.valueOf(e.getMessage()).contains("stay in use")), "reported, saying the values stay in use");

            failWith = 403; // access refused: Vault's answer, not an outage
            assertEquals("NONE", waitFor("NONE", () -> secret(cfg, "password", EnumSet.of(ConfigScope.CLOUD))),
                    "access refused: the values go");
            }
        }

    /** a path with nothing stored at start, or after access was refused, is asked about again: what appears is read. */
    @Test
    void aSecretStoredLaterArrives() throws Exception
        {
        try (ConfigFactory factory = factory("myapp"))
            {
            Configuration cfg = factory.getConfig("myapp");
            assertEquals("NONE", secret(cfg, "password", EnumSet.of(ConfigScope.CLOUD)), "nothing stored yet");

            values.put("myapp", "stored-later");

            assertEquals("stored-later", waitFor("stored-later", () -> secret(cfg, "password", EnumSet.of(ConfigScope.CLOUD))));
            }
        }

    @Test
    void everyPathOfAnInstanceIsReadAgain() throws Exception
        {
        values.put("myapp", "app-1");
        values.put("shared", "shared-1");
        try (ConfigFactory factory = factory("myapp", "shared"))
            {
            Configuration cfg = factory.getConfig("myapp");
            assertEquals("app-1", secret(cfg, "password", EnumSet.of(ConfigScope.CLOUD)));
            assertEquals("shared-1", secret(cfg, "password", EnumSet.of(ConfigScope.ORGANIZATION)));

            values.put("myapp", "app-2");
            values.put("shared", "shared-2");

            assertEquals("app-2", waitFor("app-2", () -> secret(cfg, "password", EnumSet.of(ConfigScope.CLOUD))));
            assertEquals("shared-2", waitFor("shared-2", () -> secret(cfg, "password", EnumSet.of(ConfigScope.ORGANIZATION))),
                    "the second path of the instance is read again too");
            }
        }
}
//___EOF___
