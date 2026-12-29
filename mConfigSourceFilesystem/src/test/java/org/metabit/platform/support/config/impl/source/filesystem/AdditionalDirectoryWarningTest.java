package org.metabit.platform.support.config.impl.source.filesystem;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.source.filesystem.FilesystemFeatures;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@code FILES_ADDITIONAL_*_DIRECTORIES} entries that are relative or contain {@code ..} are used, with a WARNING
 * (since 0.9.2, MLIB-210; author: developers' settings are not blocked). That is safe only because these settings come
 * from code or the bundled component file, never from outside data: they must not become runtime settings without the
 * path checks of {@code addPathToSearchList()}.
 */
class AdditionalDirectoryWarningTest
{
    private static final String MARKER = "mconfig-additional-dir-warning-test";

    @Test
    void theWarningText()
        {
        String setting = FilesystemFeatures.ADDITIONAL_USER_DIRECTORIES.name();
        assertNull(FileConfigStorage.doubtfulDirectoryEntry(setting, "/etc/demo", Paths.get("/etc/demo").toAbsolutePath(), "/srv"));
        String relative = FileConfigStorage.doubtfulDirectoryEntry(setting, "conf", Paths.get("conf"), "/srv/app");
        assertTrue(relative.contains("relative path") && relative.contains("/srv/app") && relative.contains(setting), relative);
        assertFalse(relative.contains(".."), relative);
        String dots = FileConfigStorage.doubtfulDirectoryEntry(setting, "HOST:/etc/demo/../other", Paths.get("/etc/demo/../other").toAbsolutePath(), "/srv");
        assertTrue(dots.contains("\"..\"") && !dots.contains("relative path"), dots);
        String both = FileConfigStorage.doubtfulDirectoryEntry(setting, "../conf", Paths.get("../conf"), null);
        assertTrue(both.contains("relative path") && both.contains("leaves the directory"), both);
        assertNull(FileConfigStorage.doubtfulDirectoryEntry(setting, "/etc/..demo", Paths.get("/etc/..demo").toAbsolutePath(), null),
                "a name starting with two dots is no parent step");
        }

    @Test
    void doubtfulEntriesAreUsedWithAWarning()
        {
        String relative = "relative-" + MARKER;
        String dots = Paths.get("/nonexistent/x/../" + MARKER + "-dots").toAbsolutePath().toString();
        String fine = Paths.get("/nonexistent/" + MARKER + "-fine").toAbsolutePath().toString();
        PrintStream oldErr = System.err;
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        List<ConfigLocation> searchList;
        try
            {
            System.setErr(new PrintStream(log, true, StandardCharsets.UTF_8.name()));
            try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "ADDITIONAL_DIR_WARNING_TEST")
                    .setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "stderr")
                    .setFeature(FilesystemFeatures.ADDITIONAL_USER_DIRECTORIES, List.of(relative, dots, fine))
                    .build())
                { searchList = factory.getSearchList(); }
            }
        catch (java.io.UnsupportedEncodingException e)
            { throw new IllegalStateException(e); }
        finally
            { System.setErr(oldErr); }

        String text = new String(log.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(text.contains("\"" + relative + "\" is used, but it is a relative path"), text);
        assertTrue(text.contains(MARKER + "-dots\" is used, but it contains \"..\""), text);
        assertFalse(text.contains(MARKER + "-fine\" is used"), text);
        assertTrue(searchList.stream().anyMatch(l->l.toLocationString().contains(relative)), "not refused: " + searchList);
        assertTrue(searchList.stream().anyMatch(l->l.toLocationString().contains(MARKER + "-dots")), "not refused: " + searchList);
        }

    @Test
    void theyAreNoRuntimeSettings()
        {
        Map<String, ?> runtime = new FilesystemModule().describe().getRuntimeSettings();
        for (String name : List.of("FILES_ADDITIONAL_USER_DIRECTORIES", "FILES_ADDITIONAL_RUNTIME_DIRECTORIES",
                                   "ADDITIONAL_USER_DIRECTORIES", "ADDITIONAL_RUNTIME_DIRECTORIES"))
            { assertFalse(runtime.containsKey(name), name + " must not be a runtime setting without the path checks"); }

        // end to end: even with runtime settings delegated, the environment cannot add a directory
        String fromOutside = Paths.get("/nonexistent/" + MARKER + "-runtime").toAbsolutePath().toString();
        System.setProperty("mconfig.runtime.files.additional.user.directories", fromOutside);
        System.setProperty("MCONFIG_RUNTIME_ADDITIONAL_RUNTIME_DIRECTORIES", fromOutside);
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "ADDITIONAL_DIR_WARNING_TEST")
                .setFeature(ConfigFeature.ALLOW_MCONFIG_RUNTIME_SETTINGS, true)
                .build())
            {
            List<ConfigLocation> searchList = factory.getSearchList();
            assertTrue(searchList.stream().noneMatch(l->l.toLocationString().contains(MARKER + "-runtime")), searchList.toString());
            }
        finally
            {
            System.clearProperty("mconfig.runtime.files.additional.user.directories");
            System.clearProperty("MCONFIG_RUNTIME_ADDITIONAL_RUNTIME_DIRECTORIES");
            }
        }
}
//___EOF___
