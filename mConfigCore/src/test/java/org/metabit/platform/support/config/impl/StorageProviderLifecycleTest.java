package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.SourceSpec;
import org.metabit.platform.support.config.StorageInstanceSpec;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.SecretType;
import org.metabit.platform.support.config.interfaces.StorageCategory;
import org.metabit.platform.support.config.spi.BasicSecretValue;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * the factory side of the storage SPI (MLIB-170 step 3B): providers, default instances, sources from specs, and the
 * life cycle the factory runs for every instance.
 */
class StorageProviderLifecycleTest
{
    private static final String ID = "rec-test";

    private final List<String>      log      = new ArrayList<>();
    private final RecordingProvider provider = new RecordingProvider(ID, log);

    private DefaultConfigFactoryBuilder builder()
        {
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "providerLifecycleApp");
        b.setTestMode(true);
        b.additionalModulesForTest.add(()->ConfigModuleDescriptor.builder("rec-test-module")
                .storage(ID, StorageCategory.SHARED, ()->provider)
                .build());
        return b;
        }

    private static StorageInstanceSpec.Builder spec() { return StorageInstanceSpec.builder(ID); }

    private List<String> ours() { return log.stream().filter(s->!s.startsWith("test ")).collect(Collectors.toList()); }

    private static BasicSecretValue secret(String s) { return new BasicSecretValue(s.getBytes(StandardCharsets.UTF_8), SecretType.PLAIN_TEXT); }

    private static void assertErased(BasicSecretValue v, String what)
        {
        for (byte x : v.getValue())
            { assertEquals(0, x, what+" is erased"); }
        }

    private static List<ConfigStorageLocation> searchList(ConfigFactory factory) throws Exception
        {
        Field f = DefaultConfigFactory.class.getDeclaredField("ctx");
        f.setAccessible(true);
        return ((ConfigFactoryInstanceContext) f.get(factory)).getSearchList().getEntries();
        }

    private static List<String> sessionHandles(ConfigFactory factory) throws Exception
        {
        List<String> handles = new ArrayList<>();
        for (ConfigStorageLocation l : searchList(factory))
            {
            if (ID.equals(l.getStorage().getProviderID()))
                { handles.add(l.getStorage().getInstanceID()+" @ "+l.getHandle()); }
            }
        return handles;
        }

    @Test
    void defaultInstanceRunsTheWholeLifeCycleOnce() throws Exception
        {
        try (ConfigFactory factory = builder().build())
            {
            assertEquals(Arrays.asList("create "+ID+" {}", "init "+ID+" {}", "defaultLocations "+ID+" {}", "postInit "+ID+" {}"), ours());
            assertEquals(Arrays.asList(ID+" {} @ default"), sessionHandles(factory), "the default location is in the search list");
            }
        assertEquals("close "+ID+" {}", log.get(log.size()-1));
        }

    @Test
    void defaultInstancesGetNoBootstrapReads() throws Exception
        {
        provider.triesBootstrapRead = true;
        try (ConfigFactory factory = builder().build())
            {
            assertTrue(log.contains("read refused"), "reads in defaultInstances() come with 0.9.3 (decision A): "+log);
            }
        }

    @Test
    void sourceWithTheDefaultParametersReadsThroughTheDefaultInstance() throws Exception
        {
        DefaultConfigFactoryBuilder b = builder();
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().build(), "extra"));
        try (ConfigFactory factory = b.build())
            {
            assertEquals(1, ours().stream().filter(s->s.startsWith("create ")).count(), "one instance: "+log);
            assertEquals(1, ours().stream().filter(s->s.startsWith("init ")).count(), "initialised once: "+log);
            assertEquals(Arrays.asList(ID+" {} @ default", ID+" {} @ extra"), sessionHandles(factory));
            }
        assertEquals(1, ours().stream().filter(s->s.startsWith("close ")).count(), "closed once: "+log);
        }

    @Test
    void sourceWithOtherParametersGetsItsOwnInstance() throws Exception
        {
        DefaultConfigFactoryBuilder b = builder();
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().parameter("endpoint", "b").build(), "app"));
        try (ConfigFactory factory = b.build())
            {
            assertEquals(Arrays.asList(
                    "create "+ID+" {}", "init "+ID+" {}", "defaultLocations "+ID+" {}",
                    "create "+ID+" {endpoint=b}", "init "+ID+" {endpoint=b}",
                    "postInit "+ID+" {}", "postInit "+ID+" {endpoint=b}"), ours(),
                    "no default locations for an added instance; postInit in creation order");
            assertTrue(sessionHandles(factory).contains(ID+" {endpoint=b} @ app"));
            log.clear();
            }
        assertEquals(Arrays.asList("close "+ID+" {endpoint=b}", "close "+ID+" {}"), log, "closed with the factory, last created first");
        }

    @Test
    void equalCredentialsShareOtherCredentialsDoNot() throws Exception
        {
        BasicSecretValue t1a = secret("token-1");
        BasicSecretValue t1b = secret("token-1");
        BasicSecretValue t2 = secret("token-2");
        BasicSecretValue unused = secret("token-3");
        DefaultConfigFactoryBuilder b = builder();
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().parameter("token", t1a).build(), "a"));
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().parameter("token", t1b).build(), "b"));
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().parameter("token", t2).build(), "c"));
        b.addSource(SourceSpec.of(ConfigScope.SESSION, StorageInstanceSpec.builder("no-such-storage").parameter("token", unused).build(), "d"));
        try (ConfigFactory factory = b.build())
            {
            assertEquals(3, ours().stream().filter(s->s.startsWith("create ")).count(), "default, token-1 (shared by a and b), token-2: "+log);
            assertFalse(log.toString().contains("token-1"), "credentials never show: "+log);
            assertEquals(Arrays.asList(ID+" {} @ default", ID+" {token=[REDACTED]} @ a", ID+" {token=[REDACTED]} @ b", ID+" {token=[REDACTED]} @ c"),
                    sessionHandles(factory));
            assertEquals("token-1", new String(t1b.getValue(), StandardCharsets.UTF_8), "nothing erased while the factory is open");
            }
        assertErased(t1a, "the credential of the spec that created the instance");
        assertErased(t1b, "the credential of a spec that shared it");
        assertErased(t2, "the credential of another instance");
        assertErased(unused, "the credential of a source left out");
        }

    @Test
    void failedBuildClosesWhatRunsAndErasesCredentials()
        {
        BasicSecretValue token = secret("token-1");
        DefaultConfigFactoryBuilder b = builder();
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().parameter("token", token).build(), "a"));
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().parameter("reject", true).build(), "b"));
        ConfigException e = assertThrows(ConfigException.class, b::build, "the provider rejects the second spec");
        assertEquals(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, e.getReason());
        assertTrue(log.contains("init "+ID+" {}") && log.contains("init "+ID+" {token=[REDACTED]}"), "both ran before the failure: "+log);
        assertTrue(log.contains("close "+ID+" {}") && log.contains("close "+ID+" {token=[REDACTED]}"), "and were closed again: "+log);
        assertEquals(2, ours().stream().filter(s->s.startsWith("close ")).count(), "each closed once: "+log);
        assertErased(token, "the credential");
        }

    @Test
    void namedConflictErasesCredentials()
        {
        BasicSecretValue token = secret("token-1");
        DefaultConfigFactoryBuilder b = builder();
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().name("main").parameter("token", token).build(), "x"));
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().name("main").parameter("endpoint", "b").build(), "y"));
        assertThrows(ConfigException.class, b::build);
        assertErased(token, "the credential, though no factory exists");
        }

    @Test
    void defaultInstanceRefusingInitIsClosedAndLeftOut() throws Exception
        {
        provider.refuseDefault = true;
        try (ConfigFactory factory = builder().build())
            {
            assertEquals(Arrays.asList("create "+ID+" {refuse=true}", "init "+ID+" {refuse=true}", "close "+ID+" {refuse=true}"), ours(),
                    "no default locations, no postInit: "+log);
            assertTrue(sessionHandles(factory).isEmpty());
            log.clear();
            }
        assertTrue(log.isEmpty(), "not closed a second time: "+log);
        }

    @Test
    void oneNameWithDifferentParametersFailsTheBuild()
        {
        DefaultConfigFactoryBuilder b = builder();
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().name("main").parameter("endpoint", "a").build(), "x"));
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().name("main").parameter("endpoint", "b").build(), "y"));
        ConfigException e = assertThrows(ConfigException.class, b::build);
        assertEquals(ConfigException.ConfigExceptionReason.ARGUMENT_INVALID, e.getReason());
        assertTrue(ours().isEmpty(), "refused before any instance exists: "+log);
        }

    @Test
    void namedSpecsShareOneInstance() throws Exception
        {
        DefaultConfigFactoryBuilder b = builder();
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().name("main").parameter("endpoint", "a").build(), "x"));
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().name("main").parameter("endpoint", "a").build(), "y"));
        try (ConfigFactory factory = b.build())
            {
            assertEquals(2, ours().stream().filter(s->s.startsWith("create ")).count(), "default and \"main\": "+log);
            }
        }

    @Test
    void sourceForAStorageThatIsNotThereIsLeftOut() throws Exception
        {
        DefaultConfigFactoryBuilder b = builder();
        b.addSource(SourceSpec.of(ConfigScope.SESSION, StorageInstanceSpec.builder("no-such-storage").build(), "x"));
        try (ConfigFactory factory = b.build())
            {
            for (ConfigStorageLocation l : searchList(factory))
                {
                assertNotEquals("no-such-storage", l.getStorage().getProviderID(), "left-out source in the search list: "+l);
                assertNotEquals("x", String.valueOf(l.getHandle()), "left-out source in the search list: "+l);
                }
            assertEquals(Arrays.asList(ID+" {} @ default"), sessionHandles(factory));
            }
        }

    @Test
    void refusingProviderGetsNoInstancesAndItsSourcesAreLeftOut() throws Exception
        {
        provider.testResult = false;
        DefaultConfigFactoryBuilder b = builder();
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().parameter("endpoint", "b").build(), "app"));
        try (ConfigFactory factory = b.build())
            {
            assertTrue(ours().isEmpty(), "nothing created: "+log);
            assertTrue(sessionHandles(factory).isEmpty());
            }
        }

    @Test
    void instanceRefusingInitIsClosedAndItsSourceLeftOut() throws Exception
        {
        DefaultConfigFactoryBuilder b = builder();
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().parameter("refuse", true).build(), "app"));
        try (ConfigFactory factory = b.build())
            {
            assertTrue(log.contains("close "+ID+" {refuse=true}"), "closed at once: "+log);
            assertFalse(log.contains("postInit "+ID+" {refuse=true}"), "not used further: "+log);
            assertEquals(Arrays.asList(ID+" {} @ default"), sessionHandles(factory));
            log.clear();
            }
        assertEquals(Arrays.asList("close "+ID+" {}"), log, "not closed a second time");
        }

    /** ZooKeeper and Kubernetes know some locations only after postInit() (MLIB-170, decided 2026-12-01). */
    @Test
    void locationsKnownAfterPostInitAreAdded() throws Exception
        {
        DefaultConfigFactoryBuilder b = builder();
        b.addSource(SourceSpec.of(ConfigScope.SESSION, spec().parameter("late", true).build(), "app"));
        try (ConfigFactory factory = b.build())
            {
            List<String> l = ours();
            assertTrue(l.indexOf("postInitLocations "+ID+" {late=true}") > l.indexOf("postInit "+ID+" {late=true}"), "asked after its postInit(): "+l);
            assertEquals(1, l.stream().filter(s->s.startsWith("postInitLocations ")).count(), "asked once: "+l);
            assertTrue(sessionHandles(factory).contains(ID+" {late=true} @ late"), "in the search list: "+sessionHandles(factory));
            }
        }

    @Test
    void addSourceRejectsNull()
        {
        assertThrows(IllegalArgumentException.class, ()->builder().addSource((SourceSpec) null));
        }
}
//___EOF___
