package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;

import java.util.EnumSet;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * the JAR storage's class path levels (MLIB-211): each level is a location of its own and reads its own path only,
 * most specific first, as the filesystem storage does with its directories. Bundled files in the test resources:
 * {@code .config/metabit/jarLevelsTest/levels.properties} (a), {@code .config/jarLevelsTest/levels.properties} (a, b),
 * {@code .config/levels.properties} (a, b, c).
 * <p>
 * Until 0.9.1 each of the storage's four locations read the first file found over all levels: the most specific file
 * came in four times, the less specific ones never, so {@code b} and {@code c} were missing.
 */
class JarLevelsTest
{
    @Test
    void eachLevelReadsItsOwnFileMostSpecificFirst() throws Exception
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "jarLevelsTest").setTestMode(true).build())
            {
            Configuration cfg = factory.getConfig("levels");
            assertEquals("specific", cfg.getString("a"));
            assertEquals("app", cfg.getString("b"), "a key missing from the specific file comes from the next level");
            assertEquals("shared", cfg.getString("c"));

            List<String> trace = cfg.getEntryTrace("a", EnumSet.allOf(ConfigScope.class)).stream()
                    .map(e -> e.getLocation().toLocationString()).collect(Collectors.toList());
            assertEquals(List.of(
                    "config:[PRODUCT]:JAR:/.config/metabit/jarLevelsTest/levels.properties",
                    "config:[PRODUCT]:JAR:/.config/jarLevelsTest/levels.properties",
                    "config:[PRODUCT]:JAR:/.config/levels.properties"), trace,
                    "one layer per level, named by its resource, most specific first");
            }
        }
}
//___EOF___
