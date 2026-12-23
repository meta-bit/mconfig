package org.metabit.platform.support.config.impl.source.filesystem;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigFileFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.ConfigToolContexts;
import org.mockito.Mockito;

import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * macOS search paths (since 0.9.1): Apple's Application Support, ~/.config as on Linux, Homebrew's etc; the
 * Preferences directories read only; APPLICATION laid out as on Windows. Runs on any OS: only registration is checked.
 */
class MacOsSearchPathsTest
{
    private static final String HOME = System.getProperty("user.home");

    private static FileConfigStorage storage(Map<String, ConfigFormatInterface> formats)
        {
        FileConfigStorage storage = new FileConfigStorage();
        storage.init(ConfigToolContexts.builder().settings(FactorySettings.of(Map.of())).logger(ConfigLoggers.none()).formats(formats).build());
        return storage;
        }

    private static List<Path> locations(SearchLocationList list, ConfigScope scope)
        {
        List<Path> paths = new ArrayList<>();
        for (ConfigStorageLocation loc : list.getEntries())
            {
            if (loc.getScope() == scope)
                { paths.add((Path) loc.getHandle()); }
            }
        return paths;
        }

    @Test
    void userLocationsInOrder()
        {
        FileConfigStorage storage = storage(new HashMap<>());
        SearchLocationList list = new SearchLocationList();
        new MacOsSearchPaths().initSearchPaths(list, "ACME", "roadrunner", "db", storage);
        List<Path> user = locations(list, ConfigScope.USER);

        Path preferences = Paths.get(HOME, "Library", "Preferences", "ACME", "roadrunner", "db");
        Path appSupport = Paths.get(HOME, "Library", "Application Support", "ACME", "roadrunner", "db");
        Path dotDir = Paths.get(HOME, ".roadrunner", "db");
        assertEquals(4, user.size(), user.toString());
        assertEquals(preferences, user.get(0), "Preferences lowest: "+user);
        assertTrue(user.get(1).endsWith(Paths.get("ACME", "roadrunner", "db")), "XDG / ~/.config second: "+user);
        if (System.getenv("XDG_CONFIG_HOME") == null || System.getenv("XDG_CONFIG_HOME").isEmpty())
            { assertEquals(Paths.get(HOME, ".config", "ACME", "roadrunner", "db"), user.get(1), "~/.config without XDG_CONFIG_HOME"); }
        assertEquals(appSupport, user.get(2), user.toString());
        assertEquals(dotDir, user.get(3), "dot directory highest, as on Linux: "+user);
        }

    @Test
    void hostLocationsInOrder()
        {
        FileConfigStorage storage = storage(new HashMap<>());
        SearchLocationList list = new SearchLocationList();
        new MacOsSearchPaths().initSearchPaths(list, "ACME", "roadrunner", "db", storage);
        assertEquals(Arrays.asList(
                        Paths.get("/Library/Preferences/ACME/roadrunner/db"),
                        Paths.get("/Library/Application Support/ACME/roadrunner/db"),
                        Paths.get("/usr/local/etc/roadrunner/db"),
                        Paths.get("/opt/homebrew/etc/roadrunner/db")),
                locations(list, ConfigScope.HOST));
        }

    @Test
    void preferencesDirectoriesAreReadOnly()
        {
        FileConfigStorage storage = storage(new HashMap<>());
        SearchLocationList list = new SearchLocationList();
        new MacOsSearchPaths().initSearchPaths(list, "ACME", "roadrunner", null, storage);
        for (ConfigStorageLocation loc : list.getEntries())
            {
            Path path = (Path) loc.getHandle();
            boolean preferences = path.toString().contains("Preferences");
            assertEquals(!preferences, loc.isWriteable(), "read-only exactly the Preferences directories: "+path);
            }
        }

    @Test
    void applicationLocationsAsOnWindows()
        {
        FileConfigStorage storage = storage(new HashMap<>());
        SearchLocationList list = new SearchLocationList();
        new MacOsSearchPaths().initSearchPaths(list, "ACME", "roadrunner", "db", storage);
        List<Path> app = locations(list, ConfigScope.APPLICATION);
        assertEquals(2, app.size(), "test classes are not inside an .app bundle: "+app);
        assertTrue(app.get(0).endsWith(Paths.get(".config", "roadrunner", "db")), app.toString());
        assertTrue(app.get(1).endsWith(Paths.get("roadrunner", "db")) && !app.get(1).toString().contains(".config"), app.toString());
        }

    @Test
    void appBundleIsRecognised()
        {
        assertTrue(MacOsSearchPaths.isInsideAppBundle(Paths.get("/Applications/RoadRunner.app/Contents/app")));
        assertTrue(MacOsSearchPaths.isInsideAppBundle(Paths.get("/Applications/RoadRunner.app/Contents/Java/lib")));
        assertFalse(MacOsSearchPaths.isInsideAppBundle(Paths.get("/opt/roadrunner/lib")));
        assertFalse(MacOsSearchPaths.isInsideAppBundle(Paths.get("/Users/me/my.app.backup/Contents/x")), "not an .app directory");
        assertFalse(MacOsSearchPaths.isInsideAppBundle(Paths.get("/Users/me/RoadRunner.app")), "the bundle's own directory, not inside Contents");
        }

    /** a read-only search location never gets a new file, even where a format could create one */
    @Test
    void noLayerIsCreatedInReadOnlyLocation(@TempDir Path tempDir)
        {
        ConfigLayerInterface created = Mockito.mock(ConfigLayerInterface.class);
        ConfigFileFormatInterface format = new ConfigFileFormatInterface()
            {
            @Override public List<String> getFilenameExtensions() { return Collections.singletonList(".properties"); }
            @Override public ConfigLayerInterface readStream(InputStream inputStream, ConfigStorageLocation location) { return null; }
            @Override public ConfigLayerInterface createFile(Path fileWithFullPath, ConfigStorageLocation location) { return created; }
            @Override public void writeFile(ConfigLayerInterface layer) { }
            @Override public String getFormatID() { return "PROPERTIES"; }
            @Override public boolean testComponent(FactorySettings settings, ConfigLoggingInterface logger) { return true; }
            };
        Map<String, ConfigFormatInterface> formats = new HashMap<>();
        formats.put("PROPERTIES", format);
        FileConfigStorage storage = storage(formats);
        LayeredConfigurationInterface layered = Mockito.mock(LayeredConfigurationInterface.class);
        Mockito.when(layered.getLayers()).thenReturn(Collections.emptyList());

        Path readOnly = tempDir.resolve("ro");
        Path normal = tempDir.resolve("rw");
        assertTrue(readOnly.toFile().mkdirs() && normal.toFile().mkdirs());
        SearchLocationList list = new SearchLocationList();
        storage.addReadOnlyPathToSearchList(list, readOnly.toString(), ConfigScope.USER);
        storage.addPathToSearchList(list, normal.toString(), ConfigScope.USER);
        ConfigStorageLocation readOnlyLocation = list.getEntries().get(0);
        ConfigStorageLocation normalLocation = list.getEntries().get(1);

        assertNull(storage.createConfigurationLayer("svc", readOnlyLocation, null, layered), "read-only: nothing created");
        assertSame(created, storage.createConfigurationLayer("svc", normalLocation, null, layered), "control: a normal location creates");
        }
}
//___EOF___
