package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor.ContributionKind;

import java.io.Serializable;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-169: tolerant loading. Each contribution is created under its own guard; one that fails is refused alone,
 * core's own are required.
 */
class ContributionLoaderTest
{
    // ---- one contribution fails, the others are used -------------------------------------------------------

    @Test
    void linkageErrorRefusesOnlyThatContribution()
        {
        NoClassDefFoundError missing = new NoClassDefFoundError("tools/jackson/databind/ObjectMapper");
        missing.initCause(new UnsupportedClassVersionError("class file version 61.0, this runtime only recognizes up to 55.0"));
        ModuleLoader.LoadedModule m = module("ctl-formats", ConfigModuleDescriptor.builder("ctl-formats")
                .format("ctl-bad", ()->{ throw missing; })
                .format("ctl-good", ()->format("ctl-good")));
        ContributionLoader loader = new ContributionLoader();

        List<ContributionLoader.Created<ConfigFormatInterface>> created = loader.create(Collections.singletonList(m), ContributionKind.FORMAT, ConfigFormatInterface.class);

        assertEquals(1, created.size());
        assertEquals("ctl-good", created.get(0).instance.getFormatID());

        List<String> warnings = loader.drainWarnings();
        assertEquals(1, warnings.size());
        String w = warnings.get(0);
        assertTrue(w.contains("module ctl-formats: format ctl-bad not used"), w);
        assertTrue(w.contains("NoClassDefFoundError") && w.contains("UnsupportedClassVersionError"), "cause chain: "+w);
        assertTrue(w.contains("other contributions are used"), w);

        List<ConfigEvent> events = loader.drainEvents();
        assertEquals(1, events.size());
        ConfigEvent e = events.get(0);
        assertEquals(ConfigEvent.Kind.SOURCE_UNAVAILABLE, e.getKind());
        assertEquals(ConfigEvent.Domain.DISCOVERY, e.getDomain());
        assertEquals(ContributionLoader.DETAIL_CODE, e.getDetailCode());
        assertEquals("ctl-formats", e.getAttributes().get("module"));
        assertEquals("ctl-bad", e.getAttributes().get("contribution"));

        assertRecord(loader, "ctl-bad", false);
        assertRecord(loader, "ctl-good", true);
        }

    @Test
    void runtimeExceptionNullAndWrongTypeAreRefused()
        {
        ModuleLoader.LoadedModule m = module("ctl-misc", ConfigModuleDescriptor.builder("ctl-misc")
                .format("ctl-throws", ()->{ throw new IllegalStateException("broken"); })
                .format("ctl-null", ()->null)
                .format("ctl-wrong", wrongType(()->storage("ctl-wrong"))));
        ContributionLoader loader = new ContributionLoader();
        assertTrue(loader.create(Collections.singletonList(m), ContributionKind.FORMAT, ConfigFormatInterface.class).isEmpty());
        List<String> warnings = loader.drainWarnings();
        assertEquals(3, warnings.size(), warnings.toString());
        assertTrue(warnings.get(1).contains("returned null"), warnings.get(1));
        assertTrue(warnings.get(2).contains("not a ConfigFormatInterface"), warnings.get(2));
        }

    @Test
    void declaredIdMustMatchTheCreatedOne()
        {
        ModuleLoader.LoadedModule m = module("ctl-ids", ConfigModuleDescriptor.builder("ctl-ids")
                .storage("ctl-declared", StorageCategory.LOCAL, ()->storage("ctl-actual")));
        ContributionLoader loader = new ContributionLoader();
        assertTrue(loader.create(Collections.singletonList(m), ContributionKind.STORAGE, ConfigStorageProvider.class).isEmpty());
        String w = loader.drainWarnings().get(0);
        assertTrue(w.contains("reports the ID ctl-actual, not the declared one"), w);
        }

    @Test
    void outsideTextInTheCauseIsEscaped()
        {
        ModuleLoader.LoadedModule m = module("ctl-esc", ConfigModuleDescriptor.builder("ctl-esc")
                .format("ctl-esc", ()->{ throw new NoClassDefFoundError("a\nFAKE LOG LINE"); }));
        ContributionLoader loader = new ContributionLoader();
        loader.create(Collections.singletonList(m), ContributionKind.FORMAT, ConfigFormatInterface.class);
        String w = loader.drainWarnings().get(0);
        assertFalse(w.contains("\n"), w);
        }

    // ---- core is required ----------------------------------------------------------------------------------

    @Test
    void failingCoreContributionFailsTheBuild()
        {
        ModuleLoader.LoadedModule core = new ModuleLoader.LoadedModule(CoreModule.class.getName(), ConfigModuleDescriptor.builder("core")
                .storage("RAM-RUNTIME", StorageCategory.IN_MEMORY, ()->{ throw new NoClassDefFoundError("lost"); }).build());
        ContributionLoader loader = new ContributionLoader();
        ConfigException e = assertThrows(ConfigException.class,
                ()->loader.create(Collections.singletonList(core), ContributionKind.STORAGE, ConfigStorageProvider.class));
        assertEquals(ConfigException.ConfigExceptionReason.JAVA_SERVICE_CONFIGURATION_ERROR, e.getReason());
        }

    @Test
    void coreModuleContributesItsStoragesAndLoggers()
        {
        ModuleLoader.LoadedModule core = new ModuleLoader.LoadedModule(CoreModule.class.getName(), new CoreModule().describe());
        ContributionLoader loader = new ContributionLoader();
        Set<String> storages = new TreeSet<>();
        for (ContributionLoader.Created<ConfigStorageProvider> c : loader.create(Collections.singletonList(core), ContributionKind.STORAGE, ConfigStorageProvider.class))
            { storages.add(c.instance.getStorageID()); }
        assertEquals(new TreeSet<>(Arrays.asList("defaults", "RAM-RUNTIME", "RAM-SESSION")), storages);
        assertEquals(2, loader.create(Collections.singletonList(core), ContributionKind.LOGGER, ConfigLoggingInterface.class).size());
        assertTrue(loader.drainWarnings().isEmpty());
        }

    // ---- duplicates ----------------------------------------------------------------------------------------

    @Test
    void sameClassFromTwoModulesIsUsedOnce()
        {
        ModuleLoader.LoadedModule a = module("ctl-dup-a", ConfigModuleDescriptor.builder("ctl-dup-a").format("ctl-shared", ()->format("ctl-shared")));
        ModuleLoader.LoadedModule b = module("ctl-dup-b", ConfigModuleDescriptor.builder("ctl-dup-b").format("ctl-shared", ()->format("ctl-shared")));
        ContributionLoader loader = new ContributionLoader();
        List<ContributionLoader.Created<ConfigFormatInterface>> created = loader.create(Arrays.asList(a, b), ContributionKind.FORMAT, ConfigFormatInterface.class);
        assertEquals(1, created.size());
        assertEquals("ctl-dup-a", created.get(0).moduleID);
        assertTrue(loader.drainWarnings().get(0).contains("used once"));
        }

    /** one parameterized class under two IDs (like MountedDirectoryStorage) is two contributions, both used. */
    @Test
    void oneClassUnderTwoIdsIsUsedTwice()
        {
        ModuleLoader.LoadedModule m = module("ctl-param", ConfigModuleDescriptor.builder("ctl-param")
                .storage("ctl-one", StorageCategory.LOCAL, ()->storage("ctl-one"))
                .storage("ctl-two", StorageCategory.LOCAL, ()->storage("ctl-two")));
        ContributionLoader loader = new ContributionLoader();
        assertEquals(2, loader.create(Collections.singletonList(m), ContributionKind.STORAGE, ConfigStorageProvider.class).size());
        assertTrue(loader.drainWarnings().isEmpty());
        }

    @Test
    void sameIdFromDifferentClassesRefusesBoth()
        {
        ModuleLoader.LoadedModule a = module("ctl-clash-a", ConfigModuleDescriptor.builder("ctl-clash-a").format("ctl-clash", ()->format("ctl-clash")));
        ModuleLoader.LoadedModule b = module("ctl-clash-b", ConfigModuleDescriptor.builder("ctl-clash-b").format("ctl-clash", ()->otherFormatClass("ctl-clash")));
        ContributionLoader loader = new ContributionLoader();
        assertTrue(loader.create(Arrays.asList(a, b), ContributionKind.FORMAT, ConfigFormatInterface.class).isEmpty());
        String w = loader.drainWarnings().get(0);
        assertTrue(w.contains("ctl-clash-a and ctl-clash-b both contribute format ctl-clash"), w);
        assertEquals(1, loader.drainEvents().size());
        for (org.metabit.platform.support.config.ModuleReport.Decision r : loader.getRecords())
            { assertFalse(r.isAccepted(), r.toString()); }
        }

    // ---- in build() ----------------------------------------------------------------------------------------

    @Test
    void buildSurvivesAnUnusableFormatAndRecordsIt(@TempDir Path tmp) throws Exception
        {
        Path log = tmp.resolve("log.txt");
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "tolerantLoadingApp");
        b.setTestMode(true);
        b.setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+log);
        b.additionalModulesForTest.add(()->ConfigModuleDescriptor.builder("ctl-build")
                .format("ctl-needs-java-99", ()->{ throw new UnsupportedClassVersionError("needs a newer Java"); })
                .build());
        try (ConfigFactory factory = b.build())
            {
            String text = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
            assertTrue(text.contains("format ctl-needs-java-99 not used"), text);
            boolean found = false;
            for (ConfigEvent e : factory.getEvents())
                { found |= ContributionLoader.DETAIL_CODE.equals(e.getDetailCode()) && "ctl-needs-java-99".equals(e.getAttributes().get("contribution")); }
            assertTrue(found, "event recorded in the factory's event list");
            }
        }

    /** MLIB-169: factory hooks of a disabled module are no longer created; before, components ignored DISABLED_MODULE_IDS. */
    @Test
    void disabledModuleContributesNoFactoryHook(@TempDir Path tmp) throws Exception
        {
        AtomicInteger initialised = new AtomicInteger();
        ConfigModuleInterface module = ()->ConfigModuleDescriptor.builder("ctl-hook")
                .factoryHook("ctl-hook", ()->hook("ctl-hook", initialised))
                .build();

        DefaultConfigFactoryBuilder used = new DefaultConfigFactoryBuilder("ACME", "hookApp");
        used.setTestMode(true);
        used.additionalModulesForTest.add(module);
        try (ConfigFactory factory = used.build())
            { assertEquals(1, initialised.get(), "the hook takes part when its module is in use"); }

        DefaultConfigFactoryBuilder disabled = new DefaultConfigFactoryBuilder("ACME", "hookApp");
        disabled.setTestMode(true);
        disabled.setFeature(ConfigFeature.DISABLED_MODULE_IDS, Collections.singletonList("ctl-hook"));
        disabled.additionalModulesForTest.add(module);
        try (ConfigFactory factory = disabled.build())
            { assertEquals(1, initialised.get(), "not created for a disabled module"); }
        }

    @Test
    void coreCannotBeDisabled(@TempDir Path tmp) throws Exception
        {
        Path log = tmp.resolve("log.txt");
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "coreDisabledApp");
        b.setTestMode(true);
        b.setFeature(ConfigFeature.LOGGING_REDIRECT_TARGET, "file:"+log);
        b.setFeature(ConfigFeature.DISABLED_MODULE_IDS, Collections.singletonList("core"));
        try (ConfigFactory factory = b.build())
            {
            String text = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
            assertTrue(text.contains("core module can't be disabled"), text);
            }
        }

    // ---------------------------------------------------------------------------------------------------------

    private static ModuleLoader.LoadedModule module(String className, ConfigModuleDescriptor.Builder builder)
        {
        return new ModuleLoader.LoadedModule("test."+className, builder.build());
        }

    private static void assertRecord(ContributionLoader loader, String contributionID, boolean accepted)
        {
        for (org.metabit.platform.support.config.ModuleReport.Decision r : loader.getRecords())
            {
            if (contributionID.equals(r.getContributionID()))
                {
                assertEquals(accepted, r.isAccepted(), r.toString());
                return;
                }
            }
        fail("no selection record for "+contributionID);
        }

    /** a supplier declared for formats that returns something else, as a module compiled against other types could. */
    @SuppressWarnings("unchecked")
    private static java.util.function.Supplier<ConfigFormatInterface> wrongType(java.util.function.Supplier<?> supplier)
        {
        return (java.util.function.Supplier<ConfigFormatInterface>) supplier;
        }

    private static ConfigFormatInterface format(String id)
        {
        return (ConfigFormatInterface) Proxy.newProxyInstance(ConfigFormatInterface.class.getClassLoader(),
                new Class<?>[]{ConfigFormatInterface.class}, (p, method, args)->answer(method.getName(), method.getReturnType(), id));
        }

    /** the same interface, but a different proxy class. */
    private static ConfigFormatInterface otherFormatClass(String id)
        {
        return (ConfigFormatInterface) Proxy.newProxyInstance(ConfigFormatInterface.class.getClassLoader(),
                new Class<?>[]{ConfigFormatInterface.class, Serializable.class}, (p, method, args)->answer(method.getName(), method.getReturnType(), id));
        }

    private static ConfigStorageProvider storage(String id)
        {
        return (ConfigStorageProvider) Proxy.newProxyInstance(ConfigStorageProvider.class.getClassLoader(),
                new Class<?>[]{ConfigStorageProvider.class}, (p, method, args)->answer(method.getName(), method.getReturnType(), id));
        }

    private static ConfigFactoryHook hook(String id, AtomicInteger initialised)
        {
        return (ConfigFactoryHook) Proxy.newProxyInstance(ConfigFactoryHook.class.getClassLoader(),
                new Class<?>[]{ConfigFactoryHook.class}, (p, method, args)->
                    {
                    if (method.getName().equals("initialize"))
                        {
                        initialised.incrementAndGet();
                        return Boolean.TRUE;
                        }
                    return answer(method.getName(), method.getReturnType(), id);
                    });
        }

    private static Object answer(String method, Class<?> returnType, String id)
        {
        switch (method)
            {
            case "getFormatID":
            case "getStorageID":
            case "getHookID":
                return id;
            case "toString":
                return "proxy "+id;
            case "hashCode":
                return System.identityHashCode(id);
            case "equals":
                return Boolean.FALSE;
            default:
                break;
            }
        if (returnType == boolean.class) return Boolean.FALSE;
        if (returnType == int.class) return 0;
        return null;
        }
}
//___EOF___
