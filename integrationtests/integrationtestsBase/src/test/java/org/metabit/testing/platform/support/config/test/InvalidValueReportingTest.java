package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.metabit.platform.support.config.*;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-172: configured values that fail their schema check are reported, not dropped silently.
 * Realistic input: .properties files in USER and HOST test directories, the schema as a
 * {@code x.mconfig-schema.json} resource on the class path ({@code .config/metabit/invalidValueTest/}).
 */
class InvalidValueReportingTest
{
    private static final String COMPANY = "metabit";
    private static final String APP     = "invalidValueTest";
    private static final String SECRET_VALUE = "short-s3cr3t!";

    private Path userDir;
    private Path hostDir;
    private PrintStream originalErr;
    private ByteArrayOutputStream capturedErr;

    @BeforeEach
    void setUp() throws IOException
        {
        userDir = Files.createTempDirectory("mconfig-invalid-user");
        hostDir = Files.createTempDirectory("mconfig-invalid-host");
        originalErr = System.err;
        capturedErr = new ByteArrayOutputStream();
        System.setErr(new PrintStream(capturedErr, true, StandardCharsets.UTF_8));
        }

    @AfterEach
    void tearDown() throws IOException
        {
        System.setErr(originalErr);
        deleteRecursively(userDir);
        deleteRecursively(hostDir);
        }

    private static void deleteRecursively(Path dir) throws IOException
        {
        if (dir == null || !Files.exists(dir)) return;
        try (Stream<Path> paths = Files.walk(dir))
            { paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete); }
        }

    private static void write(Path dir, String configName, String... lines) throws IOException
        {
        Files.write(dir.resolve(configName+".properties"), Arrays.asList(lines), StandardCharsets.UTF_8);
        }

    private ConfigFactoryBuilder builder(boolean exceptionOnMissing) throws ConfigCheckedException
        {
        return ConfigFactoryBuilder.create(COMPANY, APP)
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toAbsolutePath().toString()))
                .setTestConfigPaths(ConfigScope.HOST, List.of(hostDir.toAbsolutePath().toString()))
                .setFeature(ConfigFeature.LOGGING_TO_USE_IN_CONFIGLIB, "console")
                .setFeature(ConfigFeature.EXCEPTION_ON_MISSING_ENTRY, exceptionOnMissing);
        }

    private static List<ConfigEvent> rejected(Iterable<ConfigEvent> events)
        {
        List<ConfigEvent> result = new ArrayList<>();
        for (ConfigEvent event : events)
            {
            if (event.getKind() == ConfigEvent.Kind.VALUE_REJECTED) result.add(event);
            }
        return result;
        }

    private static List<ConfigEvent> rejectedFor(Iterable<ConfigEvent> events, String key)
        {
        return rejected(events).stream().filter(e -> key.equals(e.getKeyPath())).collect(Collectors.toList());
        }

    private static ConfigEvent single(List<ConfigEvent> events)
        {
        assertEquals(1, events.size(), events.toString());
        return events.get(0);
        }

    private String log()
        { return capturedErr.toString(StandardCharsets.UTF_8); }

    // ---------------------------------------------------------------------------------------------------------------
    // the reproduction table of the ticket

    @ParameterizedTest
    @ValueSource(strings = {"", "FAILURES_ONLY", "NORMAL", "VERBOSE"})
    void reproductionTableFallsBackAndReports(String detailLevel) throws Exception
        {
        write(userDir, "x", "bad.length=8", "database.type=bogus", "nodef.length=8");
        ConfigFactoryBuilder b = builder(false);
        if (!detailLevel.isEmpty()) b.setFeature(ConfigFeature.EVENTS_DETAIL_LEVEL, detailLevel);
        try (ConfigFactory factory = b.build())
            {
            Configuration config = factory.getConfig("x");
            assertEquals(34, config.getInteger("bad.length"));
            assertEquals("embedded", config.getString("database.type"));
            assertNull(config.getInteger("nodef.length"));

            ConfigEvent badLength = single(rejectedFor(config.getEvents(), "bad.length"));
            assertEquals("RANGE", badLength.getAttributes().get("reason"));
            assertEquals("[22, 256]", badLength.getAttributes().get("rule"));
            assertEquals("DEFAULT", badLength.getAttributes().get("usedInstead"));
            assertEquals("\"8\"", badLength.getAttributes().get("value"));
            assertEquals(ConfigScope.USER, badLength.getScope());
            assertEquals("x", badLength.getConfigName());
            assertEquals(ConfigEvent.Severity.WARNING, badLength.getSeverity());
            assertTrue(badLength.getLocation().toLocationString().contains(userDir.getFileName().toString()), badLength.getLocation().toLocationString());

            ConfigEvent dbType = single(rejectedFor(config.getEvents(), "database.type"));
            assertEquals("ENUM", dbType.getAttributes().get("reason"));
            assertEquals("DEFAULT", dbType.getAttributes().get("usedInstead"));

            ConfigEvent nodef = single(rejectedFor(config.getEvents(), "nodef.length"));
            assertEquals("NONE", nodef.getAttributes().get("usedInstead"));

            // factory-level list too
            assertEquals(3, rejected(factory.getEvents()).size(), factory.getEvents().toString());
            // and the log: one WARNING per rejected value, naming key and location
            String log = log();
            assertTrue(log.contains("\"bad.length\""), log);
            assertTrue(log.contains(userDir.getFileName().toString()), log);
            assertTrue(log.contains("schema DEFAULT is used instead"), log);
            }
        }

    @Test
    void rejectedValueWithoutDefaultThrowsInvalidValueNotNoMatchingEntry() throws Exception
        {
        write(userDir, "x", "nodef.length=8");
        try (ConfigFactory factory = builder(true).build())
            {
            Configuration config = factory.getConfig("x");
            ConfigException ex = assertThrows(ConfigException.class, () -> config.getInteger("nodef.length"));
            assertEquals(ConfigException.ConfigExceptionReason.INVALID_VALUE, ex.getReason());
            assertTrue(ex.getMessage().contains("nodef.length"), ex.getMessage());
            assertTrue(ex.getMessage().contains(userDir.getFileName().toString()), ex.getMessage());
            assertEquals(1, rejectedFor(config.getEvents(), "nodef.length").size());
            // a key that is really missing keeps NO_MATCHING_ENTRY
            ConfigException missing = assertThrows(ConfigException.class, () -> config.getString("not.configured.anywhere"));
            assertEquals(ConfigException.ConfigExceptionReason.NO_MATCHING_ENTRY, missing.getReason());
            }
        }

    @Test
    void booleanTypeErrorIsReportedAsType() throws Exception
        {
        write(userDir, "x", "flag=yes please");
        try (ConfigFactory factory = builder(true).build())
            {
            Configuration config = factory.getConfig("x");
            assertEquals(Boolean.FALSE, config.getBoolean("flag"));
            assertEquals("TYPE", single(rejectedFor(config.getEvents(), "flag")).getAttributes().get("reason"));
            }
        }

    // ---------------------------------------------------------------------------------------------------------------
    // reported once (D1)

    @Test
    void reportedOnceOverRepeatedReads() throws Exception
        {
        write(userDir, "x", "bad.length=8");
        try (ConfigFactory factory = builder(true).build())
            {
            Configuration config = factory.getConfig("x");
            for (int i = 0; i < 5; i++)
                { assertEquals(34, config.getInteger("bad.length")); }
            assertEquals(1, rejectedFor(config.getEvents(), "bad.length").size());
            assertEquals(1, rejectedFor(factory.getEvents(), "bad.length").size());
            String log = log();
            assertEquals(log.indexOf("\"bad.length\""), log.lastIndexOf("\"bad.length\""), log);
            }
        }

    @Test
    void reportedAgainAfterTheFileChanges() throws Exception
        {
        write(userDir, "x", "bad.length=8");
        try (ConfigFactory factory = builder(true).setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 100).build())
            {
            Configuration config = factory.getConfig("x");
            assertEquals(34, config.getInteger("bad.length"));
            assertEquals(34, config.getInteger("bad.length"));
            assertEquals(1, rejectedFor(config.getEvents(), "bad.length").size());

            CountDownLatch changed = new CountDownLatch(1);
            config.subscribeToUpdates(location -> changed.countDown());
            Thread.sleep(1000); // let the watcher settle, as in TestFileChangeNotification
            write(userDir, "x", "bad.length=9");
            assertTrue(changed.await(10, TimeUnit.SECONDS), "no change notification");
            Thread.sleep(200); // the reset listener runs on the same notification

            assertEquals(34, config.getInteger("bad.length"));
            assertEquals(2, rejectedFor(config.getEvents(), "bad.length").size());
            }
        }

    // ---------------------------------------------------------------------------------------------------------------
    // secrets

    @Test
    void secretValueIsMaskedInLogEventAndException() throws Exception
        {
        write(userDir, "x", "db.password="+SECRET_VALUE);
        try (ConfigFactory factory = builder(true).build())
            {
            Configuration config = factory.getConfig("x");
            ConfigException ex = assertThrows(ConfigException.class, () -> config.getSecret("db.password"));
            assertEquals(ConfigException.ConfigExceptionReason.INVALID_VALUE, ex.getReason());
            assertFalse(ex.getMessage().contains("s3cr3t"), ex.getMessage());

            ConfigEvent event = single(rejectedFor(config.getEvents(), "db.password"));
            assertEquals("[REDACTED]", event.getAttributes().get("value"));
            assertFalse(event.getMessage().contains("s3cr3t"), event.getMessage());
            assertFalse(event.getAttributes().toString().contains("s3cr3t"), event.getAttributes().toString());

            for (ConfigEvent e : config.validate())
                {
                assertFalse(e.getMessage().contains("s3cr3t"), e.getMessage());
                assertFalse(e.getAttributes().toString().contains("s3cr3t"));
                }
            for (ConfigEvent e : factory.validateAll())
                { assertFalse(e.getMessage().contains("s3cr3t"), e.getMessage()); }
            String log = log();
            assertTrue(log.contains("db.password"), log);
            assertFalse(log.contains("s3cr3t"), log);
            }
        }

    // ---------------------------------------------------------------------------------------------------------------
    // FALLBACK and FAIL

    @Test
    void fallbackUsesAValidLowerLayer() throws Exception
        {
        write(userDir, "x", "bad.length=8");
        write(hostDir, "x", "bad.length=100");
        try (ConfigFactory factory = builder(true).build())
            {
            Configuration config = factory.getConfig("x");
            assertEquals(100, config.getInteger("bad.length"));
            ConfigEvent event = single(rejectedFor(config.getEvents(), "bad.length"));
            assertEquals("LOWER_LAYER", event.getAttributes().get("usedInstead"));
            assertTrue(event.getAttributes().get("usedInsteadLocation").contains(hostDir.getFileName().toString()), event.getAttributes().toString());
            }
        }

    @Test
    void failDoesNotUseALowerLayerNorTheDefault() throws Exception
        {
        write(userDir, "x", "strict.length=8");
        write(hostDir, "x", "strict.length=100");
        try (ConfigFactory factory = builder(false).build()) // even without EXCEPTION_ON_MISSING_ENTRY
            {
            Configuration config = factory.getConfig("x");
            ConfigException ex = assertThrows(ConfigException.class, () -> config.getInteger("strict.length"));
            assertEquals(ConfigException.ConfigExceptionReason.INVALID_VALUE, ex.getReason());
            assertTrue(ex.getMessage().contains("FAIL"), ex.getMessage());
            ConfigEvent event = single(rejectedFor(config.getEvents(), "strict.length"));
            assertEquals("NONE", event.getAttributes().get("usedInstead"));
            assertEquals("FAIL", event.getAttributes().get("onInvalid"));
            }
        }

    @Test
    void globalSettingFailsEntriesWithoutOnInvalid() throws Exception
        {
        write(userDir, "x", "bad.length=8", "lenient.length=8");
        write(hostDir, "x", "bad.length=100");
        try (ConfigFactory factory = builder(true).setFeature(ConfigFeature.EXCEPTION_ON_INVALID_ENTRY, true).build())
            {
            Configuration config = factory.getConfig("x");
            ConfigException ex = assertThrows(ConfigException.class, () -> config.getInteger("bad.length"));
            assertEquals(ConfigException.ConfigExceptionReason.INVALID_VALUE, ex.getReason());
            // the per-entry key wins over the global setting
            assertEquals(34, config.getInteger("lenient.length"));
            assertEquals(1, rejectedFor(config.getEvents(), "lenient.length").size());
            }
        }

    @Test
    void globalSettingOffByDefault() throws Exception
        {
        write(userDir, "x", "bad.length=8");
        try (ConfigFactory factory = builder(true).build())
            {
            assertEquals(34, factory.getConfig("x").getInteger("bad.length"));
            }
        }

    // ---------------------------------------------------------------------------------------------------------------
    // validate() and validateAll()

    @Test
    void validateFindsKeysNeverRead() throws Exception
        {
        write(userDir, "x", "bad.length=8", "database.type=postgres", "strict.length=8");
        try (ConfigFactory factory = builder(true).build())
            {
            Configuration config = factory.getConfig("x");
            List<ConfigEvent> result = config.validate();
            Set<String> keys = result.stream().map(ConfigEvent::getKeyPath).collect(Collectors.toSet());
            assertEquals(Set.of("bad.length", "strict.length"), keys);
            // validate() does not throw for FAIL entries; it reports them
            assertEquals("FAIL", result.stream().filter(e -> e.getKeyPath().equals("strict.length")).findFirst().get().getAttributes().get("onInvalid"));
            // a second call returns the same findings, but logs and records nothing new
            assertEquals(2, config.validate().size());
            assertEquals(2, rejected(config.getEvents()).size());
            }
        }

    @Test
    void validateAllFindsConfigurationsNeverOpened() throws Exception
        {
        write(userDir, "x", "bad.length=8");
        write(userDir, "other", "port=99999");
        try (ConfigFactory factory = builder(true).build())
            {
            List<ConfigEvent> result = factory.validateAll(); // nothing opened before
            Map<String, Set<String>> byConfig = new TreeMap<>();
            for (ConfigEvent e : result)
                { byConfig.computeIfAbsent(e.getConfigName(), k -> new TreeSet<>()).add(e.getKeyPath()); }
            assertEquals(Set.of("port"), byConfig.get("other"), result.toString());
            assertEquals(Set.of("bad.length"), byConfig.get("x"), result.toString());
            assertEquals(2, rejected(factory.getEvents()).size());
            }
        }

    @Test
    void validateAllIsEmptyWhenEverythingPasses() throws Exception
        {
        write(userDir, "x", "bad.length=100", "database.type=mariadb");
        write(userDir, "other", "port=8080");
        try (ConfigFactory factory = builder(true).build())
            {
            assertEquals(List.of(), factory.validateAll());
            assertEquals(List.of(), factory.getConfig("x").validate());
            }
        }
}
//___EOF___
