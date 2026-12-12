package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-133: {@link ConfigEntry#getURI()} points at the entry inside JSON and YAML files with a JSON Pointer
 * fragment. Realistic input: real files in a USER test directory.
 */
class EntryUriFragmentTest
{
    private Path userDir;

    @BeforeEach
    void setUp() throws IOException
        { userDir = Files.createTempDirectory("mconfig-fragment-user"); }

    @AfterEach
    void tearDown() throws IOException
        {
        if (userDir == null || !Files.exists(userDir)) return;
        try (Stream<Path> paths = Files.walk(userDir))
            { paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete); }
        }

    private ConfigFactory factory() throws ConfigCheckedException
        {
        return ConfigFactoryBuilder.create("metabit", "FRAGMENT_TEST")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toAbsolutePath().toString()))
                .build();
        }

    @Test
    void jsonEntryUriCarriesJsonPointer() throws Exception
        {
        Files.write(userDir.resolve("net.json"), List.of("{\"server\": {\"port\": 8080, \"a b\": \"x\"}}"), StandardCharsets.UTF_8);
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("net");
            URI uri = cfg.getConfigEntryFromFullKey("server/port", EnumSet.of(ConfigScope.USER)).getURI();
            assertNotNull(uri);
            assertTrue(uri.toString().endsWith("net.json#/server/port"), uri.toString());
            assertEquals("/server/port", uri.getFragment());

            URI spaced = cfg.getConfigEntryFromFullKey("server/a b", EnumSet.of(ConfigScope.USER)).getURI();
            assertTrue(spaced.toString().endsWith("#/server/a%20b"), spaced.toString());
            assertEquals("/server/a b", spaced.getFragment());
            }
        }

    @Test
    void yamlEntryUriCarriesJsonPointer() throws Exception
        {
        Files.write(userDir.resolve("net.yaml"), List.of("server:", "  port: 8080"), StandardCharsets.UTF_8);
        try (ConfigFactory factory = factory())
            {
            URI uri = factory.getConfig("net").getConfigEntryFromFullKey("server/port", EnumSet.of(ConfigScope.USER)).getURI();
            assertNotNull(uri);
            assertEquals("/server/port", uri.getFragment(), uri.toString());
            }
        }

    @Test
    void propertiesEntryUriHasNoFragment() throws Exception
        {
        Files.write(userDir.resolve("net.properties"), List.of("server.port=8080"), StandardCharsets.UTF_8);
        try (ConfigFactory factory = factory())
            {
            URI uri = factory.getConfig("net").getConfigEntryFromFullKey("server.port", EnumSet.of(ConfigScope.USER)).getURI();
            assertNotNull(uri);
            assertNull(uri.getFragment(), uri.toString());
            assertTrue(uri.toString().endsWith("net.properties"), uri.toString());
            }
        }
}
//___EOF___
