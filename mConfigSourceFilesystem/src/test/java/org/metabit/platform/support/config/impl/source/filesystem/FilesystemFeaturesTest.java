package org.metabit.platform.support.config.impl.source.filesystem;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.ConfigFactoryDiagnostics;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureInterface;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.source.filesystem.FilesystemFeatures;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * the filesystem settings, module settings since 0.9.2 ({@link FilesystemFeatures}; core settings before): declared by
 * the module's descriptor, with their rules (code only, lower only) for every channel, and the old names as deprecated
 * aliases in the component file, in code by name, and as runtime settings.
 */
class FilesystemFeaturesTest
{
    private static final int DEFAULT_MAX = 16*1024*1024;

    @Test
    void namesDefaultsAndRules()
        {
        for (ConfigFeatureInterface f : FilesystemFeatures.ALL)
            { assertTrue(f.name().startsWith(FilesystemFeatures.PREFIX), f.name()); }
        assertEquals(DEFAULT_MAX, FilesystemFeatures.MAX_SIZE.getDefaultValue());
        assertEquals(ConfigFeature.SettingOverride.USE_MINIMUM, FilesystemFeatures.MAX_SIZE.getSettingOverride());
        assertEquals(ConfigFeature.SettingLevel.CODE_ONLY, FilesystemFeatures.NO_DEFAULT_DIRECTORIES.getSettingLevel());
        assertEquals(Boolean.FALSE, FilesystemFeatures.NO_DEFAULT_DIRECTORIES.getDefaultValue());
        assertEquals("OPT", FilesystemFeatures.HOST_CREATE_LOCATION.getDefaultValue());
        assertEquals(Boolean.TRUE, FilesystemFeatures.SYSTEMD_CONFIGURATION_DIRECTORY.getDefaultValue());
        assertNull(FilesystemFeatures.APPLICATION_DIRECTORY.getDefaultValue(), "unset: the launch folder is detected");
        assertEquals(ConfigFeature.SettingLevel.COMPONENT, FilesystemFeatures.APPLICATION_DIRECTORY.getSettingLevel());
        for (String old : Arrays.asList("ADDITIONAL_RUNTIME_DIRECTORIES", "ADDITIONAL_USER_DIRECTORIES", "NO_DEFAULT_DIRECTORIES",
                "FILE_MAX_SIZE", "FILE_HOST_CREATE_LOCATION", "FILE_SYSTEMD_CONFIGURATION_DIRECTORY"))
            { assertThrows(IllegalArgumentException.class, ()->ConfigFeature.valueOf(old), old+" is no core setting any more"); }
        }

    @Test
    void theModuleIsAcceptedAndItsDefaultsApply()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "filesDefaultsApp").setTestMode(true).build())
            {
            assertTrue(ConfigFactoryDiagnostics.of(factory).getDecisions().stream()
                    .anyMatch(d->"source-filesystem".equals(d.getModuleID()) && (d.getKind() == null) && d.isAccepted()),
                    "the module's descriptor passes the module rules: "+ConfigFactoryDiagnostics.of(factory).getDecisions());
            FactorySettings s = ConfigFactoryDiagnostics.settingsOf(factory);
            assertEquals(DEFAULT_MAX, s.getInteger(FilesystemFeatures.MAX_SIZE));
            assertFalse(s.getBoolean(FilesystemFeatures.NO_DEFAULT_DIRECTORIES));
            assertSame(FilesystemFeatures.MAX_SIZE, s.lookupFeature("FILE_MAX_SIZE"), "the old name resolves to the module's setting");
            }
        }

    @Test
    void componentFileWithTheOldNames(@TempDir Path tmp) throws Exception
        {
        Path log = tmp.resolve("log.txt");
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "filesOldNamesApp").setTestMode(true)
                .setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+log).build())
            {
            FactorySettings s = ConfigFactoryDiagnostics.settingsOf(factory);
            assertEquals(1024, s.getInteger(FilesystemFeatures.MAX_SIZE), "lowering is allowed, under the old name too");
            assertEquals("ETC", s.getString(FilesystemFeatures.HOST_CREATE_LOCATION));
            assertEquals(Collections.singletonList("USER:/tmp/mconfig-files-old-names"), s.getStrings(FilesystemFeatures.ADDITIONAL_USER_DIRECTORIES));
            assertFalse(s.getBoolean(FilesystemFeatures.NO_DEFAULT_DIRECTORIES), "code only, under the old name too");
            }
        String text = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        assertTrue(text.contains("FILE_MAX_SIZE in ") && text.contains("is a deprecated name; use FILES_MAX_SIZE instead."), text);
        assertTrue(text.contains("is a deprecated name; use FILES_ADDITIONAL_USER_DIRECTORIES instead."), text);
        assertTrue(text.contains("ignoring NO_DEFAULT_DIRECTORIES from"), text);
        }

    @Test
    void componentFileWithTheNewNames(@TempDir Path tmp) throws Exception
        {
        Path log = tmp.resolve("log.txt");
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "filesNewNamesApp").setTestMode(true)
                .setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+log).build())
            {
            FactorySettings s = ConfigFactoryDiagnostics.settingsOf(factory);
            assertEquals(DEFAULT_MAX, s.getInteger(FilesystemFeatures.MAX_SIZE), "the component file may not raise the limit");
            assertEquals("ETC", s.getString(FilesystemFeatures.HOST_CREATE_LOCATION));
            assertEquals(Collections.singletonList("/tmp/mconfig-files-new-names"), s.getStrings(FilesystemFeatures.ADDITIONAL_RUNTIME_DIRECTORIES));
            assertFalse(s.getBoolean(FilesystemFeatures.NO_DEFAULT_DIRECTORIES), "code only");
            }
        String text = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        assertTrue(text.contains("ignoring FILES_MAX_SIZE = 999999999"), text);
        assertTrue(text.contains("ignoring FILES_NO_DEFAULT_DIRECTORIES from"), text);
        assertFalse(text.contains("deprecated name"), text);
        }

    @Test
    void codeMaySetByTheOldName()
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "filesDefaultsApp").setTestMode(true)
                .setFeature("FILE_MAX_SIZE", 2048)
                .setFeature("NO_DEFAULT_DIRECTORIES", true)
                .build())
            {
            FactorySettings s = ConfigFactoryDiagnostics.settingsOf(factory);
            assertEquals(2048, s.getInteger(FilesystemFeatures.MAX_SIZE));
            assertTrue(s.getBoolean(FilesystemFeatures.NO_DEFAULT_DIRECTORIES), "code may set the code-only setting, by either name");
            }
        }

    @Test
    void runtimeSettingsUnderBothNames(@TempDir Path tmp) throws Exception
        {
        List<String> properties = Arrays.asList("mconfig.runtime.file.max.size", "mconfig.runtime.files.max.size", "mconfig.runtime.files.no.default.directories");
        try
            {
            System.setProperty("mconfig.runtime.file.max.size", "4096");
            assertEquals(4096, maxSizeWithRuntimeSettings(tmp.resolve("old.txt")), "the old runtime setting still lowers the limit");
            assertTrue(read(tmp.resolve("old.txt")).contains("feature name FILE_MAX_SIZE is deprecated; use FILES_MAX_SIZE instead."), read(tmp.resolve("old.txt")));
            System.clearProperty("mconfig.runtime.file.max.size");

            System.setProperty("mconfig.runtime.files.max.size", "999999999");
            assertEquals(DEFAULT_MAX, maxSizeWithRuntimeSettings(tmp.resolve("raise.txt")), "a runtime setting may not raise it");
            assertTrue(read(tmp.resolve("raise.txt")).contains("MCONFIG_RUNTIME_FILES_MAX_SIZE=999999999 ignored: it may only lower FILES_MAX_SIZE"),
                    read(tmp.resolve("raise.txt")));
            System.setProperty("mconfig.runtime.files.max.size", "8192");
            assertEquals(8192, maxSizeWithRuntimeSettings(tmp.resolve("new.txt")));

            System.setProperty("mconfig.runtime.files.no.default.directories", "true");
            maxSizeWithRuntimeSettings(tmp.resolve("noDefault.txt"));
            assertTrue(read(tmp.resolve("noDefault.txt")).contains("MCONFIG_RUNTIME_FILES_NO_DEFAULT_DIRECTORIES ignored: no core setting and no installed module offers it"),
                    "only FILES_MAX_SIZE is offered as a runtime setting: "+read(tmp.resolve("noDefault.txt")));
            }
        finally
            {
            for (String p : properties)
                { System.clearProperty(p); }
            }
        }

    private static int maxSizeWithRuntimeSettings(Path log)
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "filesRuntimeApp").setTestMode(true)
                .setFeature(ConfigFeature.ALLOW_MCONFIG_RUNTIME_SETTINGS, true)
                .setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+log)
                .build())
            {
            return ConfigFactoryDiagnostics.settingsOf(factory).getInteger(FilesystemFeatures.MAX_SIZE);
            }
        }

    private static String read(Path log) throws Exception
        {
        return new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        }
}
//___EOF___
