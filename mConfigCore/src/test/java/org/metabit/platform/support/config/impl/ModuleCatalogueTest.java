package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.StorageCategory;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * module descriptors: loading, the rules between modules, capability exclusion, deprecated aliases, and their
 * effect in {@code build()} (MLIB-168). Feature names are unique to this test, as the registry is static.
 */
class ModuleCatalogueTest
{
    // ---- loader -------------------------------------------------------------------------------------------

    @Test
    void loaderCollectsBrokenModulesAsProblemsAndCountsEachClassOnce()
        {
        ModuleLoader loader = new ModuleLoader();
        List<ConfigModuleInterface> list = Arrays.asList(new Simple("mlt-ok", "MLTOK_"), new Throwing(), new ReturnsNull(), new Simple("mlt-ok", "MLTOK_"));
        List<ModuleLoader.LoadedModule> added = loader.load(list.iterator());
        assertEquals(1, added.size(), "same class seen twice counts once; broken ones are skipped");
        assertEquals("mlt-ok", added.get(0).id());
        // a second class loader seeing the same module adds nothing
        assertTrue(loader.load(Collections.<ConfigModuleInterface>singletonList(new Simple("mlt-ok", "MLTOK_")).iterator()).isEmpty());

        List<String> problems = loader.drainProblems();
        assertEquals(2, problems.size(), problems.toString());
        assertTrue(problems.get(0).contains("Throwing") && problems.get(0).contains("descriptor failed"), problems.get(0));
        assertTrue(problems.get(1).contains("ReturnsNull") && problems.get(1).contains("no descriptor"), problems.get(1));
        assertTrue(loader.drainProblems().isEmpty());
        }

    @Test
    void loaderSurvivesServiceConfigurationErrors()
        {
        Iterator<ConfigModuleInterface> failing = new Iterator<ConfigModuleInterface>()
            {
            int n = 0;
            @Override public boolean hasNext() { return n < 2; }
            @Override public ConfigModuleInterface next()
                {
                if (n++ == 0)
                    { throw new ServiceConfigurationError("provider com.example.Missing not found"); }
                return new Simple("mlt-after-error", "MLTAFTER_");
                }
            };
        ModuleLoader loader = new ModuleLoader();
        assertEquals(1, loader.load(failing).size());
        List<String> problems = loader.drainProblems();
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).startsWith("mConfig module not loaded"), problems.get(0));
        }

    // ---- rules --------------------------------------------------------------------------------------------

    @Test
    void featureOutsideTheModulesPrefixIsRefused()
        {
        ModuleCatalogue c = catalogue(module(ConfigModuleDescriptor.builder("mlt-bad-prefix").capability("mlt-bad-prefix", "MLTBP_")
                .feature(f("MLTOTHER_X", ConfigFeature.ValueType.STRING, "a"))));
        assertRefused(c, "mlt-bad-prefix", "does not start with the prefix");
        assertNull(ConfigFeatureRegistry.get("MLTOTHER_X"), "a refused module's features are not registered");
        }

    @Test
    void featuresWithoutAnyCapabilityAreRefused()
        {
        ModuleCatalogue c = catalogue(module(ConfigModuleDescriptor.builder("mlt-nocap").feature(f("MLTNOCAP_X", ConfigFeature.ValueType.STRING, "a"))));
        assertRefused(c, "mlt-nocap", "declares no capability");
        }

    @Test
    void prefixCoveringACoreFeatureIsRefused()
        {
        // TEST_MODE is a core feature
        ModuleCatalogue c = catalogue(module(ConfigModuleDescriptor.builder("mlt-core-prefix").capability("mlt-core-prefix", "TEST_")
                .feature(f("TEST_MLT_X", ConfigFeature.ValueType.STRING, "a"))));
        assertRefused(c, "mlt-core-prefix", "core feature name TEST_MODE");
        }

    @Test
    void aliasUsingACoreNameIsRefused()
        {
        ConfigFeatureInterface x = f("MLTCOREALIAS_X", ConfigFeature.ValueType.STRING, "a");
        ModuleCatalogue c = catalogue(module(ConfigModuleDescriptor.builder("mlt-core-alias").capability("mlt-core-alias", "MLTCOREALIAS_")
                .feature(x).deprecatedAlias("TEST_MODE", x)));
        assertRefused(c, "mlt-core-alias", "uses a core feature name");
        }

    @Test
    void overlappingPrefixesOfTwoModulesRefuseBoth()
        {
        ModuleCatalogue c = catalogue(
                module(ConfigModuleDescriptor.builder("mlt-ov1").capability("mlt-ov1", "MLTOV_")),
                module(ConfigModuleDescriptor.builder("mlt-ov2").capability("mlt-ov2", "MLTOV_SUB_")),
                module(ConfigModuleDescriptor.builder("mlt-ov3").capability("mlt-ov3", "MLTOVX_")));
        assertRefused(c, "mlt-ov1", "overlap");
        assertRefused(c, "mlt-ov2", "overlap");
        assertTrue(c.getAcceptedModuleIDs().contains("mlt-ov3"), "MLTOVX_ does not overlap MLTOV_");
        }

    @Test
    void sameCapabilityWithDifferentPrefixesRefusesBoth()
        {
        ModuleCatalogue c = catalogue(
                module(ConfigModuleDescriptor.builder("mlt-cp1").capability("mlt-cp", "MLTCPA_")),
                module(ConfigModuleDescriptor.builder("mlt-cp2").capability("mlt-cp", "MLTCPB_")));
        assertRefused(c, "mlt-cp1", "different prefixes");
        assertRefused(c, "mlt-cp2", "different prefixes");
        }

    @Test
    void identicalDefinitionsAreMergedNumbersByValue()
        {
        ModuleCatalogue c = catalogue(
                module(ConfigModuleDescriptor.builder("mlt-id1").capability("mlt-id", "MLTID_")
                        .feature(f("MLTID_SIZE", ConfigFeature.ValueType.NUMBER, 1048576L))),
                module(ConfigModuleDescriptor.builder("mlt-id2").capability("mlt-id-other", "MLTIDO_")),
                module(ConfigModuleDescriptor.builder("mlt-id3").capability("mlt-id", "MLTID_")
                        .feature(f("MLTID_SIZE", ConfigFeature.ValueType.NUMBER, 1048576))));
        assertEquals(new HashSet<>(Arrays.asList("mlt-id1", "mlt-id2", "mlt-id3")), c.getAcceptedModuleIDs());
        assertTrue(c.drainWarnings().isEmpty());
        assertNotNull(ConfigFeatureRegistry.get("MLTID_SIZE"));
        }

    @Test
    void differingDefinitionsRefuseBothModules()
        {
        ModuleCatalogue c = catalogue(
                module(ConfigModuleDescriptor.builder("mlt-df1").capability("mlt-df", "MLTDF_")
                        .feature(f("MLTDF_X", ConfigFeature.ValueType.STRING, "a"))),
                module(ConfigModuleDescriptor.builder("mlt-df2").capability("mlt-df", "MLTDF_")
                        .feature(f("MLTDF_X", ConfigFeature.ValueType.STRING, "b"))));
        List<String> warnings = c.drainWarnings();
        assertEquals(2, warnings.size(), warnings.toString());
        for (String w : warnings)
            { assertTrue(w.contains("define feature MLTDF_X differently") && w.contains("default value a vs b"), w); }
        assertEquals(new HashSet<>(Arrays.asList("mlt-df1", "mlt-df2")), c.getRefusedModuleIDs());
        }

    @Test
    void settingLevelIsPartOfTheDefinition()
        {
        assertNotNull(ModuleCatalogue.differenceBetween(
                new ConfigFeatureBase("MLTSL_X", ConfigFeature.ValueType.BOOLEAN, null, false, ConfigFeature.SettingLevel.CODE_ONLY),
                new ConfigFeatureBase("MLTSL_X", ConfigFeature.ValueType.BOOLEAN, null, false, ConfigFeature.SettingLevel.COMPONENT)));
        assertNotNull(ModuleCatalogue.differenceBetween(
                f("MLTSL_X", ConfigFeature.ValueType.STRING, "1"), f("MLTSL_X", ConfigFeature.ValueType.NUMBER, 1)));
        assertNull(ModuleCatalogue.differenceBetween(
                f("MLTSL_X", ConfigFeature.ValueType.NUMBER, 3), f("MLTSL_X", ConfigFeature.ValueType.NUMBER, 3L)));
        }

    @Test
    void duplicateModuleIdFromTwoClassesRefusesBoth()
        {
        ModuleLoader loader = new ModuleLoader();
        loader.load(Arrays.<ConfigModuleInterface>asList(new Simple("mlt-dup", "MLTDUP_"), new SimpleTwin("mlt-dup", "MLTDUP_")).iterator());
        ModuleCatalogue c = new ModuleCatalogue();
        c.checkDefinitions(loader.getModules());
        assertRefused(c, "mlt-dup", "declared by several classes");
        }

    // ---- selection ----------------------------------------------------------------------------------------

    @Test
    void sharedCapabilityRefusesAllAndNamesTheFix()
        {
        ModuleCatalogue c = catalogue(
                module(ConfigModuleDescriptor.builder("mlt-k8s").capability("mlt-cluster", "MLTCLUSTER_").storage("mlt-k8s-storage", StorageCategory.DEPLOYMENT, ()->null)),
                module(ConfigModuleDescriptor.builder("mlt-k8s-f8").capability("mlt-cluster", "MLTCLUSTER_").storage("mlt-f8-storage", StorageCategory.DEPLOYMENT, ()->null)),
                module(ConfigModuleDescriptor.builder("mlt-other").capability("mlt-other", "MLTOTHERCAP_").storage("mlt-other-storage", StorageCategory.LOCAL, ()->null)));
        c.select(null);
        assertEquals(Collections.singleton("mlt-other"), c.getAcceptedModuleIDs());
        assertEquals(new HashSet<>(Arrays.asList("mlt-k8s-storage", "mlt-f8-storage")), c.getExcludedStorageIDs());

        List<String> warnings = c.drainWarnings();
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("capability mlt-cluster")
                && warnings.get(0).contains("Set DISABLED_MODULE_IDS=mlt-k8s to use mlt-k8s-f8, or DISABLED_MODULE_IDS=mlt-k8s-f8 to use mlt-k8s"), warnings.get(0));

        List<ConfigEvent> events = c.drainEvents();
        assertEquals(1, events.size());
        ConfigEvent e = events.get(0);
        assertEquals(ConfigEvent.Kind.SOURCE_UNAVAILABLE, e.getKind());
        assertEquals(ConfigEvent.Domain.DISCOVERY, e.getDomain());
        assertNull(e.getLocation());
        assertEquals("mlt-cluster", e.getAttributes().get("capability"));
        assertEquals("mlt-k8s,mlt-k8s-f8", e.getAttributes().get("modules"));
        assertTrue(e.getRemediationMessage().contains("DISABLED_MODULE_IDS"));
        }

    @Test
    void disablingOneModuleResolvesTheConflict()
        {
        ModuleCatalogue c = catalogue(
                module(ConfigModuleDescriptor.builder("mlt-r1").capability("mlt-reg", "MLTREG_").storage("mlt-r1-storage", StorageCategory.LOCAL, ()->null)),
                module(ConfigModuleDescriptor.builder("mlt-r2").capability("mlt-reg", "MLTREG_").storage("mlt-r2-storage", StorageCategory.LOCAL, ()->null)));
        c.select(Collections.singletonList("mlt-r1"));
        assertEquals(Collections.singleton("mlt-r2"), c.getAcceptedModuleIDs());
        assertEquals(Collections.singleton("mlt-r1"), c.getDisabledModuleIDs());
        assertEquals(Collections.singleton("mlt-r1-storage"), c.getExcludedStorageIDs(), "a disabled module's storages are left out");
        assertTrue(c.drainWarnings().isEmpty());
        assertTrue(c.drainEvents().isEmpty());
        }

    /** MLIB-169: every module gets a selection record, with the reason for a refusal. */
    @Test
    void moduleSelectionRecordsNameTheReasons()
        {
        ModuleCatalogue c = catalogue(
                module(ConfigModuleDescriptor.builder("mlt-s1").capability("mlt-sel", "MLTSEL_")),
                module(ConfigModuleDescriptor.builder("mlt-s2").capability("mlt-sel", "MLTSEL_")),
                module(ConfigModuleDescriptor.builder("mlt-s3").capability("mlt-s3", "MLTSELTHREE_")),
                module(ConfigModuleDescriptor.builder("mlt-s4").capability("mlt-s4", "MLTSELFOUR_")));
        c.select(Collections.singletonList("mlt-s4"));
        Map<String, org.metabit.platform.support.config.ModuleReport.Decision> byModule = new HashMap<>();
        for (org.metabit.platform.support.config.ModuleReport.Decision r : c.getModuleRecords())
            {
            assertNull(r.getKind(), "module records have no contribution kind");
            byModule.put(r.getModuleID(), r);
            }
        assertTrue(byModule.get("mlt-s3").isAccepted());
        assertFalse(byModule.get("mlt-s1").isAccepted());
        assertTrue(byModule.get("mlt-s1").getReason().contains("capability mlt-sel"), byModule.get("mlt-s1").toString());
        assertEquals("listed in DISABLED_MODULE_IDS", byModule.get("mlt-s4").getReason());
        assertTrue(byModule.get("mlt-s4").toString().startsWith("mlt-s4: refused"), byModule.get("mlt-s4").toString());
        }

    // ---- aliases ------------------------------------------------------------------------------------------

    @Test
    void deprecatedAliasResolvesAndIsRecordedForAWarning()
        {
        ConfigFeatureInterface current = f("MLTAL_CURRENT", ConfigFeature.ValueType.STRING, null);
        catalogue(module(ConfigModuleDescriptor.builder("mlt-alias").capability("mlt-alias", "MLTAL_")
                .feature(current).deprecatedAlias("MLT_OLD_NAME", current)));
        assertSame(current, ConfigFeatureRegistry.get("mlt_old_name"));
        assertTrue(ConfigFeatureRegistry.isDeprecatedAlias("MLT_OLD_NAME"));
        assertFalse(ConfigFeatureRegistry.isDeprecatedAlias("MLTAL_CURRENT"));

        ConfigFactorySettings settings = new ConfigFactorySettings();
        settings.setFeature("MLT_OLD_NAME", "v");
        assertEquals("v", settings.getString(current));
        assertEquals(Collections.singletonMap("MLT_OLD_NAME", "MLTAL_CURRENT"), settings.drainDeprecatedNamesUsed());
        settings.setFeature("MLTAL_CURRENT", "w");
        assertTrue(settings.drainDeprecatedNamesUsed().isEmpty());
        }

    @Test
    void conflictingAliasesRefuseBoth()
        {
        ConfigFeatureInterface a = f("MLTCA_A", ConfigFeature.ValueType.STRING, null);
        ConfigFeatureInterface b = f("MLTCB_B", ConfigFeature.ValueType.STRING, null);
        ModuleCatalogue c = catalogue(
                module(ConfigModuleDescriptor.builder("mlt-ca").capability("mlt-ca", "MLTCA_").feature(a).deprecatedAlias("MLT_SHARED_OLD", a)),
                module(ConfigModuleDescriptor.builder("mlt-cb").capability("mlt-cb", "MLTCB_").feature(b).deprecatedAlias("MLT_SHARED_OLD", b)));
        assertEquals(new HashSet<>(Arrays.asList("mlt-ca", "mlt-cb")), c.getRefusedModuleIDs());
        }

    // ---- order --------------------------------------------------------------------------------------------

    @Test
    void storagesAreOrderedByPriorityThenId()
        {
        List<String> ids = new ArrayList<>(Arrays.asList("zeta", "files", "alpha", "envvar", "RAM-RUNTIME", "RAM-SESSION", "kubernetes", "beta", "mu"));
        List<String> priorities = Arrays.asList("RAM", "envvar", "files");
        List<String> expected = Arrays.asList("RAM-RUNTIME", "RAM-SESSION", "envvar", "files", "alpha", "beta", "kubernetes", "mu", "zeta");
        StorageOrder order = new StorageOrder(Collections.emptyMap(), priorities);
        for (int round = 0; round < 20; round++)
            {
            Collections.shuffle(ids, new Random(round));
            ids.sort(order::compare); // as the builder orders the providers (createDefaultInstances)
            assertEquals(expected, ids, "round "+round);
            }
        }

    // ---- in build() ---------------------------------------------------------------------------------------

    @Test
    void buildRefusesConflictingModulesWithWarningAndEvent(@TempDir Path tmp) throws Exception
        {
        Path log = tmp.resolve("log.txt");
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "moduleConflictApp");
        b.setTestMode(true);
        b.setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+log);
        b.additionalModulesForTest.add(new Simple("mlt-build-a", "MLTBUILD_"));
        b.additionalModulesForTest.add(new SimpleTwin("mlt-build-b", "MLTBUILD_", "mlt-build-a"));
        try (ConfigFactory factory = b.build())
            {
            String text = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
            assertTrue(text.contains("all provide capability mlt-build-a"), text);
            assertTrue(text.contains("Set DISABLED_MODULE_IDS=mlt-build-a to use mlt-build-b"), text);
            boolean found = false;
            for (ConfigEvent e : factory.getEvents())
                {
                if ("MODULE_CAPABILITY_CONFLICT".equals(e.getDetailCode()))
                    { found = "mlt-build-a,mlt-build-b".equals(e.getAttributes().get("modules")); }
                }
            assertTrue(found, "event recorded in the factory's event list");
            }
        }

    @Test
    void buildWithOneModuleDisabledHasNoConflict(@TempDir Path tmp) throws Exception
        {
        Path log = tmp.resolve("log.txt");
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "moduleConflictApp");
        b.setTestMode(true);
        b.setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+log);
        b.setFeature(ConfigFeature.DISABLED_MODULE_IDS, Collections.singletonList("mlt-build2-a"));
        b.additionalModulesForTest.add(new Simple("mlt-build2-a", "MLTBUILDTWO_"));
        b.additionalModulesForTest.add(new SimpleTwin("mlt-build2-b", "MLTBUILDTWO_", "mlt-build2-a"));
        try (ConfigFactory factory = b.build())
            {
            String text = Files.exists(log) ? new String(Files.readAllBytes(log), StandardCharsets.UTF_8) : "";
            assertFalse(text.contains("capability"), text);
            }
        }

    @Test
    void buildWarnsAboutADeprecatedNameFromCodeAndAppliesIt(@TempDir Path tmp) throws Exception
        {
        Path log = tmp.resolve("log.txt");
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "moduleAliasApp");
        b.setTestMode(true);
        b.setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+log);
        b.setFeature("MLTBUILDALIAS_OLD", "fromCode");   // unknown until the module is loaded in build()
        b.additionalModulesForTest.add(new AliasModule());
        try (ConfigFactory factory = b.build())
            {
            String text = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
            assertTrue(text.contains("feature name MLTBUILDALIAS_OLD is deprecated; use MLTBUILDALIAS_NEW instead"), text);
            }
        }

    /** the component file may use the old name; it is applied, with a warning, and code still wins. */
    @Test
    void componentFileWithADeprecatedNameIsAppliedWithAWarning()
        {
        catalogue(module(new AliasModule().describe()));
        ConfigFactorySettings settings = new ConfigFactorySettings();
        settings.setString(ConfigFeature.COMPANY_NAME, "ACME");
        settings.setString(ConfigFeature.APPLICATION_NAME, "moduleAliasApp");
        List<String> warnings = new ArrayList<>();
        SelfConfigurator.apply(settings, getClass().getClassLoader(), warningCollector(warnings));
        assertEquals("fromFile", settings.getString(AliasModule.NEW));
        assertTrue(warnings.toString().contains("MLTBUILDALIAS_OLD") && warnings.toString().contains("deprecated name"), warnings.toString());

        ConfigFactorySettings codeFirst = new ConfigFactorySettings();
        codeFirst.setString(ConfigFeature.COMPANY_NAME, "ACME");
        codeFirst.setString(ConfigFeature.APPLICATION_NAME, "moduleAliasApp");
        codeFirst.setString(AliasModule.NEW, "fromCode");
        SelfConfigurator.apply(codeFirst, getClass().getClassLoader(), warningCollector(new ArrayList<>()));
        assertEquals("fromCode", codeFirst.getString(AliasModule.NEW), "the old name in the file does not override code");
        }

    // ---- helpers ------------------------------------------------------------------------------------------

    private static ConfigFeatureInterface f(String name, ConfigFeature.ValueType type, Object def)
        {
        return new ConfigFeatureBase(name, type, null, def);
        }

    private static ModuleLoader.LoadedModule module(ConfigModuleDescriptor.Builder b)
        {
        return module(b.build());
        }

    private static ModuleLoader.LoadedModule module(ConfigModuleDescriptor d)
        {
        return new ModuleLoader.LoadedModule("test."+d.getModuleID(), d);
        }

    private static ModuleCatalogue catalogue(ModuleLoader.LoadedModule... modules)
        {
        ModuleCatalogue c = new ModuleCatalogue();
        c.checkDefinitions(Arrays.asList(modules));
        return c;
        }

    /** warnings drained from a catalogue, kept for further assertions on the same catalogue. */
    private static final Map<ModuleCatalogue, List<String>> drained = new IdentityHashMap<>();

    private static void assertRefused(ModuleCatalogue c, String id, String reasonPart)
        {
        assertTrue(c.getRefusedModuleIDs().contains(id), id+" refused; refused: "+c.getRefusedModuleIDs());
        List<String> warnings = drained.computeIfAbsent(c, k->new ArrayList<>());
        warnings.addAll(c.drainWarnings());
        boolean named = false;
        for (String w : warnings)
            {
            if (w.contains("module "+id+" refused") && w.contains(reasonPart))
                { named = true; }
            }
        assertTrue(named, "warning for "+id+" containing \""+reasonPart+"\"");
        }

    private static org.metabit.platform.support.config.interfaces.ConfigLoggingInterface warningCollector(List<String> warnings)
        {
        return (org.metabit.platform.support.config.interfaces.ConfigLoggingInterface) Proxy.newProxyInstance(
                ModuleCatalogueTest.class.getClassLoader(),
                new Class<?>[]{org.metabit.platform.support.config.interfaces.ConfigLoggingInterface.class}, (proxy, method, args)->
                    {
                    if (method.getName().equals("warn") && args != null && args.length >= 1)
                        { warnings.add(String.valueOf(args[0])); }
                    Class<?> rt = method.getReturnType();
                    if (rt == boolean.class) return Boolean.FALSE;
                    if (rt == int.class) return 0;
                    return null;
                    });
        }

    /** a module with one capability named like the module, or like a given capability ID. */
    public static class Simple implements ConfigModuleInterface
    {
        final String id;
        final String prefix;
        final String capability;

        public Simple(String id, String prefix) { this(id, prefix, id); }
        public Simple(String id, String prefix, String capability) { this.id = id; this.prefix = prefix; this.capability = capability; }

        @Override
        public ConfigModuleDescriptor describe()
            {
            return ConfigModuleDescriptor.builder(id).capability(capability, prefix).build();
            }
    }

    /** another class, for the same-ID and same-capability cases. */
    public static class SimpleTwin extends Simple
    {
        public SimpleTwin(String id, String prefix) { super(id, prefix); }
        public SimpleTwin(String id, String prefix, String capability) { super(id, prefix, capability); }
    }

    public static class Throwing implements ConfigModuleInterface
    {
        @Override
        public ConfigModuleDescriptor describe() { throw new IllegalStateException("boom"); }
    }

    public static class ReturnsNull implements ConfigModuleInterface
    {
        @Override
        public ConfigModuleDescriptor describe() { return null; }
    }

    public static class AliasModule implements ConfigModuleInterface
    {
        static final ConfigFeatureInterface NEW = new ConfigFeatureBase("MLTBUILDALIAS_NEW", ConfigFeature.ValueType.STRING);

        @Override
        public ConfigModuleDescriptor describe()
            {
            return ConfigModuleDescriptor.builder("mlt-build-alias").capability("mlt-build-alias", "MLTBUILDALIAS_")
                    .feature(NEW).deprecatedAlias("MLTBUILDALIAS_OLD", NEW).build();
            }
    }
}
//___EOF___
