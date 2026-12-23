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
import java.nio.file.Paths;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The documented way to get the directory of a file location (documentation 3.3.1.4, examples/snippets.md section
 * 10), through the public {@link ConfigLocation} API only. Realistic input: a .properties file in a USER test
 * directory, and a USER test directory that does not exist yet.
 */
class LocationDirectoryTest
{
    private Path userDir;
    private Path missingDir;

    @BeforeEach
    void setUp() throws IOException
        {
        userDir = Files.createTempDirectory("mconfig-locdir-user").toRealPath();
        missingDir = userDir.resolveSibling(userDir.getFileName()+"-not-yet");
        }

    @AfterEach
    void tearDown() throws IOException
        {
        if (userDir == null || !Files.exists(userDir)) return;
        try (Stream<Path> paths = Files.walk(userDir))
            { paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete); }
        }

    private ConfigFactory factory() throws ConfigCheckedException
        {
        return ConfigFactoryBuilder.create("metabit", "LOCATION_DIRECTORY_TEST")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toString(), missingDir.toString()))
                .build();
        }

    /** the recipe of the documentation: a file URI, then the file's parent. */
    private static Path directoryOfSource(ConfigLocation location)
        {
        URI uri = location.getURI("", null);
        if (!"file".equals(uri.getScheme()))
            { return null; }
        Path path = Paths.get(uri);
        return Files.isDirectory(path) ? path : path.getParent();
        }

    @Test
    void sourceLocationOfAFileGivesItsDirectory() throws Exception
        {
        Files.write(userDir.resolve("locdir.properties"), List.of("color=blue"), StandardCharsets.UTF_8);
        try (ConfigFactory factory = factory())
            {
            Configuration cfg = factory.getConfig("locdir");
            List<Path> directories = new ArrayList<>();
            for (ConfigLocation location : cfg.getSourceLocations())
                {
                Path directory = directoryOfSource(location);
                if (directory != null)
                    { directories.add(directory); }
                }
            assertEquals(List.of(userDir), directories, "the one file layer, and its directory");

            ConfigEntry entry = cfg.getConfigEntryFromFullKey("color", EnumSet.allOf(ConfigScope.class));
            assertNotNull(entry);
            assertEquals(userDir.resolve("locdir.properties"), Paths.get(entry.getLocation().getURI("", null)),
                    "an entry's location is the file it was read from");
            assertEquals(userDir, directoryOfSource(entry.getLocation()));
            }
        }

    @Test
    void searchListLocationIsTheDirectoryItselfEvenIfMissing() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            Set<Path> searched = new HashSet<>();
            for (ConfigLocation location : factory.getSearchList())
                {
                URI uri = location.getURI("", null);
                if (location.getScope() == ConfigScope.USER && "file".equals(uri.getScheme()))
                    { searched.add(Paths.get(uri)); }
                }
            // test mode adds its own default USER directory as well
            assertTrue(searched.containsAll(Set.of(userDir, missingDir)),
                    ()->"search-list file locations are the directories, also ones that do not exist yet: "+searched);
            }
        }

    @Test
    void nonFileLocationsAreSkippedNotFailed() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            for (ConfigLocation location : factory.getSearchList())
                {
                URI uri = location.getURI("", null);
                assertNotNull(uri, ()->"every search-list location has a URI: "+location);
                }
            }
        }
}
//___EOF___
