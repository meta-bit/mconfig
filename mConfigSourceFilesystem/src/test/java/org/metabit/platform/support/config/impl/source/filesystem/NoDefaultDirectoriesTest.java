package org.metabit.platform.support.config.impl.source.filesystem;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.ConfigScope;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** NO_DEFAULT_DIRECTORIES (since 0.9.1): the filesystem storage searches only the directories given to it. */
class NoDefaultDirectoriesTest
{
    @TempDir
    Path dir;

    private static List<ConfigLocation> fileLocations(ConfigFactory factory)
        {
        return factory.getSearchList().stream()
                .filter(l->l.toLocationString().contains(":files:"))
                .collect(Collectors.toList());
        }

    @Test
    void onlyTheGivenDirectoriesAreSearched()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "NO_DEFAULT_DIRS_TEST")
                .setFeature(ConfigFeature.NO_DEFAULT_DIRECTORIES, true)
                .setFeature(ConfigFeature.ADDITIONAL_RUNTIME_DIRECTORIES, List.of(dir.toString(), "HOST:"+dir.resolve("h")))
                .build())
            {
            List<ConfigLocation> files = fileLocations(factory);
            assertEquals(2, files.size(), "only the two given directories: "+files);
            assertTrue(files.stream().anyMatch(l->l.getScope() == ConfigScope.RUNTIME && l.toLocationString().endsWith(dir.toString())), files::toString);
            assertTrue(files.stream().anyMatch(l->l.getScope() == ConfigScope.HOST && l.toLocationString().endsWith(dir.resolve("h").toString())), files::toString);
            }
        }

    @Test
    void withoutTheSettingTheStandardDirectoriesStay()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "NO_DEFAULT_DIRS_TEST")
                .setFeature(ConfigFeature.ADDITIONAL_RUNTIME_DIRECTORIES, List.of(dir.toString()))
                .build())
            {
            assertTrue(fileLocations(factory).size() > 1, "standard directories expected next to the given one");
            }
        }

    @Test
    void isCodeOnlyBecauseItLeavesOutPolicyDirectories()
        {
        assertEquals(ConfigFeature.SettingLevel.CODE_ONLY, ConfigFeature.NO_DEFAULT_DIRECTORIES.getSettingLevel());
        }
}
//___EOF___
