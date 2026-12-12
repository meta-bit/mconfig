package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryDiagnostics;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.ModuleReport;
import org.metabit.platform.support.config.SourceSpec;
import org.metabit.platform.support.config.StorageInstanceSpec;
import org.metabit.platform.support.config.interfaces.ConfigFactoryHook;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor.ContributionKind;
import org.metabit.platform.support.config.interfaces.StorageCategory;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link ConfigFactoryDiagnostics} of the default factory (MLIB-170 step 8): modules, contributions, storage order and
 * storage instances, complete after {@code build()}, incomplete during it, "not available" for other factories.
 */
class ModuleReportTest
{
    private static final String ID = "report-test";

    private final List<String>      log      = new ArrayList<>();
    private final RecordingProvider provider = new RecordingProvider(ID, log);

    private DefaultConfigFactoryBuilder builder()
        {
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "moduleReportApp");
        b.setTestMode(true);
        b.additionalModulesForTest.add(()->ConfigModuleDescriptor.builder("report-test-module")
                .storage(ID, StorageCategory.SHARED, ()->provider)
                .build());
        return b;
        }

    private static ModuleReport.Decision decision(ModuleReport r, String moduleID, ContributionKind kind, String contributionID)
        {
        for (ModuleReport.Decision d : r.getDecisions())
            {
            if (d.getModuleID().equals(moduleID) && (d.getKind() == kind) && java.util.Objects.equals(d.getContributionID(), contributionID))
                { return d; }
            }
        return fail("no decision for "+moduleID+" "+kind+" "+contributionID+" in "+r.getDecisions());
        }

    private static List<ModuleReport.StorageInstanceRecord> ours(ModuleReport r)
        {
        return r.getStorageInstances().stream().filter(i->ID.equals(i.getStorageID())).collect(Collectors.toList());
        }

    @Test
    void reportAfterBuildIsCompleteAndNamesModulesContributionsOrderAndInstances() throws Exception
        {
        try (ConfigFactory factory = builder().build())
            {
            ModuleReport r = ConfigFactoryDiagnostics.of(factory);
            assertEquals(ModuleReport.Status.COMPLETE, r.getStatus());
            assertTrue(decision(r, CoreModule.MODULE_ID, null, null).isAccepted());
            assertTrue(decision(r, "report-test-module", null, null).isAccepted());
            assertTrue(decision(r, "report-test-module", ContributionKind.STORAGE, ID).isAccepted());

            ModuleReport.StorageRank rank = r.getStorageOrder().stream().filter(s->ID.equals(s.getStorageID())).findFirst()
                    .orElseGet(()->fail("not in the storage order: "+r.getStorageOrder()));
            assertEquals(StorageCategory.SHARED, rank.getCategory());
            assertFalse(rank.isExplicitlyListed(), "the default STORAGE_TYPE_PRIORITIES is not an explicit list");

            List<ModuleReport.StorageInstanceRecord> instances = ours(r);
            assertEquals(1, instances.size(), instances.toString());
            assertEquals(ID+" {}", instances.get(0).getInstanceID());
            assertTrue(instances.get(0).isDefaultInstance());
            assertTrue(instances.get(0).isUsed());
            }
        }

    @Test
    void storageOrderFollowsCategoriesAndMarksExplicitLists() throws Exception
        {
        DefaultConfigFactoryBuilder b = builder();
        b.setFeature(ConfigFeature.STORAGE_TYPE_PRIORITIES, Arrays.asList(ID, "RAM"));
        try (ConfigFactory factory = b.build())
            {
            List<ModuleReport.StorageRank> order = ConfigFactoryDiagnostics.of(factory).getStorageOrder();
            assertEquals(ID, order.get(0).getStorageID(), "listed first: "+order);
            assertTrue(order.get(0).isExplicitlyListed());
            }
        }

    @Test
    void refusedDefaultInstanceAndAddedSourcesAreRecorded() throws Exception
        {
        provider.refuseDefault = true;
        DefaultConfigFactoryBuilder b = builder();
        b.addSource(SourceSpec.of(ConfigScope.SESSION, StorageInstanceSpec.builder(ID).parameter("endpoint", "b").build(), "app"));
        b.addSource(SourceSpec.of(ConfigScope.SESSION, StorageInstanceSpec.builder(ID).parameter("endpoint", "b").build(), "shared"));
        b.addSource(SourceSpec.of(ConfigScope.SESSION, StorageInstanceSpec.builder("no-such-storage").build(), "x"));
        try (ConfigFactory factory = b.build())
            {
            ModuleReport r = ConfigFactoryDiagnostics.of(factory);
            List<String> instances = ours(r).stream().map(ModuleReport.StorageInstanceRecord::toString).collect(Collectors.toList());
            assertEquals(Arrays.asList(
                    ID+" "+ID+" {refuse=true} default: not used (its init() refused)",
                    ID+" "+ID+" {endpoint=b} added: used"), instances, "a shared instance is listed once");
            ModuleReport.StorageInstanceRecord missing = r.getStorageInstances().stream().filter(i->"no-such-storage".equals(i.getStorageID())).findFirst()
                    .orElseGet(()->fail("the source of a missing storage is not recorded: "+r.getStorageInstances()));
            assertNull(missing.getInstanceID());
            assertFalse(missing.isUsed());
            assertTrue(missing.getReason().contains("no module provides this storage"), missing.getReason());
            }
        }

    @Test
    void refusedContributionNamesTheReason() throws Exception
        {
        provider.testResult = false;
        try (ConfigFactory factory = builder().build())
            {
            ModuleReport.Decision d = decision(ConfigFactoryDiagnostics.of(factory), "report-test-module", ContributionKind.STORAGE, ID);
            assertFalse(d.isAccepted());
            assertTrue(d.getReason().contains("test()"), d.getReason());
            }
        }

    @Test
    void disabledModuleIsRefusedWithTheReason() throws Exception
        {
        DefaultConfigFactoryBuilder b = builder();
        b.setFeature(ConfigFeature.DISABLED_MODULE_IDS, Arrays.asList("report-test-module"));
        try (ConfigFactory factory = b.build())
            {
            ModuleReport r = ConfigFactoryDiagnostics.of(factory);
            ModuleReport.Decision d = decision(r, "report-test-module", null, null);
            assertFalse(d.isAccepted());
            assertTrue(d.getReason().contains("DISABLED_MODULE_IDS"), d.getReason());
            assertTrue(ours(r).isEmpty(), "a disabled module's storage has no instances: "+r.getStorageInstances());
            }
        }

    @Test
    void reportAskedForDuringBuildIsIncompleteButHasTheSelection() throws Exception
        {
        AtomicReference<ModuleReport> duringBuild = new AtomicReference<>();
        ConfigFactoryHook hook = (ConfigFactoryHook) Proxy.newProxyInstance(ConfigFactoryHook.class.getClassLoader(),
                new Class<?>[]{ConfigFactoryHook.class}, (p, method, args)->
                    {
                    switch (method.getName())
                        {
                        case "getHookID": return "report-hook";
                        case "initialize": return true;
                        case "postInit": duringBuild.set(ConfigFactoryDiagnostics.of((ConfigFactory) args[0])); return null;
                        case "hashCode": return System.identityHashCode(p);
                        case "equals": return p == args[0];
                        default: return null;
                        }
                    });
        DefaultConfigFactoryBuilder b = builder();
        b.additionalModulesForTest.add(()->ConfigModuleDescriptor.builder("report-hook-module").factoryHook("report-hook", ()->hook).build());
        try (ConfigFactory factory = b.build())
            {
            ModuleReport r = duringBuild.get();
            assertNotNull(r, "the hook's postInit() ran");
            assertEquals(ModuleReport.Status.INCOMPLETE, r.getStatus());
            assertTrue(decision(r, "report-test-module", ContributionKind.STORAGE, ID).isAccepted(), "the selection is in already");
            assertEquals(ModuleReport.Status.COMPLETE, ConfigFactoryDiagnostics.of(factory).getStatus());
            }
        }

    @Test
    void factoryWithoutDiagnosticsSaysSo()
        {
        ConfigFactory foreign = (ConfigFactory) Proxy.newProxyInstance(ConfigFactory.class.getClassLoader(),
                new Class<?>[]{ConfigFactory.class}, (p, method, args)->null);
        ModuleReport r = ConfigFactoryDiagnostics.of(foreign);
        assertEquals(ModuleReport.Status.NOT_AVAILABLE, r.getStatus());
        assertTrue(r.getDecisions().isEmpty() && r.getStorageOrder().isEmpty() && r.getStorageInstances().isEmpty());
        }

    @Test
    void effectiveSettingsShowWhatWasSetAndCannotBeChanged() throws Exception
        {
        DefaultConfigFactoryBuilder b = builder();
        b.setFeature(ConfigFeature.COMMENTS_WRITING, true);
        try (ConfigFactory factory = b.build())
            {
            org.metabit.platform.support.config.interfaces.FactorySettings s = ConfigFactoryDiagnostics.settingsOf(factory);
            assertTrue(s.getBoolean(ConfigFeature.COMMENTS_WRITING), "set in code");
            assertTrue(s.getBoolean(ConfigFeature.TEST_MODE), "set by setTestMode()");
            assertFalse(s instanceof ConfigFactorySettings, "read-only view, not the factory's own settings object");
            }
        }

    @Test
    void effectiveSettingsOfAFactoryWithoutDiagnosticsAreRefused()
        {
        ConfigFactory foreign = (ConfigFactory) Proxy.newProxyInstance(ConfigFactory.class.getClassLoader(),
                new Class<?>[]{ConfigFactory.class}, (p, method, args)->null);
        assertThrows(UnsupportedOperationException.class, ()->ConfigFactoryDiagnostics.settingsOf(foreign));
        }

    @Test
    void reportIsASnapshot() throws Exception
        {
        try (ConfigFactory factory = builder().build())
            {
            ModuleReport r = ConfigFactoryDiagnostics.of(factory);
            assertThrows(UnsupportedOperationException.class, ()->r.getDecisions().clear());
            assertThrows(UnsupportedOperationException.class, ()->r.getStorageInstances().clear());
            }
        }
}
//___EOF___
