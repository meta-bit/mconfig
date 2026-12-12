package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.source.filesystem.FilesSource;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-170: a directory added with {@link FilesSource} is read and written through the factory's files storage, at its
 * scope. Realistic input: .properties files in a USER test directory and in the added directory.
 */
class FilesSourceTest
{
    private Path userDir;
    private Path addedDir;

    @BeforeEach
    void setUp() throws IOException
        {
        userDir = Files.createTempDirectory("mconfig-fs-user");
        addedDir = Files.createTempDirectory("mconfig-fs-added");
        }

    @AfterEach
    void tearDown() throws IOException
        {
        for (Path dir : new Path[]{userDir, addedDir})
            {
            if (dir == null || !Files.exists(dir)) continue;
            try (Stream<Path> paths = Files.walk(dir))
                { paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete); }
            }
        }

    private ConfigFactoryBuilder builder() throws ConfigCheckedException
        {
        return ConfigFactoryBuilder.create("metabit", "FILES_SOURCE_TEST")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toAbsolutePath().toString()));
        }

    @Test
    void addedDirectoryIsReadAtItsScope() throws Exception
        {
        Files.write(userDir.resolve("fs.properties"), List.of("color=blue", "size=1"), StandardCharsets.UTF_8);
        Files.write(addedDir.resolve("fs.properties"), List.of("color=green"), StandardCharsets.UTF_8);
        try (ConfigFactory factory = builder().addSource(FilesSource.directory(addedDir).scope(ConfigScope.SESSION).build()).build())
            {
            Configuration cfg = factory.getConfig("fs");
            assertEquals("green", cfg.getString("color"), "SESSION ranks above USER");
            assertEquals("1", cfg.getString("size"), "keys not in the added directory still come from below");
            assertEquals(ConfigScope.SESSION, cfg.getConfigEntryFromFullKey("color", EnumSet.allOf(ConfigScope.class)).getScope());
            }
        }

    @Test
    void addedDirectoryIsReadThroughTheFactorysFilesInstance() throws Exception
        {
        try (ConfigFactory factory = builder().addSource(FilesSource.directory(addedDir).scope(ConfigScope.SESSION).build()).build())
            {
            Set<ConfigStorageInstance> fileInstances = Collections.newSetFromMap(new IdentityHashMap<>());
            boolean found = false;
            for (ConfigLocation location : factory.getSearchList())
                {
                ConfigStorageLocation l = (ConfigStorageLocation) location;
                if ("files".equals(l.getStorage().getProviderID()))
                    { fileInstances.add(l.getStorage()); }
                if (addedDir.equals(l.getHandle()))
                    { found = true; }
                }
            assertTrue(found, "the added directory is in the search list");
            assertEquals(1, fileInstances.size(), "no second files instance: the source shares the default one");
            }
        }

    @Test
    void writesAtItsScopeGoToTheAddedDirectory() throws Exception
        {
        Files.write(addedDir.resolve("fs.properties"), List.of("color=green"), StandardCharsets.UTF_8);
        try (ConfigFactory factory = builder().addSource(FilesSource.directory(addedDir).scope(ConfigScope.SESSION).build()).build())
            {
            factory.getConfig("fs").put("color", "red", ConfigScope.SESSION);
            }
        assertTrue(Files.readAllLines(addedDir.resolve("fs.properties"), StandardCharsets.UTF_8).contains("color=red"),
                "read/write agreement: the file the value came from is the one written");
        }

    @Test
    void scopeIsRequired()
        {
        assertThrows(IllegalStateException.class, ()->FilesSource.directory(addedDir).build());
        assertThrows(IllegalArgumentException.class, ()->FilesSource.directory(null));
        }
}
//___EOF___
