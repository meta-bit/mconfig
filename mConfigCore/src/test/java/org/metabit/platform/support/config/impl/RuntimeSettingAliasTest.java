package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-169: runtime settings of modules come from their descriptors ({@code runtimeSetting(name, feature)});
 * {@link RuntimeConfigurator} knows no module by name.
 */
class RuntimeSettingAliasTest
{
    private static final ConfigFeatureInterface VALUE     = new ConfigFeatureBase("RTALIAS_VALUE", ConfigFeature.ValueType.STRING, "default");
    private static final ConfigFeatureInterface CODE_ONLY = new ConfigFeatureBase("RTALIAS_CODE_ONLY", ConfigFeature.ValueType.STRING, String.class, "default", ConfigFeature.SettingLevel.CODE_ONLY);

    private static final ConfigModuleInterface MODULE = ()->ConfigModuleDescriptor.builder("rtalias")
            .capability("rtalias", "RTALIAS_")
            .feature(VALUE).feature(CODE_ONLY)
            .runtimeSetting("RTALIAS_SHORT", VALUE)
            .runtimeSetting("RTALIAS_CODE", CODE_ONLY)
            .build();

    @Test
    void moduleRuntimeSettingIsAppliedUnderItsDeclaredName(@TempDir Path tmp) throws Exception
        {
        Path log = tmp.resolve("log.txt");
        String saved = System.getProperty("mconfig.runtime.rtalias.short");
        System.setProperty("mconfig.runtime.rtalias.short", "fromRuntime");
        System.setProperty("mconfig.runtime.rtalias.code", "fromRuntime");
        System.setProperty("mconfig.runtime.rtalias.unknown", "x");
        try
            {
            DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "runtimeAliasApp");
            b.setTestMode(true);
            b.setFeature(ConfigFeature.ALLOW_MCONFIG_RUNTIME_SETTINGS, true);
            b.setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+log);
            b.additionalModulesForTest.add(MODULE);
            try (ConfigFactory factory = b.build())
                {
                ConfigFactorySettings settings = settingsOf(factory);
                assertEquals("fromRuntime", settings.getString(VALUE));
                assertEquals("default", settings.getString(CODE_ONLY), "a CODE_ONLY feature is not set by a runtime setting");
                String text = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
                assertTrue(text.contains("runtime setting MCONFIG_RUNTIME_RTALIAS_CODE ignored: only code may set this feature"), text);
                assertTrue(text.contains("MCONFIG_RUNTIME_RTALIAS_UNKNOWN ignored: no core setting and no installed module offers it"), text);
                }
            }
        finally
            {
            if (saved == null) System.clearProperty("mconfig.runtime.rtalias.short"); else System.setProperty("mconfig.runtime.rtalias.short", saved);
            System.clearProperty("mconfig.runtime.rtalias.code");
            System.clearProperty("mconfig.runtime.rtalias.unknown");
            }
        }

    /**
     * a deprecated alias of a feature its module offers as a runtime setting works as a runtime setting, with a
     * deprecation warning: e.g. MCONFIG_RUNTIME_FILE_MAX_SIZE for FILES_MAX_SIZE, after the move out of core (0.9.2).
     * An alias of a feature that is no runtime setting stays unknown.
     */
    @Test
    void deprecatedAliasOfARuntimeSettingIsARuntimeSetting(@TempDir Path tmp) throws Exception
        {
        ConfigFeatureInterface limit = new ConfigFeatureBase("RTMOVED_LIMIT", ConfigFeature.ValueType.NUMBER, 1000)
                .withSettingOverride(ConfigFeature.SettingOverride.USE_MINIMUM);
        ConfigFeatureInterface other = new ConfigFeatureBase("RTMOVED_OTHER", ConfigFeature.ValueType.STRING, "default");
        ConfigModuleInterface moved = ()->ConfigModuleDescriptor.builder("rtmoved")
                .capability("rtmoved", "RTMOVED_")
                .feature(limit).feature(other)
                .runtimeSetting(limit.name(), limit)
                .deprecatedAlias("OLD_LIMIT", limit)
                .deprecatedAlias("OLD_OTHER", other)
                .build();
        Path log = tmp.resolve("log.txt");
        System.setProperty("mconfig.runtime.old.limit", "500");
        System.setProperty("mconfig.runtime.old.other", "fromRuntime");
        try
            {
            DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "runtimeMovedApp");
            b.setTestMode(true);
            b.setFeature(ConfigFeature.ALLOW_MCONFIG_RUNTIME_SETTINGS, true);
            b.setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+log);
            b.additionalModulesForTest.add(moved);
            try (ConfigFactory factory = b.build())
                {
                ConfigFactorySettings settings = settingsOf(factory);
                assertEquals(500, settings.getInteger(limit), "the old name sets the feature");
                assertEquals("default", settings.getString(other), "no runtime setting under the new name, none under the old");
                String text = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
                assertTrue(text.contains("feature name OLD_LIMIT is deprecated; use RTMOVED_LIMIT instead."), text);
                assertTrue(text.contains("MCONFIG_RUNTIME_OLD_OTHER ignored: no core setting and no installed module offers it"), text);
                }
            }
        finally
            {
            System.clearProperty("mconfig.runtime.old.limit");
            System.clearProperty("mconfig.runtime.old.other");
            }
        }

    @Test
    void deprecatedAliasOfARuntimeSettingFollowsTheOverride()
        {
        ConfigFeatureInterface limit = new ConfigFeatureBase("RTMOVEDTWO_LIMIT", ConfigFeature.ValueType.NUMBER, 1000)
                .withSettingOverride(ConfigFeature.SettingOverride.USE_MINIMUM);
        ConfigFactorySettings s = new ConfigFactorySettings();
        s.setBoolean(ConfigFeature.ALLOW_MCONFIG_RUNTIME_SETTINGS, true);
        Map<String, ConfigFeatureInterface> offered = new HashMap<>();
        offered.put("RTMOVEDTWO_LIMIT", limit);
        offered.put("OLD_LIMIT_TWO", limit); // as ModuleCatalogue.getRuntimeSettings() adds it
        List<String> overridden = new ArrayList<>();
        RuntimeConfigurator.applyRuntimeSettingsFromEnvVars(s, Collections.singletonMap("MCONFIG_RUNTIME_OLD_LIMIT_TWO", "5000"), offered, new ArrayList<>(), overridden);
        assertEquals(1000, s.getInteger(limit), "the old name may not raise a lower-only limit either");
        assertEquals(1, overridden.size());
        }

    @Test
    void catalogueOffersAliasesOfRuntimeSettingsOnly()
        {
        ConfigFeatureInterface limit = new ConfigFeatureBase("RTMOVEDTHREE_LIMIT", ConfigFeature.ValueType.NUMBER, 1000);
        ConfigFeatureInterface other = new ConfigFeatureBase("RTMOVEDTHREE_OTHER", ConfigFeature.ValueType.STRING);
        ModuleCatalogue c = new ModuleCatalogue();
        c.checkDefinitions(Collections.singletonList(new ModuleLoader.LoadedModule("test.moved", ConfigModuleDescriptor.builder("rtmoved-three")
                .capability("rtmoved-three", "RTMOVEDTHREE_")
                .feature(limit).feature(other)
                .runtimeSetting(limit.name(), limit)
                .deprecatedAlias("OLD_LIMIT_THREE", limit)
                .deprecatedAlias("OLD_OTHER_THREE", other)
                .build())));
        c.select(null);
        Map<String, ConfigFeatureInterface> offered = c.getRuntimeSettings();
        assertSame(limit, offered.get("RTMOVEDTHREE_LIMIT"));
        assertSame(limit, offered.get("OLD_LIMIT_THREE"));
        assertFalse(offered.containsKey("OLD_OTHER_THREE"));
        assertFalse(offered.containsKey("RTMOVEDTHREE_OTHER"));
        }

    @Test
    void runtimeSettingMustPointToADeclaredFeature()
        {
        assertThrows(IllegalArgumentException.class, ()->ConfigModuleDescriptor.builder("rtalias2")
                .capability("rtalias2", "RTALIASTWO_").runtimeSetting("RTALIASTWO_X", VALUE).build());
        assertThrows(IllegalArgumentException.class, ()->ConfigModuleDescriptor.builder("rtalias2").runtimeSetting("bad name", VALUE));
        }

    @Test
    void runtimeSettingOutsideTheModulePrefixOrWithACoreNameRefusesTheModule()
        {
        ModuleCatalogue c = new ModuleCatalogue();
        ConfigFeatureInterface f = new ConfigFeatureBase("RTALIASTHREE_VALUE", ConfigFeature.ValueType.STRING);
        c.checkDefinitions(Arrays.asList(
                new ModuleLoader.LoadedModule("test.a", ConfigModuleDescriptor.builder("rtalias-a").capability("rtalias-a", "RTALIASTHREE_")
                        .feature(f).runtimeSetting("OTHER_PREFIX_X", f).build()),
                new ModuleLoader.LoadedModule("test.b", ConfigModuleDescriptor.builder("rtalias-b").capability("rtalias-b", "RTALIASFOUR_")
                        .feature(new ConfigFeatureBase("RTALIASFOUR_VALUE", ConfigFeature.ValueType.STRING)).build())));
        assertEquals(Collections.singleton("rtalias-a"), c.getRefusedModuleIDs());
        assertTrue(c.drainWarnings().get(0).contains("runtime setting OTHER_PREFIX_X does not start with the prefix"));
        }

    /** the ticket's check: no module names left in RuntimeConfigurator. */
    @Test
    void runtimeConfiguratorNamesNoModule() throws Exception
        {
        Path source = Paths.get("src/main/java/org/metabit/platform/support/config/impl/RuntimeConfigurator.java");
        Assumptions.assumeTrue(Files.isRegularFile(source), "not run inside the mConfig source tree");
        String code = new String(Files.readAllBytes(source), StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\n]*", "");
        // module names would sit in string literals (the old switch: case "KUBERNETES_CONFIG_DIR")
        StringBuilder literals = new StringBuilder();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"([^\"]*)\"").matcher(code);
        while (m.find())
            { literals.append(m.group(1).toUpperCase(Locale.ROOT)).append('\n'); }
        assertTrue(literals.indexOf("DEBUG_LEVEL") >= 0, "the scan sees the literals");
        for (String module : Arrays.asList("KUBERNETES", "VAULT", "AWS", "ZOOKEEPER", "ENVVAR", "REGISTRY", "FILES_", "MAX_SIZE"))
            { assertFalse(literals.indexOf(module) >= 0, "RuntimeConfigurator names "+module+" in a literal"); }
        }

    private static ConfigFactorySettings settingsOf(ConfigFactory factory) throws Exception
        {
        Field f = DefaultConfigFactory.class.getDeclaredField("ctx");
        f.setAccessible(true);
        return ((ConfigFactoryInstanceContext) f.get(factory)).getSettings();
        }
}
//___EOF___
