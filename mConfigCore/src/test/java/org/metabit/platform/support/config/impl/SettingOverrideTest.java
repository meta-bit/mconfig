package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;

import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-181: {@link ConfigFeature.SettingOverride}. A value from outside code (runtime settings, component file) may
 * move a feature only the way its override allows, compared with the code value or the default.
 */
class SettingOverrideTest
{
    private static final int DEFAULT_MAX = 16*1024*1024;

    private static final ConfigFeatureInterface LOOSENS = new ConfigFeatureBase("OVRTEST_LOOSENS", ConfigFeature.ValueType.BOOLEAN, false)
            .withSettingOverride(ConfigFeature.SettingOverride.USE_MINIMUM);
    private static final ConfigFeatureInterface TIGHTENS = new ConfigFeatureBase("OVRTEST_TIGHTENS", ConfigFeature.ValueType.BOOLEAN, false)
            .withSettingOverride(ConfigFeature.SettingOverride.USE_MAXIMUM);

    // ---- the rule itself --------------------------------------------------------------------------------------

    @Test
    void fileMaxSizeIsUseMinimumWithA16MiBDefault()
        {
        assertEquals(ConfigFeature.SettingOverride.USE_MINIMUM, ConfigFeature.FILE_MAX_SIZE.getSettingOverride());
        assertEquals(DEFAULT_MAX, new ConfigFactorySettings().getInteger(ConfigFeature.FILE_MAX_SIZE));
        assertEquals(ConfigFeature.SettingOverride.REPLACE, ConfigFeature.EVENTS_MAX_FACTORY.getSettingOverride(), "other features unchanged");
        }

    @Test
    void useMinimumTakesLowerAndEqualValuesOnly()
        {
        ConfigFactorySettings s = new ConfigFactorySettings();
        assertFalse(SelfConfigurator.violatesOverride(s, ConfigFeature.FILE_MAX_SIZE, "1024"));
        assertFalse(SelfConfigurator.violatesOverride(s, ConfigFeature.FILE_MAX_SIZE, String.valueOf(DEFAULT_MAX)));
        assertTrue(SelfConfigurator.violatesOverride(s, ConfigFeature.FILE_MAX_SIZE, String.valueOf(DEFAULT_MAX+1)));
        assertTrue(SelfConfigurator.violatesOverride(s, ConfigFeature.FILE_MAX_SIZE, " 99999999999 "), "beyond int range, still a raise");
        assertFalse(SelfConfigurator.violatesOverride(s, ConfigFeature.FILE_MAX_SIZE, "many"), "not a number: left to applying it, which reports it");
        }

    @Test
    void comparedWithTheValueSetInCode()
        {
        ConfigFactorySettings s = new ConfigFactorySettings();
        s.setInteger(ConfigFeature.FILE_MAX_SIZE, 64*1024*1024); // code raised it
        assertFalse(SelfConfigurator.violatesOverride(s, ConfigFeature.FILE_MAX_SIZE, String.valueOf(32*1024*1024)), "above the default, below code");
        assertTrue(SelfConfigurator.violatesOverride(s, ConfigFeature.FILE_MAX_SIZE, String.valueOf(64*1024*1024+1)));
        }

    @Test
    void booleansCompareFalseBelowTrue()
        {
        ConfigFactorySettings s = new ConfigFactorySettings();
        assertTrue(SelfConfigurator.violatesOverride(s, LOOSENS, "true"), "outside code may not switch a loosening flag on");
        assertFalse(SelfConfigurator.violatesOverride(s, LOOSENS, "false"));
        assertFalse(SelfConfigurator.violatesOverride(s, TIGHTENS, "yes"), "outside code may switch a tightening flag on");
        s.setBoolean(TIGHTENS, true); // code switched it on
        assertTrue(SelfConfigurator.violatesOverride(s, TIGHTENS, "off"), "but not off again");
        s.setBoolean(LOOSENS, true); // code switched it on
        assertFalse(SelfConfigurator.violatesOverride(s, LOOSENS, "false"), "an operator may switch it off");
        }

    @Test
    void replaceNeverConstrains()
        {
        ConfigFactorySettings s = new ConfigFactorySettings();
        assertFalse(SelfConfigurator.violatesOverride(s, ConfigFeature.EVENTS_MAX_FACTORY, "1000000"));
        }

    @Test
    void minimumAndMaximumNeedANumberOrBoolean()
        {
        ConfigFeatureBase text = new ConfigFeatureBase("OVRTEST_TEXT", ConfigFeature.ValueType.STRING, "x");
        assertThrows(IllegalArgumentException.class, ()->text.withSettingOverride(ConfigFeature.SettingOverride.USE_MINIMUM));
        assertEquals(ConfigFeature.SettingOverride.REPLACE, text.withSettingOverride(ConfigFeature.SettingOverride.REPLACE).getSettingOverride());
        assertEquals(ConfigFeature.SettingOverride.REPLACE, text.getSettingOverride());
        }

    @Test
    void twoDefinitionsWithDifferentOverridesDiffer()
        {
        ConfigFeatureBase plain = new ConfigFeatureBase("OVRTEST_LOOSENS", ConfigFeature.ValueType.BOOLEAN, false);
        assertNotNull(ModuleCatalogue.differenceBetween(plain, LOOSENS));
        assertNull(ModuleCatalogue.differenceBetween(LOOSENS, plain.withSettingOverride(ConfigFeature.SettingOverride.USE_MINIMUM)));
        }

    // ---- runtime settings ---------------------------------------------------------------------------------------

    @Test
    void runtimeSettingMayLowerButNotRaise()
        {
        ConfigFactorySettings s = runtimeDelegated();
        List<String> overridden = new ArrayList<>();
        RuntimeConfigurator.applyRuntimeSettingsFromEnvVars(s, Collections.singletonMap("MCONFIG_RUNTIME_FILE_MAX_SIZE", "4096"),
                Collections.<String, ConfigFeatureInterface>emptyMap(), new ArrayList<>(), overridden);
        assertEquals(4096, s.getInteger(ConfigFeature.FILE_MAX_SIZE));
        assertTrue(overridden.isEmpty());

        s = runtimeDelegated();
        RuntimeConfigurator.applyRuntimeSettingsFromEnvVars(s, Collections.singletonMap("MCONFIG_RUNTIME_FILE_MAX_SIZE", "1000000000"),
                Collections.<String, ConfigFeatureInterface>emptyMap(), new ArrayList<>(), overridden);
        assertEquals(DEFAULT_MAX, s.getInteger(ConfigFeature.FILE_MAX_SIZE));
        assertEquals(1, overridden.size());
        assertTrue(overridden.get(0).contains("may only lower FILE_MAX_SIZE"), overridden.get(0));
        }

    @Test
    void moduleRuntimeSettingFollowsItsOverride()
        {
        ConfigFactorySettings s = runtimeDelegated();
        List<String> overridden = new ArrayList<>();
        RuntimeConfigurator.applyRuntimeSettingsFromEnvVars(s, Collections.singletonMap("MCONFIG_RUNTIME_OVRTEST_LOOSENS", "true"),
                Collections.singletonMap("OVRTEST_LOOSENS", LOOSENS), new ArrayList<>(), overridden);
        assertFalse(s.getBoolean(LOOSENS));
        assertEquals(1, overridden.size());
        assertTrue(overridden.get(0).contains("may only lower OVRTEST_LOOSENS"), overridden.get(0));
        }

    // ---- end to end: component file and runtime setting through build() -----------------------------------------

    @Test
    void componentFileMayLowerTheLimit(@TempDir Path tmp) throws Exception
        {
        assertEquals(1024, buildWithComponentFile(tmp, "FILE_MAX_SIZE=1024\n", null, tmp.resolve("log.txt")));
        }

    @Test
    void componentFileMayNotRaiseTheLimit(@TempDir Path tmp) throws Exception
        {
        Path log = tmp.resolve("log.txt");
        assertEquals(DEFAULT_MAX, buildWithComponentFile(tmp, "FILE_MAX_SIZE=999999999\n", null, log));
        String text = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        assertTrue(text.contains("ignoring FILE_MAX_SIZE = 999999999"), text);
        assertTrue(text.contains("only code may raise it"), text);
        }

    @Test
    void codeMayRaiseTheLimitAndTheComponentFileMayLowerBelowIt(@TempDir Path tmp) throws Exception
        {
        assertEquals(64*1024*1024, buildWithComponentFile(tmp, "", 64*1024*1024, tmp.resolve("log.txt")));
        assertEquals(32*1024*1024, buildWithComponentFile(tmp, "FILE_MAX_SIZE=33554432\n", 64*1024*1024, tmp.resolve("log2.txt")),
                "the minimum over all levels: the file lowers below the code value");
        }

    @Test
    void componentFileMayNotRaiseAboveTheCodeValue(@TempDir Path tmp) throws Exception
        {
        assertEquals(64*1024*1024, buildWithComponentFile(tmp, "FILE_MAX_SIZE=99999999999\n", 64*1024*1024, tmp.resolve("log.txt")));
        }

    @Test
    void runtimeSettingThatRaisesIsReportedAtBuild(@TempDir Path tmp) throws Exception
        {
        Path log = tmp.resolve("log.txt");
        String saved = System.getProperty("mconfig.runtime.file.max.size");
        System.setProperty("mconfig.runtime.file.max.size", "999999999");
        try
            {
            DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "overrideRuntimeApp");
            b.setTestMode(true);
            b.setFeature(ConfigFeature.ALLOW_MCONFIG_RUNTIME_SETTINGS, true);
            b.setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+log);
            try (ConfigFactory factory = b.build())
                {
                assertEquals(DEFAULT_MAX, settingsOf(factory).getInteger(ConfigFeature.FILE_MAX_SIZE));
                }
            String text = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
            assertTrue(text.contains("runtime setting MCONFIG_RUNTIME_FILE_MAX_SIZE=999999999 ignored: it may only lower FILE_MAX_SIZE"), text);
            }
        finally
            {
            if (saved == null) System.clearProperty("mconfig.runtime.file.max.size"); else System.setProperty("mconfig.runtime.file.max.size", saved);
            }
        }

    // ---- helpers --------------------------------------------------------------------------------------------------

    private static ConfigFactorySettings runtimeDelegated()
        {
        ConfigFactorySettings s = new ConfigFactorySettings();
        s.setBoolean(ConfigFeature.ALLOW_MCONFIG_RUNTIME_SETTINGS, true);
        return s;
        }

    /** builds a factory whose class path has a component file with the given content; returns FILE_MAX_SIZE. */
    private static int buildWithComponentFile(Path tmp, String componentFile, Integer codeValue, Path log) throws Exception
        {
        Path dir = tmp.resolve("cp/.config/ACME/overrideApp");
        Files.createDirectories(dir);
        Files.write(dir.resolve("mconfig.properties"), componentFile.getBytes(StandardCharsets.ISO_8859_1));
        Thread thread = Thread.currentThread();
        ClassLoader saved = thread.getContextClassLoader();
        try (URLClassLoader cl = new URLClassLoader(new URL[]{tmp.resolve("cp").toUri().toURL()}, SettingOverrideTest.class.getClassLoader()))
            {
            thread.setContextClassLoader(cl);
            DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "overrideApp");
            b.setTestMode(true);
            b.setFeature(ConfigFeature.USE_CONTEXT_CLASS_LOADER, true);
            b.setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+log);
            if (codeValue != null)
                { b.setFeature(ConfigFeature.FILE_MAX_SIZE, codeValue); }
            try (ConfigFactory factory = b.build())
                {
                return settingsOf(factory).getInteger(ConfigFeature.FILE_MAX_SIZE);
                }
            }
        finally
            {
            thread.setContextClassLoader(saved);
            }
        }

    private static ConfigFactorySettings settingsOf(ConfigFactory factory) throws Exception
        {
        Field f = DefaultConfigFactory.class.getDeclaredField("ctx");
        f.setAccessible(true);
        return ((ConfigFactoryInstanceContext) f.get(factory)).getSettings();
        }
}
//___EOF___
