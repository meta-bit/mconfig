package org.metabit.platform.support.config.impl.source.filesystem;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFeatureInterface;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.source.filesystem.FilesystemFeatures;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.ConfigToolContexts;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-191 step 3: each platform marks the directory its conventions name for new files of a scope as the preferred
 * creation location. Core tries it first when a write needs a new file.
 */
class PreferredCreationLocationTest
{
    private static final String HOME = System.getProperty("user.home");

    private static FileConfigStorage storage(Map<ConfigFeatureInterface, Object> settings)
        {
        FileConfigStorage storage = new FileConfigStorage();
        storage.init(ConfigToolContexts.builder().settings(FactorySettings.of(settings)).logger(ConfigLoggers.none()).formats(new HashMap<>()).build());
        return storage;
        }

    /** the preferred creation locations of a scope, as paths */
    private static List<Path> preferred(SearchLocationList list, FileConfigStorage storage, ConfigScope scope)
        {
        List<Path> found = new ArrayList<>();
        for (ConfigStorageLocation location : list.getEntries())
            {
            if (location.getScope() == scope && storage.isPreferredCreationLocation(location))
                { found.add((Path) location.getHandle()); }
            }
        return found;
        }

    private static SearchLocationList linux(FileConfigStorage storage, Map<String, String> env)
        {
        SearchLocationList list = new SearchLocationList();
        new LinuxSearchPaths(env::get).initSearchPaths(list, "ACME", "roadrunner", null, storage);
        return list;
        }

    @Test
    void linuxDefaults()
        {
        FileConfigStorage storage = storage(Map.of());
        SearchLocationList list = linux(storage, Map.of());
        assertEquals(List.of(Paths.get(HOME, ".config", "ACME", "roadrunner")), preferred(list, storage, ConfigScope.USER));
        assertEquals(List.of(Paths.get("/etc/opt/ACME/roadrunner")), preferred(list, storage, ConfigScope.HOST));
        }

    @Test
    void linuxXdgConfigHomeIsTheUserWriteLocation()
        {
        FileConfigStorage storage = storage(Map.of());
        SearchLocationList list = linux(storage, Map.of("XDG_CONFIG_HOME", "/srv/home/cfg"));
        assertEquals(List.of(Paths.get("/srv/home/cfg/ACME/roadrunner")), preferred(list, storage, ConfigScope.USER));
        }

    @Test
    void linuxHostInEtcOnRequest()
        {
        FileConfigStorage storage = storage(Map.of(FilesystemFeatures.HOST_CREATE_LOCATION, "ETC"));
        SearchLocationList list = linux(storage, Map.of());
        assertEquals(List.of(Paths.get("/etc/roadrunner")), preferred(list, storage, ConfigScope.HOST));
        }

    @Test
    void linuxUnknownSettingValueKeepsTheDefault()
        {
        FileConfigStorage storage = storage(Map.of(FilesystemFeatures.HOST_CREATE_LOCATION, "usr"));
        SearchLocationList list = linux(storage, Map.of());
        assertEquals(List.of(Paths.get("/etc/opt/ACME/roadrunner")), preferred(list, storage, ConfigScope.HOST));
        }

    @Test
    void windowsAppDataAndProgramData()
        {
        FileConfigStorage storage = storage(Map.of());
        Map<String, String> env = Map.of("AppData", "/w/AppData/Roaming", "LocalAppData", "/w/AppData/Local",
                "UserProfile", "/w/user", "ProgramData", "/w/ProgramData", "AllUsersProfile", "/w/ProgramData");
        WindowsSearchPaths wsp = new WindowsSearchPaths()
            {
            @Override protected String getEnv(String name) { return env.get(name); }
            };
        SearchLocationList list = new SearchLocationList();
        wsp.initSearchPaths(list, "ACME", "roadrunner", null, storage);
        assertEquals(List.of(Paths.get("/w/AppData/Roaming/ACME/roadrunner")), preferred(list, storage, ConfigScope.USER));
        assertTrue(preferred(list, storage, ConfigScope.HOST).contains(Paths.get("/w/ProgramData/ACME/roadrunner")),
                preferred(list, storage, ConfigScope.HOST).toString());
        }

    @Test
    void macOsApplicationSupport()
        {
        FileConfigStorage storage = storage(Map.of());
        SearchLocationList list = new SearchLocationList();
        new MacOsSearchPaths().initSearchPaths(list, "ACME", "roadrunner", null, storage);
        assertEquals(List.of(Paths.get("/Library/Application Support/ACME/roadrunner")), preferred(list, storage, ConfigScope.HOST));
        List<Path> user = preferred(list, storage, ConfigScope.USER);
        assertEquals(1, user.size(), user.toString());
        String xdg = System.getenv("XDG_CONFIG_HOME");
        if (xdg == null || xdg.isEmpty())
            { assertEquals(Paths.get(HOME, "Library", "Application Support", "ACME", "roadrunner"), user.get(0)); }
        }
}
//___EOF___
