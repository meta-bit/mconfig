package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * MLIB-191 F2: a write that reads will not return (a higher-ranked layer holds the key) is reported as SHADOWED.
 * Realistic input: .properties files in test directories; the shadowing file is read-only, as a file an administrator
 * owns would be.
 */
class ShadowedWriteTest
{
    private Path lowHostDir;
    private Path highHostDir;
    private Path userDir;
    private Path sessionDir;

    @BeforeEach
    void setUp() throws IOException
        {
        lowHostDir = Files.createTempDirectory("mconfig-shadow-low");
        highHostDir = Files.createTempDirectory("mconfig-shadow-high");
        userDir = Files.createTempDirectory("mconfig-shadow-user");
        sessionDir = Files.createTempDirectory("mconfig-shadow-session");
        }

    @AfterEach
    void tearDown() throws IOException
        {
        for (Path dir : new Path[]{lowHostDir, highHostDir, userDir, sessionDir})
            {
            if (dir == null || !Files.exists(dir)) continue;
            try (Stream<Path> paths = Files.walk(dir))
                {
                paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(f->
                    {
                    f.setWritable(true);
                    f.delete();
                    });
                }
            }
        }

    private ConfigFactory factory() throws ConfigCheckedException
        {
        return ConfigFactoryBuilder.create("metabit", "SHADOWED_WRITE_TEST")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.HOST, List.of(highHostDir.toAbsolutePath().toString(), lowHostDir.toAbsolutePath().toString()))
                .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toAbsolutePath().toString()))
                .setTestConfigPaths(ConfigScope.SESSION, List.of(sessionDir.toAbsolutePath().toString()))
                .build();
        }

    private static List<ConfigEvent> shadowed(Iterable<ConfigEvent> events)
        {
        List<ConfigEvent> found = new ArrayList<>();
        for (ConfigEvent event : events)
            {
            if (event.getKind() == ConfigEvent.Kind.SHADOWED)
                { found.add(event); }
            }
        return found;
        }

    @Test
    void sameScopeShadowIsAWarningAlsoAtTheDefaultDetailLevel() throws Exception
        {
        Path highFile = highHostDir.resolve("shadow.properties");
        Files.write(highFile, List.of("color=blue"), StandardCharsets.UTF_8);
        assertTrue(highFile.toFile().setWritable(false), "test setup: make the higher file read-only");
        assumeFalse(Files.isWritable(highFile), "running with rights that bypass permissions (e.g. root)");
        Files.write(lowHostDir.resolve("shadow.properties"), List.of("color=red"), StandardCharsets.UTF_8);

        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("shadow");
            ConfigWriteResult result = cfg.put("color", "green", ConfigScope.HOST);
            assertEquals("blue", cfg.getString("color"), "test setup: the read-only higher file wins");

            // the result says the same as the event, to the caller
            assertFalse(result.isEffective());
            assertFalse(result.isCreated(), "the lower file existed");
            assertEquals(ConfigScope.HOST, result.getScope());
            assertTrue(result.getLocation().toLocationString().contains(lowHostDir.getFileName().toString()), result.toString());
            assertTrue(result.getShadowingLocation().toLocationString().contains(highHostDir.getFileName().toString()), result.toString());
            assertEquals(1, result.getEvents().size());
            assertEquals(ConfigEvent.Kind.SHADOWED, result.getEvents().get(0).getKind());

            List<ConfigEvent> events = shadowed(cfg.getEvents());
            assertEquals(1, events.size(), events.toString());
            ConfigEvent event = events.get(0);
            assertEquals(ConfigEvent.Severity.WARNING, event.getSeverity());
            assertEquals(ConfigEvent.Domain.WRITE, event.getDomain());
            assertEquals("WRITE_SHADOWED", event.getDetailCode());
            assertEquals("color", event.getKeyPath());
            assertEquals(ConfigScope.HOST, event.getScope());
            assertEquals("HOST", event.getAttributes().get("shadowingScope"));
            assertTrue(event.getAttributes().get("shadowingLocation").contains(highHostDir.getFileName().toString()), event.getAttributes().toString());
            assertTrue(event.getLocation().toLocationString().contains(lowHostDir.getFileName().toString()), "the event names where the value was written: "+event.getLocation());
            assertFalse(event.getMessage().contains("green") || event.getMessage().contains("blue"), "never a value: "+event.getMessage());

            assertEquals(1, shadowed(factory.getEvents()).size(), "recorded at the default EVENTS_DETAIL_LEVEL (FAILURES_ONLY)");
            }
        }

    @Test
    void higherScopeShadowIsInformation() throws Exception
        {
        Files.write(sessionDir.resolve("shadow.properties"), List.of("color=blue"), StandardCharsets.UTF_8);
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("shadow");
            ConfigWriteResult result = cfg.put("color", "green", ConfigScope.USER);
            assertEquals("blue", cfg.getString("color"), "test setup: SESSION ranks above USER");
            assertFalse(result.isEffective());
            assertTrue(result.isCreated(), "no USER file existed; it was created for the write");
            assertTrue(result.getLocation().toLocationString().contains(userDir.getFileName().toString()), result.toString());

            List<ConfigEvent> events = shadowed(cfg.getEvents());
            assertEquals(1, events.size(), events.toString());
            assertEquals(ConfigEvent.Severity.INFO, events.get(0).getSeverity());
            assertEquals("SESSION", events.get(0).getAttributes().get("shadowingScope"));
            assertEquals(0, shadowed(factory.getEvents()).size(), "INFO is not recorded at FAILURES_ONLY");
            }
        }

    /** an empty set of scopes leaves nowhere to write: refused (it was ignored silently before 0.9.1) */
    @Test
    void emptyScopeSetIsRefused() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("shadow");
            ConfigException e = assertThrows(ConfigException.class, ()->cfg.put("color", "green", java.util.EnumSet.noneOf(ConfigScope.class)));
            assertEquals(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, e.getReason());
            }
        }

    @Test
    void effectiveWriteReportsNothing() throws Exception
        {
        Files.write(lowHostDir.resolve("shadow.properties"), List.of("color=red"), StandardCharsets.UTF_8);
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("shadow");
            ConfigWriteResult result = cfg.put("color", "green", ConfigScope.HOST);
            assertEquals("green", cfg.getString("color"));
            assertEquals(0, shadowed(cfg.getEvents()).size());
            assertTrue(result.isEffective());
            assertNull(result.getShadowingLocation());
            assertTrue(result.getEvents().isEmpty());
            assertFalse(result.isCreated());
            assertTrue(result.getLocation().toLocationString().contains(lowHostDir.getFileName().toString()), result.toString());
            }
        }
}
//___EOF___
