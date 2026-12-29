package org.metabit.platform.support.config.impl.source.filesystem;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.ConfigFeatureInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.source.filesystem.FilesystemFeatures;
import org.metabit.platform.support.config.spi.ConfigToolContexts;
import org.metabit.platform.support.config.facts.OperatingSystem;
import org.mockito.Mockito;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * the APPLICATION scope in the search list (since 0.9.2): FILES_APPLICATION_DIRECTORY on every OS; otherwise the
 * launch folder on Windows and macOS (not inside an .app bundle); the one-time WARNING for configuration at the
 * Windows folder of 0.9.1.
 */
class ApplicationDirectorySearchPathsTest
{
    @TempDir
    Path tmp;

    private ConfigLoggingInterface logger = Mockito.mock(ConfigLoggingInterface.class);

    private FileConfigStorage storage(Map<ConfigFeatureInterface, Object> values, ApplicationDirectoryTest.FakeEnvironment env)
        {
        FileConfigStorage storage = new FileConfigStorage();
        storage.init(ConfigToolContexts.builder().settings(FactorySettings.of(values)).logger(logger).formats(new HashMap<>()).build());
        storage.launchEnvironment = env;
        // init() already built its own search list (without an OS in these settings); count only what follows
        clearInvocations(logger);
        return storage;
        }

    private static List<Path> application(FileConfigStorage storage, OperatingSystem os)
        {
        SearchLocationList list = new SearchLocationList();
        storage.initFileSearchLocations(list, os, "ACME", "roadrunner", "db");
        List<Path> paths = new ArrayList<>();
        for (ConfigStorageLocation loc : list.getEntries())
            {
            if (loc.getScope() == ConfigScope.APPLICATION)
                { paths.add((Path) loc.getHandle()); }
            }
        return paths;
        }

    private static List<Path> expected(Path dir)
        { return List.of(dir.resolve(".config").resolve("roadrunner").resolve("db"), dir.resolve("roadrunner").resolve("db")); }

    private static ApplicationDirectoryTest.FakeEnvironment launchedFrom(String jar)
        { return new ApplicationDirectoryTest.FakeEnvironment().with("java.class.path", jar); }

    @Test
    void windowsUsesTheLaunchFolder()
        {
        FileConfigStorage storage = storage(Map.of(), launchedFrom("/opt/rr/lib/rr.jar"));
        assertEquals(expected(Paths.get("/opt/rr")), application(storage, OperatingSystem.WINDOWS));
        }

    @Test
    void noLaunchFolderMeansNoApplicationEntry()
        {
        ApplicationDirectoryTest.FakeEnvironment env = launchedFrom("/opt/rr/lib/rr.jar");
        env.systemLoader = false;
        assertEquals(List.of(), application(storage(Map.of(), env), OperatingSystem.WINDOWS), "never the library's folder");
        }

    @Test
    void linuxHasNoLaunchFolderEntry()
        {
        assertEquals(List.of(), application(storage(Map.of(), launchedFrom("/opt/rr/rr.jar")), OperatingSystem.LINUX));
        }

    @Test
    void macOsSkipsAnAppBundle()
        {
        ApplicationDirectoryTest.FakeEnvironment env = new ApplicationDirectoryTest.FakeEnvironment()
                .with("jpackage.app-path", "/Applications/RoadRunner.app/Contents/MacOS/RoadRunner");
        assertEquals(List.of(), application(storage(Map.of(), env), OperatingSystem.MACOS), "inside the bundle: shipped defaults");
        assertEquals(expected(Paths.get("/Users/me/tools/rr")),
                application(storage(Map.of(), launchedFrom("/Users/me/tools/rr/rr.jar")), OperatingSystem.MACOS));
        }

    @Test
    void settingAppliesOnEveryOsAndReplacesTheLaunchFolder()
        {
        Map<ConfigFeatureInterface, Object> values = Map.of(FilesystemFeatures.APPLICATION_DIRECTORY, "/srv/rr-instance-2");
        for (OperatingSystem os : new OperatingSystem[]{OperatingSystem.LINUX, OperatingSystem.WINDOWS, OperatingSystem.MACOS, OperatingSystem.FREEBSD})
            {
            assertEquals(expected(Paths.get("/srv/rr-instance-2")), application(storage(values, launchedFrom("/opt/rr/rr.jar")), os), os.name());
            verify(logger, never()).warn(anyString()); // per OS: storage() clears the invocations
            }
        }

    @Test
    void relativeSettingIsIgnoredWithAWarning()
        {
        Map<ConfigFeatureInterface, Object> values = Map.of(FilesystemFeatures.APPLICATION_DIRECTORY, "rr/conf");
        assertEquals(List.of(), application(storage(values, launchedFrom("/opt/rr/rr.jar")), OperatingSystem.LINUX));
        verify(logger, times(1)).warn(contains("not an absolute path"));
        // on Windows the detection takes over
        assertEquals(expected(Paths.get("/opt/rr")), application(storage(values, launchedFrom("/opt/rr/rr.jar")), OperatingSystem.WINDOWS));
        }

    @Test
    void dotDotSettingIsIgnoredWithAWarning()
        {
        Map<ConfigFeatureInterface, Object> values = Map.of(FilesystemFeatures.APPLICATION_DIRECTORY, "/srv/rr/../../etc");
        assertEquals(List.of(), application(storage(values, launchedFrom("/opt/rr/rr.jar")), OperatingSystem.LINUX));
        verify(logger, times(1)).warn(contains("'..'"));
        }

    @Test
    void settingIsNotUsedWithoutDefaultDirectories()
        {
        Map<ConfigFeatureInterface, Object> values = new HashMap<>();
        values.put(FilesystemFeatures.APPLICATION_DIRECTORY, "/srv/rr");
        values.put(FilesystemFeatures.NO_DEFAULT_DIRECTORIES, Boolean.TRUE);
        values.put(org.metabit.platform.support.config.ConfigFeature.COMPANY_NAME, "ACME");
        values.put(org.metabit.platform.support.config.ConfigFeature.APPLICATION_NAME, "roadrunner");
        FileConfigStorage storage = storage(values, launchedFrom("/opt/rr/rr.jar"));
        assertTrue(storage.getDefaultLocations().stream().noneMatch(l->l.getScope() == ConfigScope.APPLICATION), storage.getDefaultLocations().toString());

        values.remove(FilesystemFeatures.NO_DEFAULT_DIRECTORIES);
        FileConfigStorage normal = storage(values, launchedFrom("/opt/rr/rr.jar"));
        assertTrue(normal.getDefaultLocations().stream().anyMatch(l->l.getScope() == ConfigScope.APPLICATION
                && Paths.get("/srv/rr", ".config", "roadrunner").equals(l.getHandle())), normal.getDefaultLocations().toString());
        }

    @Test
    void formerWindowsFolderWarnsOnce() throws Exception
        {
        Path former = tmp.resolve("rr").resolve("lib");
        Files.createDirectories(former.resolve(".config").resolve("roadrunner").resolve("db"));
        Files.createDirectories(former.resolve("roadrunner").resolve("db"));
        ApplicationDirectoryTest.FakeEnvironment env = launchedFrom(former.resolve("rr.jar").toString());
        env.library = former.resolve("mconfigsourcefilesystem-0.9.2.jar").toUri();
        application(storage(Map.of(), env), OperatingSystem.WINDOWS);
        verify(logger, times(1)).warn(contains("is no longer read"));
        verify(logger, times(1)).warn(contains(LogSafeText.of(tmp.resolve("rr"))));
        }

    @Test
    void formerFolderEqualToTheNewOneOrOnMacOsDoesNotWarn() throws Exception
        {
        Path dir = tmp.resolve("rr");
        Files.createDirectories(dir.resolve(".config").resolve("roadrunner").resolve("db"));
        ApplicationDirectoryTest.FakeEnvironment env = launchedFrom(dir.resolve("rr.jar").toString());
        env.library = dir.resolve("rr.jar").toUri(); // a single ("fat") JAR: the same folder as before
        application(storage(Map.of(), env), OperatingSystem.WINDOWS);
        verify(logger, never()).warn(contains("is no longer read")); // before storage() clears the invocations
        Path former = tmp.resolve("other").resolve("lib");
        Files.createDirectories(former.resolve(".config").resolve("roadrunner").resolve("db"));
        ApplicationDirectoryTest.FakeEnvironment mac = launchedFrom(dir.resolve("rr.jar").toString());
        mac.library = former.resolve("x.jar").toUri();
        application(storage(Map.of(), mac), OperatingSystem.MACOS); // macOS had no APPLICATION folder before 0.9.2
        verify(logger, never()).warn(contains("is no longer read"));
        }

    @Test
    void formerFolderWithoutConfigurationDoesNotWarn()
        {
        ApplicationDirectoryTest.FakeEnvironment env = launchedFrom("/opt/rr/rr.jar");
        env.library = tmp.resolve("lib").resolve("x.jar").toUri();
        application(storage(Map.of(), env), OperatingSystem.WINDOWS);
        verify(logger, never()).warn(contains("is no longer read"));
        }

    /** the path as the WARNING shows it */
    private static final class LogSafeText
        {
        static String of(Path p) { return org.metabit.platform.support.config.spi.LogSafe.text(p.toString()); }
        }
}
//___EOF___
