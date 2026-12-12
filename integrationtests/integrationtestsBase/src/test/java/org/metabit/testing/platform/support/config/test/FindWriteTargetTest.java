package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-133: {@link Configuration#findWriteTarget(String, ConfigScope)} is a dry run that agrees with the
 * following {@code put()}. Realistic input: .properties files in USER and HOST test directories.
 */
class FindWriteTargetTest
{
    private Path userDir;
    private Path hostDir;

    @BeforeEach
    void setUp() throws IOException
        {
        userDir = Files.createTempDirectory("mconfig-wt-user");
        hostDir = Files.createTempDirectory("mconfig-wt-host");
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

    private ConfigFactory factory() throws ConfigCheckedException
        {
        return ConfigFactoryBuilder.create("metabit", "WRITE_TARGET_TEST")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toAbsolutePath().toString()))
                .setTestConfigPaths(ConfigScope.HOST, List.of(hostDir.toAbsolutePath().toString()))
                .build();
        }

    @Test
    void existingLayerHoldingTheKeyIsTheTarget() throws Exception
        {
        Files.write(userDir.resolve("wt.properties"), List.of("color=blue"), StandardCharsets.UTF_8);
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("wt");
            ConfigLocation target = cfg.findWriteTarget("color", ConfigScope.USER);
            assertNotNull(target);
            assertTrue(target.toLocationString().endsWith("wt.properties"), target.toLocationString());

            cfg.put("color", "green", ConfigScope.USER);
            assertEquals(target, cfg.getConfigEntryFromFullKey("color", EnumSet.of(ConfigScope.USER)).getLocation(),
                    "put() wrote where findWriteTarget() said");
            }
        }

    @Test
    void keyInLowerLayerOfTheScopeWinsOverTheFirstWritableLayer() throws Exception
        {
        Path secondUserDir = Files.createTempDirectory("mconfig-wt-user2");
        try
            {
            Files.write(userDir.resolve("wt.properties"), List.of("other=1"), StandardCharsets.UTF_8);
            Files.write(secondUserDir.resolve("wt.properties"), List.of("other=2"), StandardCharsets.UTF_8);
            ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "WRITE_TARGET_TEST")
                    .setTestMode(true)
                    .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toAbsolutePath().toString(), secondUserDir.toAbsolutePath().toString()))
                    .setTestConfigPaths(ConfigScope.HOST, List.of(hostDir.toAbsolutePath().toString()));
            // which of the two USER files has the lower priority? The trace lists highest first.
            Path lower;
            try (ConfigFactory probe = builder.build())
                {
                List<ConfigEntry> trace = probe.getConfig("wt").getEntryTrace("other", EnumSet.of(ConfigScope.USER));
                assertEquals(2, trace.size());
                lower = "1".equals(trace.get(1).getValueAsString()) ? userDir : secondUserDir;
                }
            Files.write(lower.resolve("wt.properties"), List.of("other=0", "color=blue"), StandardCharsets.UTF_8);

            try (ConfigFactory factory = builder.build())
                {
                Configuration cfg = factory.getConfig("wt");
                ConfigLocation holder = cfg.getConfigEntryFromFullKey("color", EnumSet.of(ConfigScope.USER)).getLocation();
                ConfigLocation target = cfg.findWriteTarget("color", ConfigScope.USER);
                assertEquals(holder, target, "the layer holding the key, not the first writable one");
                assertTrue(target.toLocationString().contains(lower.getFileName().toString()), target.toLocationString());

                cfg.put("color", "green", ConfigScope.USER);
                assertEquals(target, cfg.getConfigEntryFromFullKey("color", EnumSet.of(ConfigScope.USER)).getLocation());
                }
            }
        finally
            {
            try (Stream<Path> paths = Files.walk(secondUserDir))
                { paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete); }
            }
        }

    @Test
    void withoutLayerTheSearchLocationIsTheTargetAndNothingIsCreated() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("wt");
            ConfigLocation target = cfg.findWriteTarget("color", ConfigScope.USER);
            assertNotNull(target);
            try (Stream<Path> files = Files.list(userDir))
                { assertEquals(0, files.count(), "dry run must not create a file"); }

            cfg.put("color", "green", ConfigScope.USER);
            ConfigLocation written = cfg.getConfigEntryFromFullKey("color", EnumSet.of(ConfigScope.USER)).getLocation();
            ConfigStorageLocation layerLocation = (ConfigStorageLocation) written;
            assertEquals(target, layerLocation.getParent(), "the new layer lies in the search location named before");
            }
        }

    @Test
    void scopeWithoutWritableStorageGivesNull() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            // a scope where no search location has a writable storage
            ConfigScope unwritable = null;
            for (ConfigScope scope : ConfigScope.values())
                {
                boolean writable = false;
                for (ConfigLocation location : factory.getSearchList())
                    {
                    if (location.getScope() == scope && ((ConfigStorageLocation) location).getStorage().isGenerallyWriteable())
                        { writable = true; }
                    }
                if (!writable)
                    { unwritable = scope; break; }
                }
            assertNotNull(unwritable, "test setup: every scope has a writable location");
            assertNull(factory.getConfig("wt").findWriteTarget("color", unwritable), "scope "+unwritable);
            }
        }
}
//___EOF___
