package org.metabit.platform.support.config.impl.source.filesystem;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.ConfigToolContexts;
import org.metabit.platform.support.config.ConfigFact;
import org.metabit.platform.support.config.ConfigFactKey;
import org.metabit.platform.support.config.ConfigFactKeyInterface;
import org.metabit.platform.support.config.ConfigFacts;
import org.metabit.platform.support.config.facts.OperatingSystem;
import org.metabit.platform.support.config.facts.PlatformDetection;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * which search paths an operating system gets (since 0.9.2): the BSDs, Solaris and Android the Unix (Linux) layout,
 * macOS its own; only an operating system mConfig does not know falls back to the minimal default paths. Runs on any
 * OS: only registration is checked.
 */
class SearchPathsByOsTest
{
    private static List<String> searchList(OperatingSystem os)
        {
        FileConfigStorage storage = new FileConfigStorage();
        storage.init(ConfigToolContexts.builder().settings(FactorySettings.of(Map.of())).logger(ConfigLoggers.none()).formats(new HashMap<>()).build());
        SearchLocationList list = new SearchLocationList();
        storage.initFileSearchLocations(list, os, "ACME", "roadrunner", "db");
        List<String> entries = new ArrayList<>();
        for (ConfigStorageLocation loc : list.getEntries())
            { entries.add(loc.getScope()+" "+loc.getHandle()); }
        return entries;
        }

    @Test
    void unixSystemsGetTheLinuxLayout()
        {
        List<String> linux = searchList(OperatingSystem.LINUX);
        assertTrue(linux.contains("HOST "+Paths.get("/usr/local/etc", "roadrunner", "db")), linux.toString());
        for (OperatingSystem os : new OperatingSystem[]{OperatingSystem.FREEBSD, OperatingSystem.OPENBSD, OperatingSystem.NETBSD, OperatingSystem.SOLARIS})
            { assertEquals(linux, searchList(os), os.name()); }
        }

    /** Android is detected, but keeps the Linux paths until its own have been reviewed on a device */
    @Test
    void androidKeepsTheLinuxPaths()
        {
        assertEquals(searchList(OperatingSystem.LINUX), searchList(OperatingSystem.ANDROID));
        }

    @Test
    void macOsGetsItsOwnPaths()
        {
        List<String> mac = searchList(OperatingSystem.MACOS);
        assertTrue(mac.stream().anyMatch(e -> e.contains("Application Support")), mac.toString());
        }

    /**
     * the operating system whose paths are searched is the fact {@code os} (since 0.9.2; before, the deprecated
     * setting CURRENT_PLATFORM_OS): an asserted value wins, and without the fact the running platform is used.
     */
    @Test
    void operatingSystemComesFromTheFact()
        {
        assertEquals(OperatingSystem.MACOS, FileConfigStorage.operatingSystemOf(factsWithOs("macos")));
        assertEquals(OperatingSystem.INVALID, FileConfigStorage.operatingSystemOf(factsWithOs("BeOS")), "unknown name: fallback paths");
        assertEquals(PlatformDetection.operatingSystem(), FileConfigStorage.operatingSystemOf(ConfigFacts.empty()), "no fact: the platform");
        assertEquals(PlatformDetection.operatingSystem(), FileConfigStorage.operatingSystemOf(null));
        }

    private static ConfigFacts factsWithOs(String value)
        {
        ConfigFact os = new ConfigFact(ConfigFactKey.OS, value, java.util.Collections.emptyList(), ConfigFact.Stability.STABLE,
                ConfigFact.Level.EXPLICIT, "code", null);
        return new ConfigFacts()
            {
            @Override public java.util.Optional<ConfigFact> get(ConfigFactKeyInterface key) { return (key == ConfigFactKey.OS) ? java.util.Optional.of(os) : java.util.Optional.empty(); }
            @Override public java.util.Optional<ConfigFact> get(String key) { return "os".equals(key) ? java.util.Optional.of(os) : java.util.Optional.empty(); }
            @Override public java.util.Set<ConfigFactKeyInterface> keys() { return java.util.Collections.singleton(ConfigFactKey.OS); }
            };
        }

    @Test
    void unknownSystemsFallBackToTheDefaultPaths()
        {
        List<String> unknown = searchList(OperatingSystem.INVALID);
        assertNotEquals(searchList(OperatingSystem.LINUX), unknown);
        assertTrue(unknown.contains("USER "+Paths.get(System.getProperty("user.home"), ".roadrunner", "db")), unknown.toString());
        }
}
//___EOF___
