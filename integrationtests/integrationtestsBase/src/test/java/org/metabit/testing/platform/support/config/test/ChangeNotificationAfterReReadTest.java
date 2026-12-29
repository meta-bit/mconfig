package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.SecretValue;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.schema.ConfigSchemaEntry;
import org.metabit.platform.support.config.source.filesystem.FilesystemFeatures;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * update subscribers as of 0.9.1 (MLIB-129), with real files: every configuration reading a changed file is told, not
 * only the first to check; subscribers are told after the file has been read anew, so they read the new value; a file
 * created after subscribing tells them too. One change check thread per factory, not per configuration.
 * <p>
 * Realistic input: a properties file in a watched directory, changed twice, opened by two instances (plain and with
 * a schema), as an application with a typed view and a plain one would.
 */
class ChangeNotificationAfterReReadTest
{
    private static final String CO = "metabit", APP = "changeNotificationTest", NAME = "watched";
    private static final long WAIT_S = 10;

    private static ConfigFactory factory(Path dir)
        {
        return ConfigFactoryBuilder.create(CO, APP)
                .setFeature(FilesystemFeatures.ADDITIONAL_RUNTIME_DIRECTORIES, List.of(dir.toAbsolutePath().toString()))
                .setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 100)
                .build();
        }

    private static String read(Configuration cfg, String key)
        {
        try { return cfg.getString(key); }
        catch (RuntimeException e) { return "EXCEPTION "+e.getClass().getSimpleName(); }
        }

    @Test
    void everyInstanceIsToldAndReadsTheNewValue() throws Exception
        {
        Path dir = Files.createTempDirectory("changeNotif_");
        Path file = dir.resolve(NAME+".properties");
        Files.write(file, "key=v0\nother=same\n".getBytes(StandardCharsets.UTF_8));
        try (ConfigFactory f = factory(dir))
            {
            Configuration plain = f.getConfig(NAME);
            Set<ConfigSchemaEntry> entries = new HashSet<>();
            entries.add(new ConfigSchemaEntry("key", ConfigEntryType.STRING));
            Configuration typed = f.getConfig(NAME, ConfigSchema.fromSchemaEntries(entries));
            assertNotSame(plain, typed, "a differing schema gives a second instance");

            Map<Configuration, LinkedBlockingQueue<String>> told = new HashMap<>();
            Map<Configuration, LinkedBlockingQueue<String>> toldKey = new HashMap<>();
            LinkedBlockingQueue<String> toldOther = new LinkedBlockingQueue<>();
            for (Configuration cfg : List.of(plain, typed))
                {
                LinkedBlockingQueue<String> q = new LinkedBlockingQueue<>();
                LinkedBlockingQueue<String> k = new LinkedBlockingQueue<>();
                cfg.subscribeToUpdates(loc -> q.add(read(cfg, "key")));
                cfg.subscribeToUpdates("key", loc -> k.add(read(cfg, "key")));
                told.put(cfg, q);
                toldKey.put(cfg, k);
                }
            plain.subscribeToUpdates("other", loc -> toldOther.add(read(plain, "other")));
            Thread.sleep(500); // the watch service settles

            for (String value : new String[]{"v1", "v2"})
                {
                Files.write(file, ("key="+value+"\nother=same\n").getBytes(StandardCharsets.UTF_8));
                for (Configuration cfg : List.of(plain, typed))
                    {
                    String which = (cfg == plain) ? "plain" : "typed";
                    assertEquals(value, told.get(cfg).poll(WAIT_S, TimeUnit.SECONDS), which+": told, reading the new value");
                    assertEquals(value, toldKey.get(cfg).poll(WAIT_S, TimeUnit.SECONDS), which+": key subscriber told, reading the new value");
                    }
                }
            assertNull(toldOther.poll(500, TimeUnit.MILLISECONDS), "'other' kept its value: its subscriber is not told");
            }
        }

    @Test
    void aFileCreatedAfterSubscribingTellsTheSubscribers() throws Exception
        {
        Path dir = Files.createTempDirectory("changeNotifNew_");
        try (ConfigFactory f = factory(dir))
            {
            Configuration cfg = f.getConfig(NAME);
            LinkedBlockingQueue<String> told = new LinkedBlockingQueue<>();
            LinkedBlockingQueue<String> toldKey = new LinkedBlockingQueue<>();
            cfg.subscribeToUpdates(loc -> told.add(read(cfg, "key")));
            cfg.subscribeToUpdates("key", loc -> toldKey.add(read(cfg, "key")));
            Thread.sleep(500);

            Files.write(dir.resolve(NAME+".properties"), "key=arrived\n".getBytes(StandardCharsets.UTF_8));

            assertEquals("arrived", told.poll(WAIT_S, TimeUnit.SECONDS), "the new file's layer tells the subscriber");
            assertEquals("arrived", toldKey.poll(WAIT_S, TimeUnit.SECONDS));
            }
        }

    @Test
    void aSecretWrittenAtRuntimeIsToldAndStaysIntact() throws Exception
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create(CO, APP);
        builder.setTestMode(true);
        builder.setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 100);
        try (ConfigFactory f = builder.build())
            {
            f.addConfigSchema("db", "[{\"KEY\":\"password\",\"TYPE\":\"STRING\",\"SECRET\":true}]");
            Configuration db = f.getConfig("db");
            db.put("password", "first-secret", ConfigScope.RUNTIME);
            LinkedBlockingQueue<String> told = new LinkedBlockingQueue<>();
            db.subscribeToUpdates("password", loc -> told.add("told"));

            db.put("password", "second-secret", ConfigScope.RUNTIME);

            assertEquals("told", told.poll(WAIT_S, TimeUnit.SECONDS), "a changed secret is told like any value");            SecretValue secret = db.getSecret("password");
            assertArrayEquals("second-secret".getBytes(StandardCharsets.UTF_8), secret.getValue(),
                    "comparing the values for the notification leaves the stored secret intact");
            }
        }

    @Test
    void oneCheckThreadPerFactory() throws Exception
        {
        Path dir = Files.createTempDirectory("changeNotifThreads_");
        long before = checkerThreads();
        try (ConfigFactory f = factory(dir))
            {
            for (int i = 0; i < 5; i++)
                { f.getConfig("config"+i).subscribeToUpdates(loc -> { }); }
            assertEquals(before+1, checkerThreads(), "five configurations, one change check thread");
            }
        }

    private static long checkerThreads()
        {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t->t.isAlive() && "mconfig-change-checker".equals(t.getName()))
                .count();
        }
}
//___EOF___
