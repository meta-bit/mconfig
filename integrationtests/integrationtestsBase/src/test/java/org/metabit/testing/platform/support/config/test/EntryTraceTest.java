package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.schema.ValidationResult;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-133: {@link Configuration#getEntryTrace(String)} lists every entry for a key, highest priority first,
 * rejected values included and marked. Realistic input: .properties files in USER and HOST test directories,
 * the schema {@code x.mconfig-schema.json} from {@code .config/metabit/invalidValueTest/} on the class path.
 */
class EntryTraceTest
{
    private static final String COMPANY = "metabit";
    private static final String APP     = "invalidValueTest";

    private Path userDir;
    private Path hostDir;

    @BeforeEach
    void setUp() throws IOException
        {
        userDir = Files.createTempDirectory("mconfig-trace-user");
        hostDir = Files.createTempDirectory("mconfig-trace-host");
        }

    @AfterEach
    void tearDown() throws IOException
        {
        for (Path dir : new Path[]{userDir, hostDir})
            {
            if (dir == null || !Files.exists(dir)) continue;
            try (Stream<Path> paths = Files.walk(dir))
                { paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete); }
            }
        }

    private static void write(Path dir, String... lines) throws IOException
        {
        Files.write(dir.resolve("x.properties"), Arrays.asList(lines), StandardCharsets.UTF_8);
        }

    private ConfigFactory factory() throws ConfigCheckedException
        {
        return ConfigFactoryBuilder.create(COMPANY, APP)
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toAbsolutePath().toString()))
                .setTestConfigPaths(ConfigScope.HOST, List.of(hostDir.toAbsolutePath().toString()))
                .build();
        }

    @Test
    void traceListsAllEntriesHighestFirstWithRejectedMarked() throws Exception
        {
        write(userDir, "bad.length=8");    // outside [22, 256]: rejected
        write(hostDir, "bad.length=40");   // valid
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("x");
            List<ConfigEntry> trace = cfg.getEntryTrace("bad.length");

            assertEquals(3, trace.size(), "USER, HOST and the schema default: "+trace);
            assertEquals(ConfigScope.USER, trace.get(0).getScope());
            assertEquals("8", trace.get(0).getValueAsString());
            ValidationResult rejected = trace.get(0).getValidationResult();
            assertFalse(rejected.isValid());
            assertEquals(ValidationResult.Reason.RANGE, rejected.getReason());

            assertEquals(ConfigScope.HOST, trace.get(1).getScope());
            assertEquals(40, trace.get(1).getValueAsInteger());
            assertTrue(trace.get(1).getValidationResult().isValid());

            assertEquals(34, trace.get(2).getValueAsInteger(), "schema default last");
            assertTrue(trace.get(2).getValidationResult().isValid());

            // the first valid entry of the trace is what the getter returns
            assertEquals(40, cfg.getInteger("bad.length"));
            }
        }

    @Test
    void traceDoesNotReportOrThrowEvenForFail() throws Exception
        {
        write(userDir, "strict.length=8"); // ON_INVALID: FAIL
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("x");
            List<ConfigEntry> trace = cfg.getEntryTrace("strict.length");
            assertFalse(trace.get(0).getValidationResult().isValid());
            for (ConfigEvent event : cfg.getEvents())
                { assertNotEquals(ConfigEvent.Kind.VALUE_REJECTED, event.getKind(), "the trace must not report"); }
            ConfigException thrown = assertThrows(ConfigException.class, ()->cfg.getInteger("strict.length"));
            assertEquals(ConfigException.ConfigExceptionReason.INVALID_VALUE, thrown.getReason());
            }
        }

    @Test
    void scopeOverloadLimitsTheTrace() throws Exception
        {
        write(userDir, "bad.length=8");
        write(hostDir, "bad.length=40");
        try (ConfigFactory factory = factory())
            {
            List<ConfigEntry> trace = factory.getConfig("x").getEntryTrace("bad.length", EnumSet.of(ConfigScope.HOST));
            assertEquals(1, trace.size());
            assertEquals(ConfigScope.HOST, trace.get(0).getScope());
            }
        }

    @Test
    void unknownKeyGivesEmptyTrace() throws Exception
        {
        write(userDir, "bad.length=40");
        try (ConfigFactory factory = factory())
            {
            List<ConfigEntry> trace = factory.getConfig("x").getEntryTrace("no.such.key");
            assertNotNull(trace);
            assertTrue(trace.isEmpty());
            }
        }

    @Test
    void rejectedSecretStaysRedacted() throws Exception
        {
        write(userDir, "db.password=short-s3cr3t!"); // fails the pattern
        try (ConfigFactory factory = factory())
            {
            List<ConfigEntry> trace = factory.getConfig("x").getEntryTrace("db.password");
            assertEquals(1, trace.size());
            ConfigEntry entry = trace.get(0);
            assertFalse(entry.getValidationResult().isValid());
            assertTrue(entry.isSecret());
            assertFalse(entry.toString().contains("short-s3cr3t!"), "secret value in toString(): "+entry);
            }
        }
}
//___EOF___
