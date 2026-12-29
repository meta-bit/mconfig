package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;

import java.net.URI;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-158 step 2: search locations keyed by a fact. Bound once the facts are final (one location per key form, the
 * most specific ranking highest), left out of bootstrap reads before, skipped without usable key forms; marked shared
 * by the storage's category (D11c); a shared keyed location is written only if the fact is STABLE (D5), and a refused
 * write names the reason.
 */
class KeyedLocationTest
{
    private static final String TEMPLATE = "/fake/hosts/{host}";

    // ---- binding ----------------------------------------------------------------------------------------------------

    @Test
    void boundAfterBuildWithTheMostSpecificFormLast() throws Exception
        {
        FakeStorage fake = new FakeStorage("keyed-a");
        DefaultConfigFactoryBuilder b = builder(StorageCategory.LOCAL, fake);
        b.setFact(ConfigFactKey.HOST, "Web01.Example.com");
        try (ConfigFactory factory = b.build())
            {
            List<String> ours = ourLocations(factory);
            assertEquals(Arrays.asList("/fake/common", "/fake/hosts/web01", "/fake/hosts/web01.example.com"), ours,
                    "bound in place of the template; the full name ranks highest");
            ConfigStorageLocation bound = (ConfigStorageLocation) byHandle(factory, "/fake/hosts/web01.example.com");
            assertTrue(bound.getParent() instanceof KeyedConfigLocation, "parent is the keyed location");
            assertTrue(bound.getParent().toLocationString().endsWith(TEMPLATE), bound.getParent().toLocationString());
            assertEquals(URI.create("fake:/fake/hosts/web01.example.com"), bound.getURI("k", null));
            assertEquals(ConfigScope.HOST, bound.getScope());

            fake.log.clear();
            factory.getConfig("probe");
            assertEquals(Arrays.asList("read /fake/common", "read /fake/hosts/web01", "read /fake/hosts/web01.example.com"), reads(fake));
            }
        }

    @Test
    void bootstrapReadsDuringBuildLeaveKeyedLocationsOut() throws Exception
        {
        FakeStorage fake = new FakeStorage("keyed-b");
        fake.bootstrapRead = true;
        DefaultConfigFactoryBuilder b = builder(StorageCategory.LOCAL, fake);
        b.setFact(ConfigFactKey.HOST, "web01");
        try (ConfigFactory factory = b.build())
            {
            List<String> duringBuild = fake.log.subList(0, fake.log.indexOf("postInit done"));
            assertTrue(duringBuild.contains("read /fake/common"), "the bootstrap read ran: "+fake.log);
            assertFalse(duringBuild.stream().anyMatch(s->s.contains("/fake/hosts/")), "not bound to a provisional value: "+fake.log);
            fake.log.clear();
            factory.getConfig("probe");
            assertTrue(reads(fake).contains("read /fake/hosts/web01"), "bound afterwards: "+fake.log);
            }
        }

    @Test
    void valueWithoutKeyFormsBindsNothing() throws Exception
        {
        FakeStorage fake = new FakeStorage("keyed-c");
        DefaultConfigFactoryBuilder b = builder(StorageCategory.LOCAL, fake);
        b.setFact(ConfigFactKey.HOST, "not_a_host name");
        try (ConfigFactory factory = b.build())
            {
            assertEquals(Collections.singletonList("/fake/common"), ourLocations(factory));
            }
        }

    @Test
    void conflictedFactBindsNothing() throws Exception
        {
        FakeStorage one = new FakeStorage("keyed-d1");
        one.publishHost = "pod-a";
        FakeStorage two = new FakeStorage("keyed-d2");
        two.publishHost = "pod-b";
        DefaultConfigFactoryBuilder b = builder(StorageCategory.LOCAL, one);
        two.moduleID = "keyed-module-d2";
        // a lambda of its own: modules added for tests are told apart by class
        b.additionalModulesForTest.add(()->ConfigModuleDescriptor.builder("keyed-module-d2").fact(ConfigFactKey.HOST).storage(two.id, StorageCategory.LOCAL, ()->two).build());
        try (ConfigFactory factory = b.build())
            {
            assertTrue(factory.getFacts().get(ConfigFactKey.HOST).get().isConflicted());
            assertFalse(ourLocations(factory).stream().anyMatch(s->s.contains("/fake/hosts/")), ourLocations(factory).toString());
            }
        }

    // ---- shared, write rule ----------------------------------------------------------------------------------------

    @Test
    void sharedCategoryMarksLocationsSharedLocalDoesNot() throws Exception
        {
        FakeStorage shared = new FakeStorage("keyed-e1");
        DefaultConfigFactoryBuilder b = builder(StorageCategory.SHARED, shared);
        b.setFact(ConfigFactKey.HOST, "web01");
        try (ConfigFactory factory = b.build())
            {
            assertTrue(((ConfigStorageLocation) byHandle(factory, "/fake/common")).isShared());
            assertTrue(((ConfigStorageLocation) byHandle(factory, "/fake/hosts/web01")).isShared());
            }
        FakeStorage local = new FakeStorage("keyed-e2");
        DefaultConfigFactoryBuilder c = builder(StorageCategory.LOCAL, local);
        c.setFact(ConfigFactKey.HOST, "web01");
        try (ConfigFactory factory = c.build())
            {
            assertFalse(((ConfigStorageLocation) byHandle(factory, "/fake/common")).isShared());
            assertFalse(((ConfigStorageLocation) byHandle(factory, "/fake/hosts/web01")).isShared());
            }
        }

    @Test
    void sharedLocationIsNotWrittenForAnEphemeralHostAndTheRefusalSaysWhy() throws Exception
        {
        FakeStorage fake = new FakeStorage("keyed-f");
        fake.publishHost = "pod-7f9c";
        DefaultConfigFactoryBuilder b = builder(StorageCategory.SHARED, fake);
        b.setTestMode(false); // test mode creates layers only in test directories
        try (ConfigFactory factory = b.build())
            {
            ConfigLocation bound = byHandle(factory, "/fake/hosts/pod-7f9c");
            assertFalse(bound.isWriteable(), "no graveyard of pod names");
            Configuration config = factory.getConfig("probe");
            fake.log.clear();
            assertThrows(ConfigException.class, ()->config.put("k", "v", ConfigScope.HOST));
            assertTrue(fake.log.contains("create /fake/common"), "other HOST locations are tried: "+fake.log);
            assertFalse(fake.log.contains("create /fake/hosts/pod-7f9c"), "the keyed one is not: "+fake.log);
            String messages = config.getEvents().stream().map(ConfigEvent::getMessage).collect(Collectors.joining("\n"));
            assertTrue(messages.contains("not written to: ") && messages.contains("/fake/hosts/pod-7f9c") && messages.contains("EPHEMERAL"), messages);
            }
        }

    @Test
    void sharedLocationIsWrittenForAStableHost() throws Exception
        {
        FakeStorage fake = new FakeStorage("keyed-g");
        DefaultConfigFactoryBuilder b = builder(StorageCategory.SHARED, fake);
        b.setTestMode(false); // test mode creates layers only in test directories
        b.setFact(ConfigFactKey.HOST, "web01.example.com");
        try (ConfigFactory factory = b.build())
            {
            assertTrue(byHandle(factory, "/fake/hosts/web01.example.com").isWriteable());
            Configuration config = factory.getConfig("probe");
            fake.log.clear();
            assertThrows(ConfigException.class, ()->config.put("k", "v", ConfigScope.HOST)); // the fake creates nothing
            assertTrue(fake.log.stream().anyMatch(s->s.startsWith("create /fake/hosts/")), "tried: "+fake.log);
            }
        }

    @Test
    void localLocationIsWrittenWhateverTheStability() throws Exception
        {
        FakeStorage fake = new FakeStorage("keyed-h");
        fake.publishHost = "pod-7f9c";
        try (ConfigFactory factory = builder(StorageCategory.LOCAL, fake).build())
            {
            assertTrue(byHandle(factory, "/fake/hosts/pod-7f9c").isWriteable(), "a file written on the host dies with the host");
            }
        }

    @Test
    void storagesMarkLocationsSharedButNeverUnshared()
        {
        FakeStorage.Instance instance = new FakeStorage("keyed-i").new Instance();
        ConfigStorageLocation plain = ConfigStorageLocations.of(ConfigScope.HOST, instance, null, "/x");
        ConfigStorageLocation marked = ConfigStorageLocations.shared(plain);
        assertFalse(plain.isShared());
        assertTrue(marked.isShared());
        assertEquals(plain, marked, "same storage and handle: the same location");
        assertTrue(marked.child(null, "/x/a").isShared(), "found through a shared location");
        assertThrows(IllegalArgumentException.class, ()->ConfigStorageLocations.shared(plain.child(null, "/x/a")));
        ConfigStorageLocation keyed = ConfigStorageLocations.keyed(ConfigScope.HOST, instance, null, ConfigFactKey.HOST, TEMPLATE, f->"/fake/hosts/"+f);
        assertTrue(ConfigStorageLocations.shared(keyed).isShared());
        assertFalse(keyed.isWriteable(), "the keyed location itself is never written");
        assertNull(keyed.getURI("k", null), "unbound: no URI");
        }

    /** MLIB-204 follow-up: why a storage registered a location, for search-paths ("from systemd ..."). */
    @Test
    void storagesNameTheOriginOfALocation()
        {
        FakeStorage.Instance instance = new FakeStorage("keyed-o").new Instance();
        ConfigStorageLocation plain = ConfigStorageLocations.of(ConfigScope.HOST, instance, null, "/x");
        ConfigStorageLocation announced = ConfigStorageLocations.withOrigin(plain, "systemd ConfigurationDirectory=");
        assertNull(plain.getOrigin(), "ordinary location: no origin");
        assertEquals("systemd ConfigurationDirectory=", announced.getOrigin());
        assertEquals(plain, announced, "same storage and handle: the same location");
        assertEquals("systemd ConfigurationDirectory=", announced.child(null, "/x/a").getOrigin(), "a layer found through it carries it");
        assertEquals("systemd ConfigurationDirectory=", ConfigStorageLocations.shared(announced).getOrigin(), "kept when marked shared");
        assertTrue(ConfigStorageLocations.withOrigin(ConfigStorageLocations.shared(plain), "o").isShared(), "sharedness kept");
        assertThrows(IllegalArgumentException.class, ()->ConfigStorageLocations.withOrigin(plain.child(null, "/x/a"), "o"), "layer locations: no");
        ConfigStorageLocation keyed = ConfigStorageLocations.keyed(ConfigScope.HOST, instance, null, ConfigFactKey.HOST, TEMPLATE, f->"/fake/hosts/"+f);
        assertThrows(IllegalArgumentException.class, ()->ConfigStorageLocations.withOrigin(keyed, "o"), "keyed locations: no");
        assertThrows(IllegalArgumentException.class, ()->ConfigStorageLocations.withOrigin(plain, null));
        }

    // ---- helpers ----------------------------------------------------------------------------------------------------

    private static DefaultConfigFactoryBuilder builder(StorageCategory category, FakeStorage fake)
        {
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "keyedLocationApp");
        b.setTestMode(true);
        b.additionalModulesForTest.add(module("keyed-module-"+fake.id, category, fake));
        return b;
        }

    private static ConfigModuleInterface module(String moduleID, StorageCategory category, FakeStorage fake)
        {
        fake.moduleID = moduleID;
        return ()->ConfigModuleDescriptor.builder(moduleID).fact(ConfigFactKey.HOST).storage(fake.id, category, ()->fake).build();
        }

    private static List<String> ourLocations(ConfigFactory factory)
        {
        List<String> handles = new ArrayList<>();
        for (ConfigLocation l : factory.getSearchList())
            {
            if (l.toLocationString().contains(":/fake/"))
                { handles.add(String.valueOf(((ConfigStorageLocation) l).getHandle())); }
            }
        return handles;
        }

    private static ConfigLocation byHandle(ConfigFactory factory, String handle)
        {
        for (ConfigLocation l : factory.getSearchList())
            {
            if ((l instanceof ConfigStorageLocation) && handle.equals(((ConfigStorageLocation) l).getHandle()))
                { return l; }
            }
        throw new AssertionError("no location "+handle+" in "+factory.getSearchList());
        }

    private static List<String> reads(FakeStorage fake)
        {
        return fake.log.stream().filter(s->s.startsWith("read ")).collect(Collectors.toList());
        }

    /** a storage with a HOST location {@code /fake/common} and a keyed one {@code /fake/hosts/{host}}; logs what it is asked. */
    static final class FakeStorage implements ConfigStorageProvider
    {
        final String       id;
        final List<String> log = Collections.synchronizedList(new ArrayList<>());
        String  moduleID;
        String  publishHost;     // published at CLOUD, EPHEMERAL, in init()
        boolean bootstrapRead;   // reads HOST scope in postInit()

        FakeStorage(String id) { this.id = id; }

        @Override public String getStorageID() { return id; }
        @Override public String getStorageName() { return "fake "+id; }
        @Override public boolean test(FactorySettings settings, ConfigLoggingInterface logger) { return true; }
        @Override public List<StorageInstanceSpec> defaultInstances(BootstrapConfigContext bootstrapCtx) { return Collections.singletonList(StorageInstanceSpec.builder(id).build()); }
        @Override public ConfigStorageInstance createInstance(StorageInstanceSpec spec, ConfigFactoryContext ctx) { return new Instance(); }

        final class Instance implements ConfigStorageInstance
        {
            @Override public String getProviderID() { return id; }
            @Override public String getInstanceID() { return id; }

            @Override
            public boolean init(ConfigFactoryContext ctx)
                {
                if (publishHost != null)
                    { ctx.getFactsPublisher(moduleID).publish(ConfigFactKey.HOST, publishHost, ConfigFact.Level.CLOUD, ConfigFact.Stability.EPHEMERAL); }
                return true;
                }

            @Override
            public List<ConfigStorageLocation> getDefaultLocations()
                {
                return Arrays.asList(ConfigStorageLocations.of(ConfigScope.HOST, this, null, "/fake/common"),
                        ConfigStorageLocations.keyed(ConfigScope.HOST, this, null, ConfigFactKey.HOST, TEMPLATE, form->"/fake/hosts/"+form));
                }

            @Override
            public void postInit(BootstrapConfigContext bootstrapCtx)
                {
                if (bootstrapRead)
                    { bootstrapCtx.getRestrictedConfig("probe", EnumSet.of(ConfigScope.HOST)); }
                log.add("postInit done");
                }

            @Override public void close() { }

            @Override
            public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation location, LayeredConfigurationInterface layeredCfg)
                { log.add("read "+location.getHandle()); }

            @Override
            public ConfigLayerInterface createConfigurationLayer(String sanitizedConfigName, ConfigStorageLocation location, ConfigSchema schema, LayeredConfigurationInterface layeredCfg)
                {
                log.add("create "+location.getHandle());
                return null;
                }

            @Override public Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location) { return Collections.emptySet(); }
            @Override public boolean isGenerallyWriteable() { return true; }
            @Override public URI getURIforConfigLocation(ConfigStorageLocation location, String key, String optionalFragment) { return URI.create("fake:"+location.getHandle()); }
            @Override public boolean hasChangedSincePreviousCheck(Object handle) { return false; }
            @Override public void triggerChangeCheck(Object handle) { }
        }
    }
}
//___EOF___
